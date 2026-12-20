package com.luolit.app.feature.campus

import com.luolit.app.feature.bath.ActiveOrderUi
import com.luolit.app.feature.bath.BathUiState
import com.luolit.app.feature.checkin.CheckinUiState
import com.luolit.app.feature.checkin.SignMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「校园生活」页的两个入口。
 *
 * 这里守的是**行尾那个值不能骗人**：澡堂没订单时不能摆一个过期用水码，
 * 查寝没绑定时不能把接口的「当前不可签到」当成结论 —— 那句话读起来像
 * 「今天不用签」，实际是「你还什么都没做」。
 */
class CampusMapperTest {

    private fun rows(bath: BathUiState = BathUiState(), checkin: CheckinUiState = CheckinUiState()) =
        CampusMapper.of(bath, checkin).associateBy { it.key }

    @Test
    fun `两个入口都在`() {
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
        assertEquals("14:00 – 14:30", row.subtitle)
    }

    @Test
    fun `没订单时行尾说未预约`() {
        val row = rows(
            bath = BathUiState(
                bound = true,
                loaded = true,
                bathrooms = listOf(
                    com.luolit.app.feature.bath.BathroomUi(
                        code = "1",
                        name = "开元校区第一浴池",
                        openRange = "14:00 – 22:00",
                        slots = listOf("14:00-14:30"),
                        isDefault = true,
                    ),
                ),
            ),
        ).getValue("campus-bath")
        assertEquals("没订单就直说，别留空", "未预约", row.value)
        assertNull("行尾已经写了，副标题不再重复", row.subtitle)
    }

    @Test
    fun `没绑定时也说未预约并说清下一步`() {
        val row = rows(bath = BathUiState(bound = false)).getValue("campus-bath")
        assertEquals("绑定统一身份后可预约", row.subtitle)
        assertEquals("未预约", row.value)
    }

    @Test
    fun `今天没有开放浴室时说得出来`() {
        val row = rows(bath = BathUiState(bound = true, loaded = true, bathrooms = emptyList()))
            .getValue("campus-bath")
        assertEquals("今天没有开放的浴室", row.subtitle)
        assertEquals("未预约", row.value)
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
        assertEquals("核对位置后签到", row.subtitle)
    }

    @Test
    fun `已签到时副标题带时刻`() {
        val row = rows(
            checkin = CheckinUiState(
                bound = true,
                loaded = true,
                signed = true,
                signedAt = "21:03",
                statusText = "已签到",
            ),
        ).getValue("campus-checkin")
        assertEquals("21:03 已签到", row.subtitle)
    }

    @Test
    fun `状态值与解释重复时只留一个`() {
        val row = rows(
            checkin = CheckinUiState(
                bound = true,
                loaded = true,
                statusText = "非考勤日",
                statusDetail = "今天不是考勤日",
            ),
        ).getValue("campus-checkin")
        assertEquals("非考勤日", row.value)
        assertNull("同一个意思不该写两行", row.subtitle)

        val done = rows(
            checkin = CheckinUiState(
                bound = true,
                loaded = true,
                statusText = "已正常归宿",
                statusDetail = "系统已登记正常归宿，不用再签",
            ),
        ).getValue("campus-checkin")
        assertNull("没有下一步动作就不写副标题", done.subtitle)
    }

    @Test
    fun `有下一步动作时副标题留着`() {
        val row = rows(
            checkin = CheckinUiState(
                bound = true,
                loaded = true,
                statusText = "未到时段",
                statusDetail = "还没到签到时段，到点后这里会亮起来",
            ),
        ).getValue("campus-checkin")
        assertEquals("到点后可签到", row.subtitle)

        val qr = rows(
            checkin = CheckinUiState(
                bound = true,
                loaded = true,
                statusText = "未到时段",
                statusDetail = "这学期用的是扫码签到，要到现场用官方页扫",
                mode = SignMode.QrCode,
            ),
        ).getValue("campus-checkin")
        assertEquals("需到现场扫码", qr.subtitle)
    }

    @Test
    fun `没绑定时不给状态值`() {
        val row = rows(checkin = CheckinUiState(bound = false, statusText = "当前不可签到"))
            .getValue("campus-checkin")
        assertNull("没绑定时摆一个签到状态，读起来像已经签过了", row.value)
        assertTrue(row.subtitle!!.contains("绑定"))
    }
}
