package com.luolit.app.data.charger

import com.luolit.app.core.data.charger.ChargerService
import com.luolit.app.data.DeviceLocation
import com.luolit.app.model.ChargerArea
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

    private val sampleCatalog = listOf(
        ChargerController.CatalogCharger(
            id = 101L,
            sn = "SN101",
            name = "开元1号充电站",
            stationId = ChargerArea.Kaiyuan.stationId!!,
            stationName = "洛阳理工学院开元校区",
            address = "开元大道",
            lat = 34.612323,
            lng = 112.422146,
            totalPorts = 4,
        ),
        ChargerController.CatalogCharger(
            id = 201L,
            sn = "SN201",
            name = "王城1号充电站",
            stationId = ChargerArea.Wangcheng.stationId!!,
            stationName = "洛阳理工学院王城校区",
            address = "王城大道",
            lat = 34.609895,
            lng = 112.435709,
            totalPorts = 4,
        ),
        ChargerController.CatalogCharger(
            id = 301L,
            sn = "SN301",
            name = "九都1号充电站",
            stationId = ChargerArea.Jiudu.stationId!!,
            stationName = "洛阳理工学院九都校区",
            address = "九都东路",
            lat = 34.649947,
            lng = 112.414026,
            totalPorts = 2,
        ),
    )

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
    fun `首次进入刷新一次即拉齐各校区站点实时状态`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val requestedIds = mutableListOf<List<Long>>()
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = { ids ->
                requestedIds += ids
                mapOf(
                    101L to status(101L, "IDLE", "IDLE", "CHARGING", "CHARGING"),
                    201L to status(201L, "IDLE", "CHARGING", "CHARGING", "CHARGING"),
                    301L to status(301L, "IDLE", "IDLE"),
                )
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
        assertEquals(listOf(listOf(101L, 201L, 301L)), requestedIds)
        assertEquals(3, state.devices.size)
        assertTrue(state.devices.all { it.statusLoaded })
        assertEquals(2, state.devices.first { it.id == 101L }.availablePorts)
        assertEquals(1, state.devices.first { it.id == 201L }.availablePorts)
        assertEquals(2, state.devices.first { it.id == 301L }.availablePorts)

        // 切换到王城/九都直接复用已拉取的实时状态，不额外发请求
        controller.selectArea(ChargerArea.Wangcheng)
        controller.ensureStatuses(state.devices.filter { it.stationId == ChargerArea.Wangcheng.stationId }.map { it.id })
        controller.selectArea(ChargerArea.Jiudu)
        controller.ensureStatuses(state.devices.filter { it.stationId == ChargerArea.Jiudu.stationId }.map { it.id })
        advanceUntilIdle()
        assertEquals(1, requestedIds.size)
    }

    @Test
    fun `再次进入自动刷新期间保留旧状态并在完成后更新为最新状态`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var callCount = 0
        val secondBatch = CompletableDeferred<Map<Long, ChargerService.Status>>()
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = {
                callCount++
                if (callCount == 1) {
                    mapOf(
                        101L to status(101L, "IDLE", "IDLE", "CHARGING", "CHARGING"),
                        201L to status(201L, "IDLE", "CHARGING", "CHARGING", "CHARGING"),
                        301L to status(301L, "IDLE", "CHARGING"),
                    )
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
        assertEquals(2, controller.ui.value.devices.first { it.id == 101L }.availablePorts)

        controller.refresh()
        runCurrent()

        val during = controller.ui.value
        assertTrue(during.refreshing)
        assertTrue(during.loaded)
        assertEquals(2, during.devices.first { it.id == 101L }.availablePorts)
        assertTrue(during.devices.first { it.id == 101L }.statusLoaded)

        secondBatch.complete(
            mapOf(
                101L to status(101L, "IDLE", "CHARGING", "CHARGING", "CHARGING"),
                201L to status(201L, "IDLE", "IDLE", "IDLE", "CHARGING"),
                301L to status(301L, "CHARGING", "CHARGING"),
            ),
        )
        advanceUntilIdle()

        val after = controller.ui.value
        assertFalse(after.refreshing)
        assertEquals(1, after.devices.first { it.id == 101L }.availablePorts)
        assertEquals(3, after.devices.first { it.id == 201L }.availablePorts)
        assertEquals(0, after.devices.first { it.id == 301L }.availablePorts)
    }

    @Test
    fun `首次刷新状态接口失败时仍展示目录并可在下次刷新恢复`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var shouldFail = true
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = {
                if (shouldFail) throw IllegalStateException("网络异常")
                mapOf(101L to status(101L, "IDLE", "IDLE", "CHARGING", "CHARGING"))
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
        assertEquals(3, failed.devices.size)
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
            fetchStatusesRemote = {
                if (shouldFail) throw IllegalStateException("超时")
                mapOf(101L to status(101L, "IDLE", "IDLE", "IDLE", "CHARGING"))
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
    fun `定位完成后保存正确经纬度供后续刷新复用`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val controller = ChargerController(
            scope = this,
            loadCatalogData = { sampleCatalog },
            fetchStatusesRemote = {
                mapOf(101L to status(101L, "IDLE", "CHARGING", "CHARGING", "CHARGING"))
            },
            fetchChargerRemote = ::emptyDetail,
            hasLocationPermission = { true },
            locateDevice = {
                DeviceLocation.Fix(
                    lngWgs84 = 112.422146,
                    latWgs84 = 34.612323,
                    lngBd09 = 112.428,
                    latBd09 = 34.618,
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
        assertEquals(34.61, first.locationLat, 0.05)
        assertEquals(112.42, first.locationLng, 0.05)
        val distFirst = first.devices.first { it.id == 101L }.distanceMeters
        assertNotNull(distFirst)
        assertTrue("预期距开元校区 1km 内，实际 ${distFirst}m", distFirst!! < 1_000)

        controller.refresh()
        advanceUntilIdle()

        val distSecond = controller.ui.value.devices.first { it.id == 101L }.distanceMeters
        assertNotNull(distSecond)
        assertTrue("二次刷新后距离仍应在 1km 内，实际 ${distSecond}m", distSecond!! < 1_000)
    }
}
