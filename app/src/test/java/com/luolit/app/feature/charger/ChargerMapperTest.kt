package com.luolit.app.feature.charger

import com.luolit.app.model.ChargerDetailState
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
}
