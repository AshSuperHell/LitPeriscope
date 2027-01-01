package com.openlit.litkoi.feature.charger

import com.openlit.litkoi.model.ChargerArea
import com.openlit.litkoi.model.ChargerDetailState
import com.openlit.litkoi.model.ChargerDeviceState
import com.openlit.litkoi.model.ChargerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChargerMapperTest {

    @Test
    fun `详情透传经纬度供导航使用`() {
        val ui = ChargerMapper.detail(
            ChargerDetailState(
                id = 19111,
                loaded = true,
                sn = "18090113",
                name = "君合园2号充电站",
                stationName = "君和园充电站",
                address = "科技园街道经三路洛阳蓝郡·汇景湾",
                lat = 34.60063,
                lng = 112.39473,
                totalPorts = 8,
            ),
        )
        assertEquals(34.60063, ui.lat!!, 1e-6)
        assertEquals(112.39473, ui.lng!!, 1e-6)
    }

    @Test
    fun `缺少坐标时不提供导航`() {
        val ui = ChargerMapper.detail(ChargerDetailState(id = 1, loaded = true, address = "未知位置"))
        assertNull(ui.lat)
        assertNull(ui.lng)
    }

    @Test
    fun `状态未加载时刷新中显示刷新中 空闲时显示请刷新`() {
        val device = ChargerDeviceState(
            id = 101L,
            sn = "SN101",
            name = "洛阳理工学院开元校区1号充电站",
            stationId = ChargerArea.Kaiyuan.stationId!!,
            stationName = "洛阳理工学院开元校区",
            address = "开元大道",
            lat = 34.612323,
            lng = 112.422146,
            totalPorts = 10,
            availablePorts = null,
            chargingPorts = null,
            errorPorts = null,
            offline = false,
            statusLoaded = false,
            distanceMeters = 50,
        )

        val refreshing = ChargerMapper.map(
            ChargerUiState(loaded = true, refreshing = true, devices = listOf(device)),
        )
        assertEquals("刷新中", refreshing.items.single().statusLabel)
        assertNull(refreshing.areaFreePorts)

        val idle = ChargerMapper.map(
            ChargerUiState(loaded = true, refreshing = false, devices = listOf(device)),
        )
        assertEquals("请刷新", idle.items.single().statusLabel)
    }

    @Test
    fun `状态已加载时展示空闲插座数与区域总空闲`() {
        val device = ChargerDeviceState(
            id = 101L,
            sn = "SN101",
            name = "洛阳理工学院开元校区1号充电站",
            stationId = ChargerArea.Kaiyuan.stationId!!,
            stationName = "洛阳理工学院开元校区",
            address = "开元大道",
            lat = 34.612323,
            lng = 112.422146,
            totalPorts = 10,
            availablePorts = 4,
            chargingPorts = 6,
            errorPorts = 0,
            offline = false,
            statusLoaded = true,
            distanceMeters = 50,
        )

        val ui = ChargerMapper.map(
            ChargerUiState(loaded = true, devices = listOf(device)),
        )
        assertEquals("空闲 4/10", ui.items.single().statusLabel)
        assertEquals(4, ui.areaFreePorts)
    }

    @Test
    fun `已授权定位且无提示文案时引导点击右下角定位`() {
        val ui = ChargerMapper.map(
            ChargerUiState(
                loaded = true,
                hasLocationPermission = true,
                locationHint = "",
            ),
        )
        assertEquals("点击右下角定位", ui.locationHint)
    }
}
