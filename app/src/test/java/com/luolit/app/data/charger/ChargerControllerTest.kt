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
            // 按 index 递增逐渐远离默认坐标 (34.612323, 112.422146)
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

    private val sampleCatalog = kaiyuanChargers.reversed() + wangchengCharger + jiuduCharger

    private fun status(id: Long, vararg ports: String) = ChargerService.Status(
        chargerId = id,
        chargerStatus = "ONLINE",
        portStatuses = ports.toList(),
    )

    private fun emptyDetail(id: Long) = ChargerService.Detail(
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
        priceLines = emptyList(),
        priceSummary = "",
        serviceTel = "",
    )

    @Test
    fun `首次进入按距离只刷新当前校区最近的十台设备`() = runTest {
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
            fetchChargerRemote = ::emptyDetail,
            hasLocationPermission = { false },
            locateDevice = { null },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
        )

        controller.refresh()
        advanceUntilIdle()

        val state = controller.ui.value
        assertTrue("state=$state", state.loaded)
        assertFalse(state.loading)
        assertFalse(state.refreshing)
        assertNull(state.error)
        assertEquals(ChargerUiState.PAGE_SIZE, state.visibleLimit)

        val expectedNearest = (101L..110L).toList()
        assertEquals(listOf(expectedNearest), requestedIds)
        assertTrue(expectedNearest.all { id -> state.devices.first { it.id == id }.statusLoaded })
        assertEquals(2, state.devices.first { it.id == 101L }.availablePorts)
        assertFalse(state.devices.first { it.id == 111L }.statusLoaded)
        assertFalse(state.devices.first { it.id == 112L }.statusLoaded)
        assertFalse(state.devices.first { it.id == 201L }.statusLoaded)
        assertFalse(state.devices.first { it.id == 301L }.statusLoaded)

        // 加载更多后按需补拉第 11、12 台
        controller.loadMore()
        controller.ensureStatuses((101L..112L).toList())
        advanceUntilIdle()
        assertEquals(listOf(expectedNearest, listOf(111L, 112L)), requestedIds)
        assertTrue(controller.ui.value.devices.first { it.id == 111L }.statusLoaded)
        assertTrue(controller.ui.value.devices.first { it.id == 112L }.statusLoaded)
    }

    @Test
    fun `切换校区按距离补拉该校区最近十台不重复请求已缓存设备`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val requestedIds = mutableListOf<List<Long>>()
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = { ids ->
                requestedIds += ids
                ids.associateWith { id -> status(id, "IDLE", "CHARGING") }
            },
            fetchChargerRemote = ::emptyDetail,
            hasLocationPermission = { false },
            locateDevice = { null },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
        )

        controller.refresh()
        advanceUntilIdle()
        assertEquals(1, requestedIds.size)

        controller.selectArea(ChargerArea.Wangcheng)
        advanceUntilIdle()
        assertEquals(listOf((101L..110L).toList(), listOf(201L)), requestedIds)
        assertTrue(controller.ui.value.devices.first { it.id == 201L }.statusLoaded)

        // 切回开元不再重复请求已缓存的前十台
        controller.selectArea(ChargerArea.Kaiyuan)
        advanceUntilIdle()
        assertEquals(2, requestedIds.size)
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
            fetchChargerRemote = ::emptyDetail,
            hasLocationPermission = { false },
            locateDevice = { null },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
        )

        controller.refresh()
        advanceUntilIdle()
        controller.loadMore()
        assertEquals(20, controller.ui.value.visibleLimit)
        assertEquals(2, controller.ui.value.devices.first { it.id == 101L }.availablePorts)

        controller.refresh()
        runCurrent()

        val during = controller.ui.value
        assertTrue(during.refreshing)
        assertTrue(during.loaded)
        assertEquals(ChargerUiState.PAGE_SIZE, during.visibleLimit)
        assertEquals(2, during.devices.first { it.id == 101L }.availablePorts)
        assertTrue(during.devices.first { it.id == 101L }.statusLoaded)

        secondBatch.complete(
            (101L..110L).associateWith { id ->
                if (id == 101L) status(id, "IDLE", "CHARGING", "CHARGING", "CHARGING")
                else status(id, "IDLE", "IDLE", "IDLE", "CHARGING")
            },
        )
        advanceUntilIdle()

        val after = controller.ui.value
        assertFalse(after.refreshing)
        assertEquals(1, after.devices.first { it.id == 101L }.availablePorts)
        assertEquals(3, after.devices.first { it.id == 102L }.availablePorts)
        assertFalse(after.devices.first { it.id == 111L }.statusLoaded)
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
            fetchChargerRemote = ::emptyDetail,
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
            fetchChargerRemote = ::emptyDetail,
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
    fun `定位完成后保存正确经纬度并补拉新进入前十的设备`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val requestedIds = mutableListOf<List<Long>>()
        val locateDeferred = CompletableDeferred<DeviceLocation.Fix?>()
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = { ids ->
                requestedIds += ids
                ids.associateWith { id -> status(id, "IDLE", "CHARGING", "CHARGING", "CHARGING") }
            },
            fetchChargerRemote = ::emptyDetail,
            hasLocationPermission = { true },
            locateDevice = { locateDeferred.await() },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
        )

        // 首次刷新先按默认坐标拉取 101..110，此时定位仍挂起
        controller.refresh()
        runCurrent()
        assertEquals(listOf((101L..110L).toList()), requestedIds)
        assertTrue(controller.ui.value.loaded)
        assertFalse(controller.ui.value.devices.first { it.id == 112L }.statusLoaded)

        // 真实定位落在 112 号设备附近，应自动补拉新进入前十的 111、112
        locateDeferred.complete(
            DeviceLocation.Fix(
                lngWgs84 = 112.422146,
                latWgs84 = 34.612323 + 12 * 0.001,
                lngBd09 = 112.428,
                latBd09 = 34.630,
                accuracyMeters = 10f,
                provider = "test",
            ),
        )
        advanceUntilIdle()

        val first = controller.ui.value
        assertTrue(first.usingRealLocation)
        assertEquals(34.624, first.locationLat, 0.01)
        assertEquals(112.422, first.locationLng, 0.01)
        val distFirst = first.devices.first { it.id == 112L }.distanceMeters
        assertNotNull(distFirst)
        assertTrue("预期距 112 号设备 1km 内，实际 ${distFirst}m", distFirst!! < 1_000)
        assertTrue(first.devices.first { it.id == 112L }.statusLoaded)
        assertTrue(first.devices.first { it.id == 111L }.statusLoaded)
        assertEquals(2, requestedIds.size)
        assertTrue(requestedIds[1].containsAll(listOf(111L, 112L)))
        assertTrue(requestedIds[1].size <= ChargerUiState.PAGE_SIZE)

        controller.refresh()
        advanceUntilIdle()

        val distSecond = controller.ui.value.devices.first { it.id == 112L }.distanceMeters
        assertNotNull(distSecond)
        assertTrue("二次刷新后距离仍应在 1km 内，实际 ${distSecond}m", distSecond!! < 1_000)
    }

    @Test
    fun `单次补拉严格限制最多十台且不泄漏在途状态`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val extraCatalog = (1..15).map { index ->
            ChargerController.CatalogCharger(
                id = 500L + index,
                sn = "SN${500 + index}",
                name = "测试${index.toString().padStart(2, '0')}号充电站",
                stationId = ChargerArea.Kaiyuan.stationId!!,
                stationName = "洛阳理工学院开元校区",
                address = "开元大道",
                lat = 34.612323 + index * 0.001,
                lng = 112.422146,
                totalPorts = 4,
            )
        }
        val requestedIds = mutableListOf<List<Long>>()
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { extraCatalog },
            fetchStatusesRemote = { ids ->
                requestedIds += ids
                ids.associateWith { id -> status(id, "IDLE", "CHARGING") }
            },
            fetchChargerRemote = ::emptyDetail,
            hasLocationPermission = { false },
            locateDevice = { null },
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
            locateSpinMinMs = 0L,
        )

        val allIds = (501L..515L).toList()
        controller.ensureStatuses(allIds)
        advanceUntilIdle()
        assertEquals(listOf((501L..510L).toList()), requestedIds)

        // 再次调用应能正常拉取之前被截断的 511..515（未被泄漏到 inFlightStatusIds）
        controller.ensureStatuses(allIds)
        advanceUntilIdle()
        assertEquals(listOf((501L..510L).toList(), (511L..515L).toList()), requestedIds)
    }
}
