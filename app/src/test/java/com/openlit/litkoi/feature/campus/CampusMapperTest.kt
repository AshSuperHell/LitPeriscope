package com.openlit.litkoi.feature.campus

import com.openlit.litkoi.feature.attendance.AttendanceTaskUi
import com.openlit.litkoi.feature.attendance.AttendanceUiState
import com.openlit.litkoi.feature.bath.ActiveOrderUi
import com.openlit.litkoi.feature.bath.BathUiState
import com.openlit.litkoi.feature.bath.BathroomUi
import com.openlit.litkoi.feature.checkin.CheckinUiState
import com.openlit.litkoi.feature.checkin.SignMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

//「校园生活」两个入口：都只占一行，状态收进行尾值，避免带副标题时右侧箭头与标题错位。
class CampusMapperTest {

    private fun rows(
        bath: BathUiState = BathUiState(),
        checkin: CheckinUiState = CheckinUiState(),
        attendance: AttendanceUiState = AttendanceUiState(),
    ) = CampusMapper.of(bath, checkin, attendance).associateBy { it.key }

    @Test
    fun `两个入口都在且用水服务已改名`() {
        val rows = CampusMapper.of(BathUiState(), CheckinUiState())
        assertEquals(listOf("campus-bath", "campus-checkin"), rows.map { it.key })
        assertEquals("用水服务", rows.first().title)
    }

    @Test
    fun `有订单时行尾就是用水码`() {
        val bath = BathUiState(
            bound = true,
            loaded = true,
            active = ActiveOrderUi(
                code = "482913",
                roomName = "开元校区第一浴池",
                timeRange = "14:00 – 14:30",
                remaining = "还剩 12 分钟",
                dateLabel = "今天",
                orderNo = "A1",
            ),
        )
        val row = rows(bath = bath).getValue("campus-bath")
        assertEquals("482913", row.value)
    }

    @Test
    fun `没订单时行尾说未预约`() {
        val row = rows(
            bath = BathUiState(
                bound = true,
                loaded = true,
                bathrooms = listOf(
                    BathroomUi(
                        code = "1",
                        name = "开元校区第一浴池",
                        openRange = "14:00 – 22:00",
                        slots = listOf("14:00-14:30"),
                        isDefault = true,
                    ),
                ),
            ),
        ).getValue("campus-bath")
        assertEquals("未预约", row.value)
    }

    @Test
    fun `没绑定时用水服务说未绑定`() {
        val row = rows(bath = BathUiState(bound = false)).getValue("campus-bath")
        assertEquals("未绑定", row.value)
    }

    @Test
    fun `今天没有开放浴室时说得出来`() {
        val row = rows(bath = BathUiState(bound = true, loaded = true, bathrooms = emptyList()))
            .getValue("campus-bath")
        assertEquals("今日未开放", row.value)
    }

    @Test
    fun `查寝行尾用查寝页自己的状态口径`() {
        val checkin = CheckinUiState(
            bound = true,
            loaded = true,
            statusText = "可立即签到",
            statusDetail = "在签到时段内，核对下面的位置后点签到",
            canSign = true,
            mode = SignMode.Location,
        )
        val row = rows(checkin = checkin).getValue("campus-checkin")
        assertEquals("可立即签到", row.value)
    }

    @Test
    fun `已签到时行尾带时刻`() {
        val row = rows(
            checkin = CheckinUiState(
                bound = true,
                loaded = true,
                signed = true,
                signedAt = "21:03",
                statusText = "已签到",
            ),
        ).getValue("campus-checkin")
        assertEquals("21:03 已签到", row.value)
    }

    @Test
    fun `没签到时行尾显示当前状态`() {
        val row = rows(
            checkin = CheckinUiState(
                bound = true,
                loaded = true,
                statusText = "未到时段",
                statusDetail = "还没到签到时段，到点后这里会亮起来",
            ),
        ).getValue("campus-checkin")
        assertEquals("未到时段", row.value)
    }

    @Test
    fun `没绑定时不给状态值`() {
        val row = rows(checkin = CheckinUiState(bound = false, statusText = "当前不可签到"))
            .getValue("campus-checkin")
        assertNull(row.value)
    }

    @Test
    fun `合并入口同时显示查寝与签到摘要`() {
        val attendance = AttendanceUiState(
            bound = true,
            loaded = true,
            tasks = listOf(
                AttendanceTaskUi(
                    rwbh = "R1",
                    title = "元旦打卡",
                    timeRange = "11:00 - 23:00",
                    methodLabel = "定位签到",
                    statusText = "待签到",
                    statusDetail = "",
                    canSign = true,
                    nativeLocationOnly = true,
                    inRange = true,
                    buttonLabel = "一键签到",
                    buttonEnabled = true,
                ),
            ),
        )
        val row = rows(
            checkin = CheckinUiState(
                bound = true,
                loaded = true,
                statusText = "未到时段",
            ),
            attendance = attendance,
        ).getValue("campus-checkin")
        assertEquals("签到与查寝", row.title)
        assertEquals("查寝未到 · 签到待签", row.value)
    }

    @Test
    fun `只有签到时入口也能显示状态`() {
        val attendance = AttendanceUiState(
            bound = true,
            loaded = true,
            tasks = listOf(
                AttendanceTaskUi(
                    rwbh = "R1",
                    title = "元旦打卡",
                    timeRange = "11:00 - 23:00",
                    methodLabel = "定位签到",
                    statusText = "已签到",
                    statusDetail = "",
                    signed = true,
                    buttonLabel = "今天已签到",
                ),
            ),
        )
        val row = rows(attendance = attendance).getValue("campus-checkin")
        assertEquals("签到与查寝", row.title)
        assertTrue(row.value == "签到已签")
    }
}
