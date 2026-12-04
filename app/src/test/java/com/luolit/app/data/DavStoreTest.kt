package com.luolit.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
import com.luolit.app.core.data.sync.WebDav
import com.luolit.app.core.data.sync.SyncCard
import com.luolit.app.core.data.sync.SyncPrefs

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
        assertEquals(WebDav.JIANGUOYUN_URL, store.davServer)
        assertEquals("/luolit", store.davDirectory)
        assertEquals(WebDav.DEFAULT_REMOTE_FILE, store.davFile)
        assertFalse("默认没有密码", store.davHasPassword)
        assertTrue("自动上传默认开：开关接线前就是每次刷新都传，升级不该让老用户的云端存档静默停掉", store.davAutoUpload)
        assertTrue("自动下载默认开：新装机器第一次打开就该有数据", store.davAutoDownload)
    }

    @Test
    fun `密码落盘的是密文 且能解回原值`() {
        // Robolectric 的 AndroidKeyStore 没有真实的 KeyProvider，拿不到 AES 密钥。
        // 这里显式跳过，而不是让「加密不可用」伪装成「加密没做对」——真机上的加密
        // 由 `@RequiresApi` 之外的实际 Keystore 保证，Robolectric 本来就不模拟它。
        org.junit.Assume.assumeTrue("Robolectric 没有可用的 AndroidKeyStore", SyncSecret.available())
        val store = Store(context)
        store.davPassword = "abcd-efgh-ijkl-mnop"

        val raw = prefs.all["davPassword"] as String
        assertNotEquals("偏好文件里不能是明文", "abcd-efgh-ijkl-mnop", raw)
        assertFalse(raw.contains("abcd"))
        assertEquals("abcd-efgh-ijkl-mnop", store.davPassword)
        assertTrue(store.davHasPassword)
    }

    @Test
    fun `空密码表示未配置`() {
        val store = Store(context)
        store.davPassword = ""
        assertFalse(store.davHasPassword)
        assertEquals("", store.davPassword)
    }

    @Test
    fun `退出登录不清网盘配置`() {
        val store = Store(context)
        store.davUser = "a@b.com"
        store.davDirectory = "/mine"
        store.cookie = "JSESSIONID=JW"

        store.clearAll()

        val again = Store(context)
        assertEquals("网盘配置属于设备，不属于教务账号", "a@b.com", again.davUser)
        assertEquals("/mine", again.davDirectory)
        assertEquals("", again.cookie)
    }

    @Test
    fun `偏好导出与导入往返`() {
        val store = Store(context)
        store.themeMode = "Dark"
        store.themeLight = "Everforest"
        store.themeDark = "Dracula"
        store.fontScale = "Larger"
        store.dockStyle = "Capsule"
        store.haptics = false
        store.navOrder = "Week,Overview,Exam,Grades,Settings"
        store.navHidden = "Exam"
        store.overviewOrder = "Semester,Timeline,Exams,Card,ThisWeek,Grades"
        store.overviewHidden = "Card"

        val exported = store.exportPrefs()

        prefs.edit().clear().commit()
        Store(context).importPrefs(exported)

        val restored = Store(context).exportPrefs()
        with(restored) {
            assertEquals("Dark", themeMode)
            assertEquals("Everforest", themeLight)
            assertEquals("Dracula", themeDark)
            assertEquals("Larger", fontScale)
            assertEquals("Capsule", dockStyle)
            assertEquals("off", haptics)
            assertEquals("Exam", navHidden)
            assertEquals("Card", overviewHidden)
        }
    }

    @Test
    fun `导入时缺项不覆盖本机设置`() {
        val store = Store(context)
        store.themeMode = "Light"
        store.fontScale = "Normal"

        // 旧版客户端上传的包可能没有这些字段
        store.importPrefs(SyncPrefs(themeMode = "", fontScale = "", dockStyle = "Capsule"))

        val after = Store(context)
        assertEquals("空串表示这份包没带，不该把本机设置清空", "Light", after.themeMode)
        assertEquals("Normal", after.fontScale)
        assertEquals("Capsule", after.dockStyle)
    }

    @Test
    fun `偏好写入会推进 prefAt`() {
        val store = Store(context)
        val before = store.prefAt
        Thread.sleep(5)
        store.importPrefs(SyncPrefs(themeMode = "Dark"))
        assertTrue(store.prefAt > before)
    }

    @Test
    fun `余额可导出但不能带出 cookie`() {
        val store = Store(context)
        store.cardCookie = "JSESSIONID=CARD"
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
        assertFalse(after.cardBound)
    }
}
