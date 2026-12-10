package com.luolit.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.data.security.SyncSecret
import com.luolit.app.core.data.sync.SyncCard
import com.luolit.app.core.data.sync.SyncChannel
import com.luolit.app.core.data.sync.SyncCodec
import com.luolit.app.core.data.sync.SyncPrefs
import com.luolit.app.core.data.sync.ExamRecords
import com.luolit.app.core.data.sync.RecordSync
import com.luolit.app.core.data.sync.WebDav
import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Grades
import com.luolit.app.core.model.Week
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * WebDAV 配置的存取：密码必须加密落盘，偏好导入不能把「没设置过」写成显式值。
 *
 * 这两件事都是「看起来对、实际出错很久才发现」的那种：
 *  - 密码明文躺在偏好文件里，只有 root 或备份泄露时才暴露，平时没人会注意到；
 *  - 偏好导入时把空串写回去，会把另一台设备上的主题、页面排布悄悄清成默认。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DavStoreTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val prefs
        get() = context.getSharedPreferences("litkb", Context.MODE_PRIVATE)

    @Before
    fun clear() {
        prefs.edit().clear().commit()
        Store(context).clearAll()
    }

    @Test
    fun `离线删考试后重启 旧网盘记录不会重新出现`() {
        val store = Store(context)
        val exam = Exam("2026-12-21", "09:00", "10:00", "高数", "A101", manual = true, id = "m1")
        assertTrue(store.writeManualExams(listOf(exam)))
        val stale = store.readExamRecords()
        assertTrue(store.writeManualExams(emptyList()))

        val restarted = Store(context)
        restarted.mergeExamRecords(stale)
        assertTrue(restarted.readManualExams().isEmpty())
        val deletion = restarted.readExamRecords().getValue("id:m1")
        val newer = RecordSync.seed(ExamRecords.values(listOf(exam.copy(place = "B203"))), deletion.changedAt + 1)
        assertTrue(restarted.mergeExamRecords(newer))
        assertEquals("B203", Store(context).readManualExams().single().place)
    }

    @Test
    fun `设置写入分别记时间且导入不会重记本机未改的设置`() {
        val store = Store(context)
        store.preference.themeMode = "Dark"
        val theme = store.preference.readPrefRecords().getValue("themeMode")
        store.preference.nickname = "小罗"
        val nickname = store.preference.readPrefRecords().getValue("nickname")
        assertTrue(nickname.changedAt > theme.changedAt)
        assertEquals(theme, store.preference.readPrefRecords().getValue("themeMode"))

        val cloud = RecordSync.seed(mapOf("nickname" to JsonPrimitive("")), nickname.changedAt + 1)
        assertTrue(store.preference.mergePrefRecords(cloud))
        val restarted = Store(context).preference
        assertEquals("Dark", restarted.themeMode)
        assertEquals("", restarted.nickname)
        assertEquals(theme, restarted.readPrefRecords().getValue("themeMode"))
        assertEquals(cloud.getValue("nickname"), restarted.readPrefRecords().getValue("nickname"))
    }

    @Test
    fun `默认指向坚果云`() {
        val store = Store(context)
        assertEquals(WebDav.JIANGUOYUN_URL, store.preference.davServer)
        assertEquals("/luolit", store.preference.davDirectory)
        assertFalse("默认没有密码", store.preference.davHasPassword)
        assertTrue("自动同步默认开：开关接线前就是每次刷新都传，升级不该让老用户的云端存档静默停掉", store.preference.davAutoUpload)
    }

    @Test
    fun `三个通道各有独立的基线`() {
        val store = Store(context)
        // 分开记的理由：改主题只该让设置那一路的基线失效，考试的基线要留着
        store.preference.davExamsHash = "exams-hash"
        store.preference.davPrefsHash = "prefs-hash"
        store.preference.davTimetableHash = "table-hash"

        assertEquals("exams-hash", store.preference.davBaseline(SyncChannel.Exams.key))
        assertEquals("prefs-hash", store.preference.davBaseline(SyncChannel.Prefs.key))
        assertEquals("table-hash", store.preference.davBaseline(SyncChannel.Timetable.key))
        assertEquals("", store.preference.davBaseline("nope"))

        store.preference.setDavBaseline(SyncChannel.Prefs.key, "changed")
        assertEquals("changed", store.preference.davPrefsHash)
        assertEquals("exams-hash", store.preference.davExamsHash)
    }

    @Test
    fun `清掉网盘配置时基线一起清`() {
        val store = Store(context)
        store.preference.davExamsHash = "e"
        store.preference.davPrefsHash = "p"
        store.preference.davTimetableHash = "t"
        store.preference.clearDav()

        assertEquals("换了账号后旧基线毫无意义，留着会误判成「云端没变」", "", store.preference.davExamsHash)
        assertEquals("", store.preference.davPrefsHash)
        assertEquals("", store.preference.davTimetableHash)
    }

    @Test
    fun `清掉网盘配置时已执行的覆盖指令一起清`() {
        val store = Store(context)
        store.preference.davExamsCoverDone = "cover-e"
        store.preference.davPrefsCoverDone = "cover-p"
        store.preference.davTimetableCoverDone = "cover-t"

        store.preference.clearDav()

        assertEquals(
            "换了账号后那些编号不再对应任何云端文件，留着会让新账号的指令被误判成执行过",
            "",
            store.preference.davExamsCoverDone,
        )
        assertEquals("", store.preference.davPrefsCoverDone)
        assertEquals("", store.preference.davTimetableCoverDone)
    }

    @Test
    fun `覆盖指令编号按通道分开记`() {
        val store = Store(context)
        store.preference.setDavCoverDone(SyncChannel.Exams.key, "exams-cover")

        assertEquals("exams-cover", store.preference.davCoverDone(SyncChannel.Exams.key))
        assertEquals("考试那一路的指令不该影响设置", "", store.preference.davCoverDone(SyncChannel.Prefs.key))
        assertEquals("", store.preference.davCoverDone("nope"))
    }

    @Test
    fun `密码落盘的是密文 且能解回原值`() {
        // Robolectric 的 AndroidKeyStore 没有真实的 KeyProvider，拿不到 AES 密钥。
        // 这里显式跳过，而不是让「加密不可用」伪装成「加密没做对」——真机上的加密
        // 由 `@RequiresApi` 之外的实际 Keystore 保证，Robolectric 本来就不模拟它。
        org.junit.Assume.assumeTrue("Robolectric 没有可用的 AndroidKeyStore", SyncSecret.available())
        val store = Store(context)
        store.preference.davPassword = "abcd-efgh-ijkl-mnop"

        val raw = prefs.all["davPassword"] as String
        assertNotEquals("偏好文件里不能是明文", "abcd-efgh-ijkl-mnop", raw)
        assertFalse(raw.contains("abcd"))
        assertEquals("abcd-efgh-ijkl-mnop", store.preference.davPassword)
        assertTrue(store.preference.davHasPassword)
    }

    @Test
    fun `空密码表示未配置`() {
        val store = Store(context)
        store.preference.davPassword = ""
        assertFalse(store.preference.davHasPassword)
        assertEquals("", store.preference.davPassword)
    }

    @Test
    fun `退出登录不清网盘配置`() {
        val store = Store(context)
        store.preference.davUser = "a@b.com"
        store.preference.davDirectory = "/mine"
        store.session.cookie = "JSESSIONID=JW"

        store.clearAll()

        val again = Store(context)
        assertEquals("网盘配置属于设备，不属于教务账号", "a@b.com", again.preference.davUser)
        assertEquals("/mine", again.preference.davDirectory)
        assertEquals("", again.session.cookie)
    }

    @Test
    fun `偏好导出与导入往返`() {
        val store = Store(context)
        store.preference.themeMode = "Dark"
        store.preference.dynamicColor = false
        store.preference.nameMode = "nick"
        store.preference.nickname = "小洛"
        store.preference.overviewOrder = "Semester,Timeline,Exams,Card,ThisWeek,Power"
        store.preference.overviewHidden = "Card"

        val exported = store.preference.exportPrefs()

        prefs.edit().clear().commit()
        Store(context).preference.importPrefs(exported)

        val restored = Store(context).preference.exportPrefs()
        with(restored) {
            assertEquals("Dark", themeMode)
            assertEquals("off", dynamicColor)
            assertEquals("nick", nameMode)
            assertEquals("小洛", nickname)
            assertEquals("Card", overviewHidden)
        }
    }

    @Test
    fun `导入时缺项不覆盖本机设置`() {
        val store = Store(context)
        store.preference.themeMode = "Light"
        store.preference.dynamicColor = true

        // 旧版客户端上传的包可能没有这些字段
        store.preference.importPrefs(SyncPrefs(themeMode = "", dynamicColor = "off"))

        val after = Store(context)
        assertEquals("空串表示这份包没带，不该把本机设置清空", "Light", after.preference.themeMode)
        assertTrue("带上来的字段照旧生效", !after.preference.dynamicColor)
    }

    @Test
    fun `偏好写入会推进 prefAt`() {
        val store = Store(context)
        val before = store.preference.prefAt
        Thread.sleep(5)
        store.preference.importPrefs(SyncPrefs(themeMode = "Dark"))
        assertTrue(store.preference.prefAt > before)
    }

    /**
     * 老版本的包里带一批后来删掉的偏好字段（字号、dock、触感、导航排布……）。
     *
     * 解码器配了 `ignoreUnknownKeys`，所以读到多余字段不会抛异常 ——
     * 这条测试守住「删字段不会让老包解析失败」，这是删它们而不留空壳字段的前提。
     */
    @Test
    fun `旧包里的已删偏好字段不会让解析失败`() {
        val legacy = """
            {"v":1,"prefs":{
              "themeMode":"Dark","fontScale":"Larger","dockStyle":"Capsule",
              "haptics":"off","amoled":"on","navOrder":"Week,Overview","navHidden":"Exam",
              "scheduleViewMode":"Grid","scheduleDays":"5","hideEmptyWeekend":"on"
            }}
        """.trimIndent()
        val bundle = SyncCodec.decodePrefs(legacy)
        assertTrue("跳过未知字段后应当解析成功", bundle != null)
        assertEquals("Dark", bundle!!.prefs.themeMode)
    }

    @Test
    fun `余额可导出但不能带出 cookie`() {
        val store = Store(context)
        store.session.cardCookie = "JSESSIONID=CARD"
        store.cardBalance = "10.62"
        store.cardName = "李小明"

        val card = store.exportCard()
        assertEquals("10.62", card.balance)
        assertFalse("SyncCard 里根本没有 cookie 字段", card.toString().contains("JSESSIONID"))

        // 导入余额不能把登录态一起带进来（另一台设备上这里本就没有 cookie）
        prefs.edit().clear().commit()
        Store(context).importCard(card)
        val after = Store(context)
        assertEquals("10.62", after.cardBalance)
        assertFalse(after.session.cardBound)
    }

    @Test
    fun `新增的外观提醒自动刷新与清空隐藏卡片都能完整往返`() {
        val store = Store(context)
        store.preference.glassEffect = false
        store.preference.scheduleViewMode = "day"
        store.preference.classReminderOn = true
        store.preference.powerLowAlertOn = true
        store.preference.checkinReminderOn = true
        store.preference.keepAliveOn = true
        store.preference.autoEduRefreshOn = true
        store.preference.autoEduRefreshMinutes = 120
        store.preference.autoCardRefreshOn = true
        store.preference.autoCardRefreshMinutes = 180
        store.preference.saveOverviewLayout(order = "Timeline,Card", hidden = "", at = 1_000L)
        store.preference.nickname = ""

        val exported = store.preference.exportPrefs()
        assertTrue("显式保存空隐藏列表要带标记位", exported.hasOverviewHidden)
        assertTrue("显式清空昵称要带标记位", exported.hasNickname)

        // 目标设备原本有隐藏卡片、昵称、液态玻璃开与周视图
        prefs.edit().clear().commit()
        val target = Store(context)
        target.preference.overviewHidden = "Card,Power"
        target.preference.nickname = "旧昵称"
        target.preference.glassEffect = true
        target.preference.scheduleViewMode = "week"

        target.preference.importPrefs(exported)

        val after = Store(context).preference
        assertFalse("液态玻璃关闭应同步过来", after.glassEffect)
        assertEquals("课表视图应同步为 day", "day", after.scheduleViewMode)
        assertTrue(after.classReminderOn)
        assertTrue(after.powerLowAlertOn)
        assertTrue(after.checkinReminderOn)
        assertTrue(after.keepAliveOn)
        assertTrue(after.autoEduRefreshOn)
        assertEquals(120, after.autoEduRefreshMinutes)
        assertTrue(after.autoCardRefreshOn)
        assertEquals(180, after.autoCardRefreshMinutes)
        assertEquals("全部显示的空串应覆盖掉本机旧隐藏列表", "", after.overviewHidden)
        assertEquals("清空后的昵称应覆盖掉本机旧昵称", "", after.nickname)
    }

    @Test
    fun `旧包里的 Grid 课表视图和缺失空串不会污染本机偏好`() {
        val store = Store(context)
        store.preference.scheduleViewMode = "day"
        store.preference.overviewHidden = "Power"
        store.preference.nickname = "小洛"

        store.preference.importPrefs(SyncPrefs(themeMode = "Dark", scheduleViewMode = "Grid"))

        val after = Store(context).preference
        assertEquals("Dark", after.themeMode)
        assertEquals("无效历史值 Grid 必须被忽略", "day", after.scheduleViewMode)
        assertEquals("旧包没带 hasOverviewHidden 不得清空本机隐藏列表", "Power", after.overviewHidden)
        assertEquals("旧包没带 hasNickname 不得清空本机昵称", "小洛", after.nickname)
    }

    @Test
    fun `电费澡堂查寝缓存可往返导入导出且绝不带出 cookie`() {
        val store = Store(context)
        store.session.zhydCookie = "JSESSIONID=ZHYD"
        store.session.xsfwCookie = "JSESSIONID=XSFW"
        store.powerBuilding = "开元 2 号楼"
        store.powerRoom = "2-305"
        store.powerKwh = "42.30"
        store.powerMoney = "22.40"
        store.powerSubsidy = "3.00"
        store.powerSubsidyMoney = "1.59"
        store.powerAt = 10_000L
        store.writePowerDaily(listOf(ZhydService.DailyUsage("2026-12-06", 2.8)), room = "2-305", at = 9_500L)
        store.recordPowerSample(ZhydService.PowerInfo(room = "2-305", kwh = "42.30", money = "22.40"), at = 10_000L)
        store.writePowerDevices(listOf(ZhydService.PowerDevice(roomId = "D1", buildName = "开元 2 号楼", room = "2-305")))
        store.bathDefaultCode = "B02"
        store.bathActiveCode = "123456"
        store.bathActiveRoom = "二食堂浴室"
        store.bathActiveDate = "2026-12-07"
        store.bathActiveOrderNo = "ORD-9"
        store.checkinLastDate = "2026-12-07"
        store.checkinLastStatus = "已签到"
        store.checkinLastAt = 12_000L

        val power = store.exportPower()!!
        val bath = store.exportBath()!!
        val checkin = store.exportCheckin()!!
        assertFalse(power.toString().contains("JSESSIONID"))
        assertFalse(bath.toString().contains("JSESSIONID"))
        assertFalse(checkin.toString().contains("JSESSIONID"))

        prefs.edit().clear().commit()
        Store(context).clearAll()

        val target = Store(context)
        target.importPower(power)
        target.importBath(bath)
        target.importCheckin(checkin)

        assertEquals("开元 2 号楼", target.powerBuilding)
        assertEquals("2-305", target.powerRoom)
        assertEquals("42.30", target.powerKwh)
        assertEquals(1, target.readPowerDaily().size)
        assertEquals(1, target.readPowerHistory().size)
        assertEquals(1, target.readPowerDevices().size)
        assertEquals("B02", target.bathDefaultCode)
        assertEquals("123456", target.bathActiveCode)
        assertEquals("已签到", target.checkinLastStatus)
        assertEquals("导入电费不能带入会话 cookie", "", target.session.zhydCookie)
        assertEquals("导入查寝不能带入会话 cookie", "", target.session.xsfwCookie)
    }
}
