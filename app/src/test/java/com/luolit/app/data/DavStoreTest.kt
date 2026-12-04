package com.luolit.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.data.security.SyncSecret
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.SyncCard
import com.luolit.app.core.data.sync.SyncPrefs
import com.luolit.app.core.data.sync.WebDav
import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Grades
import com.luolit.app.core.model.Week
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
    fun `默认指向坚果云`() {
        val store = Store(context)
        assertEquals(WebDav.JIANGUOYUN_URL, store.preference.davServer)
        assertEquals("/luolit", store.preference.davDirectory)
        assertEquals(WebDav.DEFAULT_REMOTE_FILE, store.preference.davFile)
        assertFalse("默认没有密码", store.preference.davHasPassword)
        assertTrue("自动上传默认开：开关接线前就是每次刷新都传，升级不该让老用户的云端存档静默停掉", store.preference.davAutoUpload)
        assertTrue("自动下载默认开：新装机器第一次打开就该有数据", store.preference.davAutoDownload)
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
        store.preference.themeLight = "Everforest"
        store.preference.themeDark = "Dracula"
        store.preference.dynamicColor = false
        store.preference.nameMode = "nick"
        store.preference.nickname = "小洛"
        store.preference.overviewOrder = "Semester,Timeline,Exams,Card,ThisWeek,Grades"
        store.preference.overviewHidden = "Card"

        val exported = store.preference.exportPrefs()

        prefs.edit().clear().commit()
        Store(context).preference.importPrefs(exported)

        val restored = Store(context).preference.exportPrefs()
        with(restored) {
            assertEquals("Dark", themeMode)
            assertEquals("Everforest", themeLight)
            assertEquals("Dracula", themeDark)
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
     * `SyncBundle` 的 Json 配了 `ignoreUnknownKeys`，所以读到多余字段不会抛异常 ——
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
        val bundle = SyncBundle.decode(legacy)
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
}
