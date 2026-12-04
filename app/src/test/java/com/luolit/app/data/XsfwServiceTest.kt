package com.luolit.app.data

import com.luolit.app.notify.CheckinReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import com.luolit.app.core.data.campus.XsfwService

/**
 * [XsfwService] 与 [CheckinReminderScheduler] 单元测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class XsfwServiceTest {

    @Test
    fun `hasSession 要求同时存在非空的 JSESSIONID 和 _WEU`() {
        assertTrue(XsfwService.hasSession("JSESSIONID=abc123; _WEU=xyz789; route=1"))
        assertFalse(XsfwService.hasSession("JSESSIONID=abc123; route=1"))
        assertFalse(XsfwService.hasSession("_WEU=xyz789"))
        assertFalse(XsfwService.hasSession("JSESSIONID=abc123; _WEU="))
        assertFalse(XsfwService.hasSession("JSESSIONID=; _WEU=xyz789"))
        assertFalse(XsfwService.hasSession(""))
        assertFalse(XsfwService.hasSession(null))
    }

    @Test
    fun `WGS84 到 BD09 转换与测距范围判定准确`() {
        // 洛阳开元校区大致 WGS84 坐标转换到 BD09 后应偏移百米级且在合理区间
        val wgsLng = 112.414
        val wgsLat = 34.611
        val bd = XsfwService.wgs84ToBd09(wgsLng, wgsLat)
        assertTrue(bd.lng > wgsLng && bd.lng < wgsLng + 0.02)
        assertTrue(bd.lat > wgsLat && bd.lat < wgsLat + 0.02)

        val points = listOf(
            XsfwService.CheckinPoint(lng = bd.lng + 0.002, lat = bd.lat, radiusMeters = 100.0, name = "较远点"),
            XsfwService.CheckinPoint(lng = bd.lng + 0.0003, lat = bd.lat, radiusMeters = 100.0, name = "子衿公寓"),
        )
        val nearest = XsfwService.pickNearest(bd.lng, bd.lat, points)
        assertNotNull(nearest)
        assertEquals("子衿公寓", nearest!!.point.name)
        assertTrue(nearest.distanceMeters in 10.0..50.0)
        assertTrue(nearest.inRange)

        val farNearest = XsfwService.pickNearest(bd.lng + 0.01, bd.lat, points)
        assertNotNull(farNearest)
        assertFalse(farNearest!!.inRange)
    }

    @Test
    fun `parseKqInfo 与状态判定覆盖可签到、已签到、非考勤日、不在名单、请假和扫码`() {
        val cqfsLoc = XsfwService.parseCqfs("""{"code":"0","data":{"CQFS":"2"}}""")
        assertEquals("2", cqfsLoc)

        val readyJson = """
            {
              "code": "0",
              "data": {
                "CONFIG_INFO": {"IN_DATE": true, "IN_TIME": true, "KQRQ": "2026-12-03"},
                "QD_INFO": {"hasQd": false, "IS_ZCGS": false, "IS_WG": false},
                "DD_LIST": [{"JDZB": 112.425349, "WDZB": 34.619898, "YXFW": 100, "QDDD": "子衿学生公寓"}],
                "IS_QJ": false,
                "IS_CQMD": true
              }
            }
        """.trimIndent()
        val ready = XsfwService.parseKqInfo(readyJson, cqfsLoc)
        assertTrue(ready.canSign)
        assertTrue(ready.needsReminderTonight)
        assertEquals("可立即签到", ready.statusBadge())
        assertEquals(1, ready.points.size)
        assertEquals("子衿学生公寓", ready.points[0].name)

        // 已签到 / 正常归宿 -> 均不需再签，也不推送夜间提醒
        assertFalse(ready.copy(hasQd = true, qdsj = "12/03 20:40").canSign)
        assertFalse(ready.copy(hasQd = true).needsReminderTonight)
        assertEquals("已签到", ready.copy(hasQd = true).statusBadge())
        assertFalse(ready.copy(isZcgs = true).canSign)
        assertFalse(ready.copy(isZcgs = true).needsReminderTonight)

        // 非考勤日 / 不在名单 / 请假
        assertFalse(ready.copy(inDate = false).canSign)
        assertFalse(ready.copy(inDate = false).needsReminderTonight)
        assertEquals("非考勤日", ready.copy(inDate = false).statusBadge())
        assertFalse(ready.copy(isCqmd = false).canSign)
        assertEquals("不在名单", ready.copy(isCqmd = false).statusBadge())
        assertFalse(ready.copy(isQj = true).canSign)
        assertEquals("离校请假", ready.copy(isQj = true).statusBadge())

        // 考勤日但未到时段 -> 不能立刻签，但 20:35 若已入名单仍应提醒
        val beforeTime = ready.copy(inTime = false)
        assertFalse(beforeTime.canSign)
        assertTrue(beforeTime.needsReminderTonight)
        assertEquals("未到时段", beforeTime.statusBadge())

        // 扫码签到方式不可走定位接口提交
        val scanMode = ready.copy(cqfs = "1")
        assertFalse(scanMode.canSign)
        assertEquals("扫码查寝", scanMode.statusBadge())

        val (signOk, signMsg) = XsfwService.parseSignResult("""{"code":"0","msg":"签到成功"}""")
        assertTrue(signOk)
        assertEquals("签到成功", signMsg)
    }

    @Test
    fun `CheckinReminderScheduler 在 20_35 前后分别排当天与次日`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val before = ZonedDateTime.of(LocalDateTime.of(2026, 12, 3, 20, 10), zone).toInstant().toEpochMilli()
        val nextBefore = ZonedDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(CheckinReminderScheduler.nextTriggerMillis(before, zone)),
            zone,
        )
        assertEquals(3, nextBefore.dayOfMonth)
        assertEquals(20, nextBefore.hour)
        assertEquals(35, nextBefore.minute)

        val after = ZonedDateTime.of(LocalDateTime.of(2026, 12, 3, 20, 36), zone).toInstant().toEpochMilli()
        val nextAfter = ZonedDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(CheckinReminderScheduler.nextTriggerMillis(after, zone)),
            zone,
        )
        assertEquals(4, nextAfter.dayOfMonth)
        assertEquals(20, nextAfter.hour)
        assertEquals(35, nextAfter.minute)
    }
}
