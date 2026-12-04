package com.luolit.app.feature.settings

import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import com.luolit.app.model.NameMode
import com.luolit.app.model.NotifyUiState
import com.luolit.app.model.ThemeMode
import com.luolit.app.model.UpdateUiState
import com.luolit.app.core.data.support.UpdateInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设置页的分组逻辑。
 *
 * 重点不在「行画得对不对」，而在**说的对不对**：设置页最危险的错是文案掩盖事实
 * （统一身份过期了还写「已登录」、开关开着但系统不让发通知却不说）。这类判断
 * 全在 mapper 里，所以在这里测。
 */
class SettingsMapperTest {

    private val noop = object : SettingsActions {
        override fun setThemeMode(mode: ThemeMode) = Unit
        override fun setDynamicColor(on: Boolean) = Unit
        override fun setNameMode(mode: NameMode) = Unit
        override fun editNickname(current: String) = Unit
        override fun setNickname(value: String) = Unit
        override fun setClassReminder(on: Boolean) = Unit
        override fun setPowerLowAlert(on: Boolean) = Unit
        override fun setCheckinReminder(on: Boolean) = Unit
        override fun setKeepAlive(on: Boolean) = Unit
        override fun runProbeNow() = Unit
        override fun refreshNotifyHealth() = Unit
        override fun setDavPreset(preset: DavPreset) = Unit
        override fun openDavEditor() = Unit
        override fun setDavServer(value: String) = Unit
        override fun setDavDirectory(value: String) = Unit
        override fun setDavUser(value: String) = Unit
        override fun setDavPassword(value: String) = Unit
        override fun setDavFile(value: String) = Unit
        override fun setDavAutoUpload(on: Boolean) = Unit
        override fun setDavAutoDownload(on: Boolean) = Unit
        override fun davTest() = Unit
        override fun davUpload() = Unit
        override fun davDownload() = Unit
        override fun davConfirmImport() = Unit
        override fun davCancelImport() = Unit
        override fun davDismissMessage() = Unit
        override fun checkUpdate() = Unit
        override fun dismissUpdate() = Unit
        override fun requestLogin() = Unit
        override fun logout() = Unit
        override fun fullLogout() = Unit
    }

    private fun sections(
        account: SettingsUiState.AccountUi = SettingsUiState.AccountUi(),
        appearance: AppearanceUiState = AppearanceUiState(),
        notify: NotifyUiState = NotifyUiState(),
        dav: DavUiState = DavUiState(),
        update: UpdateUiState = UpdateUiState.Idle,
        versionName: String = "1.1.1",
        now: Long = NOW,
    ) = SettingsMapper.sections(
        account = account,
        appearance = appearance,
        notify = notify,
        dav = dav,
        update = update,
        versionName = versionName,
        nowMillis = now,
        actions = noop,
    )

    private fun List<SettingsSectionUi>.row(key: String): SettingsRowUi? =
        flatMap { it.rows }.firstOrNull { it.key == key }

    private fun List<SettingsSectionUi>.valuesOf(key: String): String? =
        (row(key) as? SettingsRowUi.Info)?.value

    @Test
    fun `统一身份过期不能被教务的登录态盖住`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(eduLoggedIn = true, cardLoggedIn = false),
        )
        assertEquals("教务是活的", "已登录", rows.valuesOf("account-edu"))
        assertEquals("统一身份单独列，不能跟着说已登录", "未登录", rows.valuesOf("account-card"))
    }

    @Test
    fun `教务失效时文案说的失效而不是未登录`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(eduLoggedIn = false, expired = true),
        )
        // 「未登录」会让人以为自己退出过；「失效」才说得清是对方踢的
        assertEquals("登录已失效", rows.valuesOf("account-edu"))
    }

    @Test
    fun `失效时登录行的副标题劝人重登`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(eduLoggedIn = false, expired = true),
        )
        val login = rows.row("account-login") as SettingsRowUi.Action
        assertEquals("标题不应再说「重新登录」——没登录着的时候「登录」才对", "登录", login.title)
        assertNotNull("失效状态下要有副标题解释后果", login.subtitle)
    }

    @Test
    fun `已登录时登录行叫重新登录`() {
        val rows = sections(account = SettingsUiState.AccountUi(eduLoggedIn = true))
        val login = rows.row("account-login") as SettingsRowUi.Action
        assertEquals("重新登录", login.title)
    }

    @Test
    fun `通知权限缺失时不给系统说好话`() {
        val rows = sections(
            notify = NotifyUiState(
                classReminderOn = true,
                notificationsAllowed = false,
                ignoringBatteryOptimizations = false,
                exactAlarmAllowed = false,
            ),
        )
        val footer = rows.first { it.key == "notify" }.footer
        assertNotNull("开关开着但系统不让发，必须说", footer)
        assertTrue("要说清缺哪几项", footer!!.contains("通知权限"))
        assertTrue(footer.contains("电池优化"))
        assertTrue(footer.contains("精确闹钟"))
        assertTrue("不能说「都能按时响」", !footer.contains("能按时响"))
    }

    @Test
    fun `权限齐全时明确说能响`() {
        val rows = sections(
            notify = NotifyUiState(
                classReminderOn = true,
                notificationsAllowed = true,
                ignoringBatteryOptimizations = true,
                exactAlarmAllowed = true,
            ),
        )
        assertTrue(rows.first { it.key == "notify" }.footer!!.contains("能按时响"))
    }

    @Test
    fun `一个提醒都没开时不啰嗦系统权限`() {
        val rows = sections(notify = NotifyUiState(notificationsAllowed = false))
        // 没开任何提醒时提「通知权限缺失」是噪音：用户根本没打算要提醒
        assertNull(rows.first { it.key == "notify" }.footer)
    }

    @Test
    fun `昵称只在用昵称时出现`() {
        val real = sections(appearance = AppearanceUiState(nameMode = NameMode.Real))
        assertNull("用真实姓名时不该出现昵称行", real.row("appearance-nickname"))

        val nick = sections(appearance = AppearanceUiState(nameMode = NameMode.Nick, nickname = "小洛"))
        assertEquals("小洛", (nick.row("appearance-nickname") as SettingsRowUi.Action).value)
    }

    @Test
    fun `昵称空着时也说未设置而不是空值`() {
        val rows = sections(appearance = AppearanceUiState(nameMode = NameMode.Nick, nickname = ""))
        assertEquals("未设置", (rows.row("appearance-nickname") as SettingsRowUi.Action).value)
    }

    @Test
    fun `深浅模式三项都在且只选中一项`() {
        val rows = sections(appearance = AppearanceUiState(themeMode = ThemeMode.System))
        val choice = rows.row("appearance-theme") as SettingsRowUi.Choice
        assertEquals("三档都要给", 3, choice.options.size)
        assertEquals("只该选中一项", 1, choice.options.count { it.selected })
        assertEquals("选中的是跟随系统", "跟随系统", choice.value)
    }

    @Test
    fun `没配网盘时第一条就写未配置`() {
        val rows = sections(dav = DavUiState(server = "", user = "", hasPassword = false))
        assertEquals("未配置", (rows.row("dav-config") as SettingsRowUi.Action).value)
        assertTrue(rows.first { it.key == "dav" }.footer!!.contains("填好后"))
    }

    @Test
    fun `配好网盘时显示账号`() {
        val rows = sections(dav = DavUiState(user = "me@example.com", hasPassword = true))
        assertEquals("me@example.com", (rows.row("dav-config") as SettingsRowUi.Action).value)
    }

    @Test
    fun `没有登录时不给退出入口`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(eduLoggedIn = false, cardLoggedIn = false, readOnly = false),
        )
        assertNull("什么都没登录，退出是空操作", rows.firstOrNull { it.key == "signout" })
    }

    @Test
    fun `只读浏览时仍给退出入口`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(eduLoggedIn = false, readOnly = true),
        )
        assertNotNull("只读说明原来登录过，得留个退出的口子", rows.firstOrNull { it.key == "signout" })
    }

    @Test
    fun `关于组带上版本号`() {
        val rows = sections(versionName = "2.0.0")
        assertEquals("2.0.0", (rows.row("about-update") as SettingsRowUi.Action).value)
    }

    @Test
    fun `有新版本时标题写版本号`() {
        val info = UpdateInfo(
            version = "1.2.0",
            name = "1.2.0",
            notes = "修了几个问题",
            apkUrl = null,
            pageUrl = "",
            publishedAt = "",
        )
        val rows = sections(update = UpdateUiState.Available(info))
        assertEquals("有新版本 1.2.0", (rows.row("about-update") as SettingsRowUi.Action).title)
    }

    @Test
    fun `检查失败时把原因写在副标题`() {
        val rows = sections(update = UpdateUiState.Failed("网络不通"))
        val row = rows.row("about-update") as SettingsRowUi.Action
        assertEquals("检查更新", row.title)
        assertEquals("网络不通", row.subtitle)
    }

    @Test
    fun `还没有消费方的七项不能出现在设置页`() {
        // 字号 / 触感 / AMOLED / dock / 课表视图 / 课表天数 / 隐藏空周末
        // 在新界面都没有消费点，放上去就是假开关（见 ROADMAP 的 M6 备注）
        val allKeys = sections().flatMap { it.rows }.map { it.key }
        listOf(
            "appearance-font", "appearance-haptics", "appearance-amoled",
            "appearance-dock", "schedule-view", "schedule-days", "schedule-weekend",
        ).forEach { key ->
            assertFalse("$key 现在拨了不会生效，不该出现在设置页", allKeys.contains(key))
        }
    }

    @Test
    fun `同步时间十分钟内说刚刚`() {
        assertEquals("刚刚", SettingsMapper.syncTimeLabel(NOW - 60_000L, NOW))
        assertEquals("刚刚", SettingsMapper.syncTimeLabel(NOW - 9 * 60_000L, NOW))
    }

    @Test
    fun `同步时间跨天带日期`() {
        // 凌晨看到「3:15」不知道是哪天，是这个项目修过一次的旧问题
        val at = SettingsMapper.at(2026, 12, 1, 3, 15)
        val now = SettingsMapper.at(2026, 12, 4, 10, 0)
        val label = SettingsMapper.syncTimeLabel(at, now)
        assertTrue("要带日期，实际是 $label", label.contains("12月1日"))
    }

    @Test
    fun `同步时间当天只写时刻`() {
        val at = SettingsMapper.at(2026, 12, 4, 15, 30)
        val now = SettingsMapper.at(2026, 12, 4, 19, 0)
        val label = SettingsMapper.syncTimeLabel(at, now)
        assertTrue("当天要写今天 + 时刻，实际是 $label", label.startsWith("今天") && label.contains("15:30"))
    }

    @Test
    fun `从未同步说从未`() {
        assertEquals("从未", SettingsMapper.syncTimeLabel(0L, NOW))
    }

    @Test
    fun `分组顺序是账户外观提醒网盘关于退出`() {
        val keys = sections(
            account = SettingsUiState.AccountUi(eduLoggedIn = true),
        ).map { it.key }
        assertEquals(listOf("account", "appearance", "notify", "dav", "about", "signout"), keys)
    }

    private companion object {
        /** 固定时刻，避免用例随「今天」漂移。 */
        val NOW: Long = SettingsMapper.at(2026, 12, 4, 19, 0)
    }
}