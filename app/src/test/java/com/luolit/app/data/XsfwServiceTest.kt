package com.luolit.app.data

import com.luolit.app.core.data.campus.XsfwService
import com.luolit.app.data.checkin.CheckinController
import com.luolit.app.feature.checkin.CheckinMapper
import com.luolit.app.notify.CheckinReminderScheduler
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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

    /**
     * 选角色那一步会用 `Set-Cookie` 重发 `/xsfw` 下的 `_WEU`，带角色与数据权限。
     *
     * OkHttp 不维护 cookie 罐，这份新值必须手动合并 —— 漏了就一直是 403。
     * 这里守的是合并逻辑本身：同名覆盖、别的键原样保留、空值视为删除。
     */
    @Test
    fun `Set-Cookie 合并保留其他键并覆盖同名键`() {
        val cookie = "_WEU=old; JSESSIONID=abc; route=xyz"
        val merged = XsfwService.mergeSetCookie(
            cookie,
            listOf("_WEU=new-value; Path=/xsfw; HttpOnly; Secure"),
        )
        assertTrue("_WEU 要被换掉：$merged", merged.contains("_WEU=new-value"))
        assertFalse("旧值不该留下：$merged", merged.contains("_WEU=old"))
        assertTrue("其他键要保留：$merged", merged.contains("JSESSIONID=abc"))
        assertTrue("其他键要保留：$merged", merged.contains("route=xyz"))
    }

    @Test
    fun `Set-Cookie 为空值时删除该键`() {
        val merged = XsfwService.mergeSetCookie(
            "_WEU=old; JSESSIONID=abc",
            listOf("_WEU=; Max-Age=0; Path=/xsfw"),
        )
        assertFalse("空值等于删除：$merged", merged.contains("_WEU"))
        assertTrue("别的键不受影响：$merged", merged.contains("JSESSIONID=abc"))
    }

    @Test
    fun `没有 Set-Cookie 时原样返回`() {
        val cookie = "_WEU=old; JSESSIONID=abc"
        assertEquals(cookie, XsfwService.mergeSetCookie(cookie, emptyList()))
    }

    @Test
    fun `查寝磁盘缓存跨天自动失效且当日快照完整还原布尔状态`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val store = Store(ctx)
        val zone = ZoneId.of("Asia/Shanghai")
        val yesterday = LocalDate.of(2026, 12, 10)
        val today = LocalDate.of(2026, 12, 11)
        val yesterdayAt = ZonedDateTime.of(yesterday.atTime(20, 35), zone).toInstant().toEpochMilli()
        val todayAt = ZonedDateTime.of(today.atTime(19, 0), zone).toInstant().toEpochMilli()

        store.clearCheckin()
        // 昨天是非考勤日：今天冷启动读缓存不能把昨天的「非考勤日」当成今天展示
        store.saveCheckinStatus(
            XsfwService.CheckinStatus(cqfs = "2", inDate = false, inTime = false, kqrq = "2026-12-10", isCqmd = true),
            at = yesterdayAt,
        )
        val staleUi = CheckinController.readCachedState(store, today = today, zone = zone)
        assertFalse("昨天的查寝状态不得当成今日已加载", staleUi.loaded)
        assertEquals("", staleUi.statusText)

        // 今天保活探针写入「未到时段」：冷启动还原后 inDate/isCqmd 必须为 true，副标题不能错说成非考勤日
        store.saveCheckinStatus(
            XsfwService.CheckinStatus(cqfs = "2", inDate = true, inTime = false, kqrq = "2026-12-11", isCqmd = true),
            at = todayAt,
        )
        val todayUi = CheckinController.readCachedState(store, today = today, zone = zone)
        assertTrue(todayUi.loaded)
        assertTrue(todayUi.inDate)
        assertTrue(todayUi.isCqmd)
        assertFalse(todayUi.inTime)
        val mapped = CheckinMapper.of(todayUi)
        assertEquals("未到时段", mapped.statusText)
        assertTrue("当日未到时段解释不能误报非考勤日：${mapped.statusDetail}", mapped.statusDetail.contains("到点"))

        // 旧版缓存（无 snapshot 标记、仅有今日文案）也应正确反推布尔值
        store.checkinHasSnapshot = false
        val legacyUi = CheckinController.readCachedState(store, today = today, zone = zone)
        assertTrue(legacyUi.loaded)
        assertTrue(legacyUi.inDate)
        assertTrue(legacyUi.isCqmd)
        assertTrue(CheckinMapper.of(legacyUi).statusDetail.contains("到点"))

        store.clearCheckin()
    }

    @Test
    fun `保活探针仅在晚间窗口且今日未提醒且需打卡时触发补检提醒`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val needSign = XsfwService.CheckinStatus(inDate = true, inTime = true, isCqmd = true)
        val inWindow = ZonedDateTime.of(LocalDateTime.of(2026, 12, 11, 20, 50), zone).toInstant().toEpochMilli()
        val beforeWindow = ZonedDateTime.of(LocalDateTime.of(2026, 12, 11, 20, 30), zone).toInstant().toEpochMilli()
        val afterWindow = ZonedDateTime.of(LocalDateTime.of(2026, 12, 11, 22, 35), zone).toInstant().toEpochMilli()

        assertTrue(CheckinReminderScheduler.shouldCatchUpReminder(inWindow, true, "", needSign, zone))
        assertFalse(CheckinReminderScheduler.shouldCatchUpReminder(inWindow, true, "2026-12-11", needSign, zone))
        assertFalse(CheckinReminderScheduler.shouldCatchUpReminder(inWindow, false, "", needSign, zone))
        assertFalse(CheckinReminderScheduler.shouldCatchUpReminder(beforeWindow, true, "", needSign, zone))
        assertFalse(CheckinReminderScheduler.shouldCatchUpReminder(afterWindow, true, "", needSign, zone))
        assertFalse(CheckinReminderScheduler.shouldCatchUpReminder(inWindow, true, "", needSign.copy(hasQd = true), zone))
        assertFalse(CheckinReminderScheduler.shouldCatchUpReminder(inWindow, true, "", needSign.copy(inDate = false), zone))
    }

    @Test
    fun `isAlarmStale 在晚间查寝延迟窗口内不得把今晚闹钟覆写成明天`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val tonight2035 = ZonedDateTime.of(LocalDateTime.of(2026, 12, 16, 20, 35), zone).toInstant().toEpochMilli()
        val at2036 = ZonedDateTime.of(LocalDateTime.of(2026, 12, 16, 20, 36), zone).toInstant().toEpochMilli()
        val at2050 = ZonedDateTime.of(LocalDateTime.of(2026, 12, 16, 20, 50), zone).toInstant().toEpochMilli()
        val at2234 = ZonedDateTime.of(LocalDateTime.of(2026, 12, 16, 22, 34), zone).toInstant().toEpochMilli()
        val at2235 = ZonedDateTime.of(LocalDateTime.of(2026, 12, 16, 22, 35), zone).toInstant().toEpochMilli()
        val nextMorning = ZonedDateTime.of(LocalDateTime.of(2026, 12, 17, 8, 0), zone).toInstant().toEpochMilli()

        // 未排闹钟必须重排
        assertTrue(CheckinReminderScheduler.isAlarmStale(scheduled = false, nextAt = tonight2035, nowMillis = at2036, zone = zone))

        // 无精确闹钟权限 / Doze 推迟时，20:36 ~ 22:34 绝不能判 stale 覆写成明天
        assertFalse(CheckinReminderScheduler.isAlarmStale(scheduled = true, nextAt = tonight2035, nowMillis = at2036, zone = zone))
        assertFalse(CheckinReminderScheduler.isAlarmStale(scheduled = true, nextAt = tonight2035, nowMillis = at2050, zone = zone))
        assertFalse(CheckinReminderScheduler.isAlarmStale(scheduled = true, nextAt = tonight2035, nowMillis = at2234, zone = zone))

        // 22:35 窗口彻底结束后，若仍未触发则视为断链，安全重排到次日 20:35
        assertTrue(CheckinReminderScheduler.isAlarmStale(scheduled = true, nextAt = tonight2035, nowMillis = at2235, zone = zone))
        assertTrue(CheckinReminderScheduler.isAlarmStale(scheduled = true, nextAt = tonight2035, nowMillis = nextMorning, zone = zone))

        // 老版本升级上来 nextAt == 0 但旧 PendingIntent 仍在：晚间窗口内不误杀，窗口外补排
        assertFalse(CheckinReminderScheduler.isAlarmStale(scheduled = true, nextAt = 0L, nowMillis = at2036, zone = zone))
        assertTrue(CheckinReminderScheduler.isAlarmStale(scheduled = true, nextAt = 0L, nowMillis = nextMorning, zone = zone))
        assertTrue(CheckinReminderScheduler.isAlarmStale(scheduled = true, nextAt = 0L, nowMillis = at2235, zone = zone))
    }

    @Test
    fun `httpStatusException 区分 401_403 登录失效与 502_503_504 网关高峰拥堵`() {
        val e401 = XsfwService.httpStatusException(401)
        assertTrue(e401.auth)
        val e403 = XsfwService.httpStatusException(403)
        assertTrue(e403.auth)

        for (code in listOf(502, 503, 504)) {
            val e = XsfwService.httpStatusException(code)
            assertFalse("HTTP $code 不得判定为登录失效", e.auth)
            assertTrue("HTTP $code 应明确提示高峰拥堵：${e.message}", e.message.orEmpty().contains("拥堵"))
            assertFalse("HTTP $code 不得误导为登录校验失败：${e.message}", e.message.orEmpty().contains("登录"))
        }

        val e500 = XsfwService.httpStatusException(500)
        assertFalse(e500.auth)
    }

    @Test
    fun `shouldCancelNotification 在今晚已提醒但未到时段时不误撤回，跨天或已签时撤回`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val tonight2045 = ZonedDateTime.of(LocalDateTime.of(2026, 12, 20, 20, 45), zone).toInstant().toEpochMilli()
        val nextMorning = ZonedDateTime.of(LocalDateTime.of(2026, 12, 21, 8, 0), zone).toInstant().toEpochMilli()
        val preWindowPending = XsfwService.CheckinStatus(inDate = true, inTime = false, isCqmd = true)

        // 今晚 20:35 已提醒但正式签到还没开始：绝不能因为 !inTime 就把通知撤掉
        assertFalse(
            CheckinReminderScheduler.shouldCancelNotification(
                status = preWindowPending,
                nowMillis = tonight2045,
                lastNotifiedDate = "2026-12-20",
                zone = zone,
            ),
        )
        // 跨过零点后，昨晚没签的残留通知应当清理掉
        assertTrue(
            CheckinReminderScheduler.shouldCancelNotification(
                status = preWindowPending,
                nowMillis = nextMorning,
                lastNotifiedDate = "2026-12-20",
                zone = zone,
            ),
        )
        // 当晚尚未提醒过时返回 true（无害）
        assertTrue(
            CheckinReminderScheduler.shouldCancelNotification(
                status = preWindowPending,
                nowMillis = tonight2045,
                lastNotifiedDate = "",
                zone = zone,
            ),
        )
        // 已签到 / 正常归宿 / 非考勤日 → 无论何时都应撤回
        assertTrue(
            CheckinReminderScheduler.shouldCancelNotification(
                status = preWindowPending.copy(hasQd = true),
                nowMillis = tonight2045,
                lastNotifiedDate = "2026-12-20",
                zone = zone,
            ),
        )
        assertTrue(
            CheckinReminderScheduler.shouldCancelNotification(
                status = preWindowPending.copy(isZcgs = true),
                nowMillis = tonight2045,
                lastNotifiedDate = "2026-12-20",
                zone = zone,
            ),
        )
        assertTrue(
            CheckinReminderScheduler.shouldCancelNotification(
                status = preWindowPending.copy(inDate = false),
                nowMillis = tonight2045,
                lastNotifiedDate = "2026-12-20",
                zone = zone,
            ),
        )
    }

    @Test
    fun `shouldPrioritizeXsfw 与 shouldFallbackCatchUp 窗口边界准确`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val at1959 = ZonedDateTime.of(LocalDateTime.of(2026, 12, 20, 19, 59), zone).toInstant().toEpochMilli()
        val at2000 = ZonedDateTime.of(LocalDateTime.of(2026, 12, 20, 20, 0), zone).toInstant().toEpochMilli()
        val at2045 = ZonedDateTime.of(LocalDateTime.of(2026, 12, 20, 20, 45), zone).toInstant().toEpochMilli()
        val at2050 = ZonedDateTime.of(LocalDateTime.of(2026, 12, 20, 20, 50), zone).toInstant().toEpochMilli()
        val at2230 = ZonedDateTime.of(LocalDateTime.of(2026, 12, 20, 22, 30), zone).toInstant().toEpochMilli()
        val at2236 = ZonedDateTime.of(LocalDateTime.of(2026, 12, 20, 22, 36), zone).toInstant().toEpochMilli()

        assertFalse(CheckinReminderScheduler.shouldPrioritizeXsfw(at1959, zone))
        assertTrue(CheckinReminderScheduler.shouldPrioritizeXsfw(at2000, zone))
        assertTrue(CheckinReminderScheduler.shouldPrioritizeXsfw(at2230, zone))
        assertFalse(CheckinReminderScheduler.shouldPrioritizeXsfw(at2236, zone))

        assertFalse(CheckinReminderScheduler.shouldFallbackCatchUp(at2045, true, "", zone))
        assertTrue(CheckinReminderScheduler.shouldFallbackCatchUp(at2050, true, "", zone))
        assertTrue(CheckinReminderScheduler.shouldFallbackCatchUp(at2230, true, "", zone))
        assertFalse(CheckinReminderScheduler.shouldFallbackCatchUp(at2050, false, "", zone))
        assertFalse(CheckinReminderScheduler.shouldFallbackCatchUp(at2050, true, "2026-12-20", zone))
        assertFalse(CheckinReminderScheduler.shouldFallbackCatchUp(at2236, true, "", zone))
    }
}
