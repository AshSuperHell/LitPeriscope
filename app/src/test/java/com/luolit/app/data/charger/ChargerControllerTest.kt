package com.luolit.app.data.charger

import com.luolit.app.core.data.charger.ChargerService
import com.luolit.app.data.DeviceLocation
import com.luolit.app.model.ChargerArea
import com.luolit.app.model.ChargerUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChargerControllerTest {

    private val kaiyuanChargers = (1..12).map { index ->
        ChargerController.CatalogCharger(
            id = 100L + index,
            sn = "SN${100 + index}",
            name = "开元${index.toString().padStart(2, '0')}号充电站",
            stationId = ChargerArea.Kaiyuan.stationId!!,
            stationName = "洛阳理工学院开元校区",
            address = "开元大道",
            lat = 34.612323 + index * 0.001,
            lng = 112.422146,
            totalPorts = 4,
        )
    }

    private val wangchengCharger = ChargerController.CatalogCharger(
        id = 201L,
        sn = "SN201",
        name = "王城01号充电站",
        stationId = ChargerArea.Wangcheng.stationId!!,
        stationName = "洛阳理工学院王城校区",
        address = "王城大道",
        lat = 34.609895,
        lng = 112.435709,
        totalPorts = 4,
    )

    private val jiuduCharger = ChargerController.CatalogCharger(
        id = 301L,
        sn = "SN301",
        name = "九都01号充电站",
        stationId = ChargerArea.Jiudu.stationId!!,
        stationName = "洛阳理工学院九都校区",
        address = "九都东路",
        lat = 34.649947,
        lng = 112.414026,
        totalPorts = 2,
    )

    private val sampleCatalog = kaiyuanChargers + wangchengCharger + jiuduCharger

    private fun status(id: Long, vararg ports: String) = ChargerService.Status(
        chargerId = id,
        chargerStatus = "ONLINE",
        portStatuses = ports.toList(),
    )

    private fun detail(id: Long) = ChargerService.Detail(
        id = id,
        sn = "SN$id",
        name = "充电站$id",
        stationId = ChargerArea.Kaiyuan.stationId!!,
        stationName = "洛阳理工学院开元校区",
        address = "开元大道",
        lat = 34.612323,
        lng = 112.422146,
        portCount = 2,
        portStatuses = listOf("IDLE", "CHARGING"),
        chargerStatus = "ONLINE",
        priceLines = listOf("0-200W 0.3 元/小时"),
        priceSummary = "0.3 元/小时起",
        serviceTel = "",
    )

    @Test
    fun `首次进入一次请求拉齐当前校区全部设备且不预拉其他校区`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val requestedIds = mutableListOf<List<Long>>()
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = { ids ->
                requestedIds += ids
                ids.associateWith { id ->
                    if (id == 101L) status(id, "IDLE", "IDLE", "CHARGING", "CHARGING")
                    else status(id, "IDLE", "CHARGING", "CHARGING", "CHARGING")
                }
            },
            fetchChargerRemote = ::detail,
            hasLocationPermission = { false },
            locateDevice = { null },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
        )

        controller.refreshIfStale()
        advanceUntilIdle()

        val state = controller.ui.value
        assertTrue("state=$state", state.loaded)
        assertFalse(state.loading)
        assertFalse(state.refreshing)
        assertNull(state.error)
        assertEquals(ChargerUiState.PAGE_SIZE, state.visibleLimit)

        val expectedKaiyuan = (101L..112L).toList()
        assertEquals(listOf(expectedKaiyuan), requestedIds)
        assertTrue(expectedKaiyuan.all { id -> state.devices.first { it.id == id }.statusLoaded })
        assertEquals(2, state.devices.first { it.id == 101L }.availablePorts)
        assertFalse(state.devices.first { it.id == 201L }.statusLoaded)
        assertFalse(state.devices.first { it.id == 301L }.statusLoaded)
    }

    @Test
    fun `冷却期内再次进入复用缓存超过60秒自动刷新且计费规则不重复请求`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var now = 1_000_000L
        var statusCalls = 0
        var priceCalls = 0
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = { ids ->
                statusCalls++
                ids.associateWith { id -> status(id, "IDLE", "CHARGING") }
            },
            fetchChargerRemote = { id ->
                priceCalls++
                detail(id)
            },
            hasLocationPermission = { false },
            locateDevice = { null },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
            nowMs = { now },
        )

        // 0s：首次进入发 1 次状态 + 1 次计费
        controller.refreshIfStale()
        advanceUntilIdle()
        assertEquals(1, statusCalls)
        assertEquals(1, priceCalls)

        // 30s：冷却期内不发请求
        now += 30_000L
        controller.refreshIfStale()
        advanceUntilIdle()
        assertEquals(1, statusCalls)
        assertEquals(1, priceCalls)

        // 60s：超过冷却期自动刷新状态，但计费规则继续复用会话缓存
        now += 30_000L
        controller.refreshIfStale()
        advanceUntilIdle()
        assertEquals(2, statusCalls)
        assertEquals(1, priceCalls)
    }

    @Test
    fun `手动刷新不受冷却限制但复用计费规则缓存`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var now = 1_000_000L
        var statusCalls = 0
        var priceCalls = 0
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = { ids ->
                statusCalls++
                ids.associateWith { id -> status(id, "IDLE", "CHARGING") }
            },
            fetchChargerRemote = { id ->
                priceCalls++
                detail(id)
            },
            hasLocationPermission = { false },
            locateDevice = { null },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
            nowMs = { now },
        )

        controller.refresh()
        advanceUntilIdle()
        assertEquals(1, statusCalls)
        assertEquals(1, priceCalls)

        now += 10_000L
        controller.refresh()
        advanceUntilIdle()
        assertEquals(2, statusCalls)
        assertEquals(1, priceCalls)
    }

    @Test
    fun `切换校区按需拉齐目标校区并在冷却期内切回不重复请求`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var now = 1_000_000L
        val requestedIds = mutableListOf<List<Long>>()
        var priceCalls = 0
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = { ids ->
                requestedIds += ids
                ids.associateWith { id -> status(id, "IDLE", "CHARGING") }
            },
            fetchChargerRemote = { id ->
                priceCalls++
                detail(id)
            },
            hasLocationPermission = { false },
            locateDevice = { null },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
            nowMs = { now },
        )

        controller.refreshIfStale()
        advanceUntilIdle()
        assertEquals(listOf((101L..112L).toList()), requestedIds)
        assertEquals(1, priceCalls)

        // 切到王城：拉王城全部 + 王城计费规则（不重复发开元计费）
        controller.selectArea(ChargerArea.Wangcheng)
        advanceUntilIdle()
        assertEquals(listOf((101L..112L).toList(), listOf(201L)), requestedIds)
        assertEquals(2, priceCalls)
        assertTrue(controller.ui.value.devices.first { it.id == 201L }.statusLoaded)
        // 开元原有缓存仍保留
        assertTrue(controller.ui.value.devices.first { it.id == 101L }.statusLoaded)

        // 冷却期内切回开元：不发任何新请求
        now += 20_000L
        controller.selectArea(ChargerArea.Kaiyuan)
        advanceUntilIdle()
        assertEquals(2, requestedIds.size)
        assertEquals(2, priceCalls)

        // 超过 60s 再切回王城：重拉王城状态，但王城计费规则仍命中缓存
        now += 45_000L
        controller.selectArea(ChargerArea.Wangcheng)
        advanceUntilIdle()
        assertEquals(3, requestedIds.size)
        assertEquals(listOf(201L), requestedIds[2])
        assertEquals(2, priceCalls)
    }

    @Test
    fun `再次进入自动刷新期间保留旧状态并在完成后更新为最新状态`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var callCount = 0
        val secondBatch = CompletableDeferred<Map<Long, ChargerService.Status>>()
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = { ids ->
                callCount++
                if (callCount == 1) {
                    ids.associateWith { id ->
                        if (id == 101L) status(id, "IDLE", "IDLE", "CHARGING", "CHARGING")
                        else status(id, "IDLE", "CHARGING", "CHARGING", "CHARGING")
                    }
                } else {
                    secondBatch.await()
                }
            },
            fetchChargerRemote = ::detail,
            hasLocationPermission = { false },
            locateDevice = { null },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
        )

        controller.refresh()
        advanceUntilIdle()
        assertEquals(2, controller.ui.value.devices.first { it.id == 101L }.availablePorts)

        controller.refresh()
        runCurrent()

        val during = controller.ui.value
        assertTrue(during.refreshing)
        assertTrue(during.loaded)
        assertEquals(2, during.devices.first { it.id == 101L }.availablePorts)
        assertTrue(during.devices.first { it.id == 101L }.statusLoaded)

        secondBatch.complete(
            (101L..112L).associateWith { id ->
                if (id == 101L) status(id, "IDLE", "CHARGING", "CHARGING", "CHARGING")
                else status(id, "IDLE", "IDLE", "IDLE", "CHARGING")
            },
        )
        advanceUntilIdle()

        val after = controller.ui.value
        assertFalse(after.refreshing)
        assertEquals(1, after.devices.first { it.id == 101L }.availablePorts)
        assertEquals(3, after.devices.first { it.id == 102L }.availablePorts)
    }

    @Test
    fun `首次刷新状态接口失败时仍展示目录并可在下次刷新恢复`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var shouldFail = true
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = { ids ->
                if (shouldFail) throw IllegalStateException("网络异常")
                ids.associateWith { id -> status(id, "IDLE", "IDLE", "CHARGING", "CHARGING") }
            },
            fetchChargerRemote = ::detail,
            hasLocationPermission = { false },
            locateDevice = { null },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
        )

        controller.refresh()
        advanceUntilIdle()

        val failed = controller.ui.value
        assertTrue(failed.loaded)
        assertFalse(failed.loading)
        assertFalse(failed.refreshing)
        assertEquals("网络异常", failed.error)
        assertEquals(sampleCatalog.size, failed.devices.size)
        assertFalse(failed.devices.first { it.id == 101L }.statusLoaded)

        shouldFail = false
        controller.refresh()
        advanceUntilIdle()

        val recovered = controller.ui.value
        assertNull(recovered.error)
        assertTrue(recovered.devices.first { it.id == 101L }.statusLoaded)
        assertEquals(2, recovered.devices.first { it.id == 101L }.availablePorts)
    }

    @Test
    fun `再次刷新状态接口失败时保留上次状态并提示错误`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var shouldFail = false
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = { ids ->
                if (shouldFail) throw IllegalStateException("超时")
                ids.associateWith { id -> status(id, "IDLE", "IDLE", "IDLE", "CHARGING") }
            },
            fetchChargerRemote = ::detail,
            hasLocationPermission = { false },
            locateDevice = { null },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
        )

        controller.refresh()
        advanceUntilIdle()
        assertEquals(3, controller.ui.value.devices.first { it.id == 101L }.availablePorts)

        shouldFail = true
        controller.refresh()
        advanceUntilIdle()

        val after = controller.ui.value
        assertFalse(after.refreshing)
        assertEquals("超时", after.error)
        assertTrue(after.devices.first { it.id == 101L }.statusLoaded)
        assertEquals(3, after.devices.first { it.id == 101L }.availablePorts)
    }

    @Test
    fun `定位完成后保存正确经纬度且不重复发状态请求`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val requestedIds = mutableListOf<List<Long>>()
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = { ids ->
                requestedIds += ids
                ids.associateWith { id -> status(id, "IDLE", "CHARGING", "CHARGING", "CHARGING") }
            },
            fetchChargerRemote = ::detail,
            hasLocationPermission = { true },
            locateDevice = {
                DeviceLocation.Fix(
                    lngWgs84 = 112.422146,
                    latWgs84 = 34.612323 + 12 * 0.001,
                    lngBd09 = 112.428,
                    latBd09 = 34.630,
                    accuracyMeters = 10f,
                    provider = "test",
                )
            },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
        )

        controller.refresh()
        advanceUntilIdle()

        val first = controller.ui.value
        assertTrue(first.usingRealLocation)
        assertEquals(34.624, first.locationLat, 0.01)
        assertEquals(112.422, first.locationLng, 0.01)
        val distFirst = first.devices.first { it.id == 112L }.distanceMeters
        assertNotNull(distFirst)
        assertTrue("预期距 112 号设备 1km 内，实际 ${distFirst}m", distFirst!! < 1_000)
        assertEquals(1, requestedIds.size)

        controller.refresh()
        advanceUntilIdle()

        val distSecond = controller.ui.value.devices.first { it.id == 112L }.distanceMeters
        assertNotNull(distSecond)
        assertTrue("二次刷新后距离仍应在 1km 内，实际 ${distSecond}m", distSecond!! < 1_000)
    }
}
