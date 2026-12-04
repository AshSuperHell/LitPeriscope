package com.luolit.app.feature.settings

import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.AutoLoginUiState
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
        override fun bindCard() = Unit
        override fun openSsoCredentialEditor() = Unit
        override fun saveSsoCredentials(account: String, password: String) = Unit
        override fun setSsoAutoLogin(on: Boolean) = Unit
        override fun clearSsoCredentials() = Unit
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

    private fun List<SettingsSectionUi>.valuesOf(key: String): String? = when (val row = row(key)) {
        is SettingsRowUi.Info -> row.value
        // 「统一身份」那一行从纯展示改成了可点的绑定入口（它得能打开 CardLoginActivity），
        // 但「说的什么」这条契约没变，所以两种行都要能读。
        is SettingsRowUi.Action -> row.value
        else -> null
    }

    @Test
    fun `统一身份过期不能被教务的登录态盖住`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(eduLoggedIn = true, cardLoggedIn = false),
        )
        assertEquals("教务是活的", "已登录", rows.valuesOf("account-edu"))
        assertEquals("统一身份单独列，不能跟着说已登录", "未绑定", rows.valuesOf("account-card"))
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
    fun `没存统一身份凭证时开关不能拨`() {
        val rows = sections(account = SettingsUiState.AccountUi(cardLoggedIn = true))
        val toggle = rows.row("account-sso-auto") as SettingsRowUi.Toggle
        // 拨了也只会弹「请先保存凭证」。必然失败的位置不该放一个能点的开关。
        assertNull("没凭证时 onChange 必须为空", toggle.onChange)
        assertEquals("关着", false, toggle.checked)
        assertEquals("未保存", rows.valuesOf("account-sso-save"))
        assertNull("没存过就没有可清的", rows.row("account-sso-clear"))
    }

    @Test
    fun `存过凭证才能拨自动重登`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(
                cardLoggedIn = true,
                sso = AutoLoginUiState(enabled = true, autoLogin = true),
            ),
        )
        val toggle = rows.row("account-sso-auto") as SettingsRowUi.Toggle
        assertNotNull("有凭证时开关要能拨", toggle.onChange)
        assertTrue(toggle.checked)
        assertEquals("已保存", rows.valuesOf("account-sso-save"))
        assertNotNull("存过才给清除入口", rows.row("account-sso-clear"))
    }

    @Test
    fun `被动态码挡住时开关副标题说出原因`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(
                sso = AutoLoginUiState(
                    enabled = true,
                    autoLogin = true,
                    blockedReason = "统一身份触发企业微信动态验证码，请手动登录",
                ),
            ),
        )
        val toggle = rows.row("account-sso-auto") as SettingsRowUi.Toggle
        // 「开着但没在起作用」是最容易骗到人的状态，必须说出来
        assertTrue(
            "副标题要带上被挡原因，实际是 ${toggle.subtitle}",
            toggle.subtitle.orEmpty().contains("动态验证码"),
        )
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
    fun `没有消费方的偏好不能出现在设置页`() {
        // 字号 / 触感 / AMOLED / dock / 课表视图 / 课表天数 / 隐藏空周末都曾在偏好层有读写，
        // 但渲染层一次也没读过。2026-12-04 连底层偏好一起删了，这里留一条反悔守卫：
        // 谁把这些 key 加回设置页，必须先给出消费方。
        val allKeys = sections().flatMap { it.rows }.map { it.key }
        listOf(
            "appearance-font", "appearance-haptics", "appearance-amoled",
            "appearance-dock", "schedule-view", "schedule-days", "schedule-weekend",
        ).forEach { key ->
            assertFalse("$key 拨了不会生效，不该出现在设置页", allKeys.contains(key))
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

    /* ---------------- 二级菜单 ---------------- */

    private fun home(
        state: SettingsUiState = SettingsUiState(versionName = "1.1.1"),
    ) = SettingsMapper.homeSections(state, NOW, onOpenPage = {}).flatMap { it.rows }

    @Test
    fun `首页只列五个分组入口，退出不在其中`() {
        val keys = home().map { it.key }
        assertEquals(
            listOf("nav-account", "nav-appearance", "nav-notify", "nav-dav", "nav-about"),
            keys,
        )
        // 退出是破坏性操作，塞在首页入口列表里容易被误点；它在账户页最底下
        assertTrue("退出不该出现在设置首页", keys.none { it.contains("signout") })
    }

    @Test
    fun `账户页把退出接在账户后面`() {
        val keys = SettingsMapper.sectionsFor(
            page = SettingsPage.Account,
            state = SettingsUiState(account = SettingsUiState.AccountUi(eduLoggedIn = true)),
            nowMillis = NOW,
            actions = noop,
        ).map { it.key }
        assertEquals("账户页要有账户组和退出组", listOf("account", "signout"), keys)
    }

    @Test
    fun `每个分组页只出自己那一组`() {
        val state = SettingsUiState(versionName = "1.1.1")
        SettingsPage.entries.filter { it != SettingsPage.Account }.forEach { page ->
            val sections = SettingsMapper.sectionsFor(page, state, NOW, noop)
            assertEquals("${page.label} 页应当只有一组", 1, sections.size)
            assertEquals("${page.label} 页的组 key 不对", page.key, sections.first().key)
        }
    }

    @Test
    fun `首页账户入口摘要是教务状态而不是合成一句已登录`() {
        // 教务活着、统一身份死了：入口说「已登录」就会掩盖余额是旧的
        val rows = home(
            SettingsUiState(
                account = SettingsUiState.AccountUi(eduLoggedIn = true, cardLoggedIn = false),
                versionName = "1.1.1",
            ),
        )
        val account = rows.first { it.key == "nav-account" }
        assertEquals("已登录", (account as SettingsRowUi.Action).value)
        assertNotNull(
            "统一身份没登录时必须提醒，否则用户不知道余额是旧数据",
            account.subtitle,
        )
    }

    @Test
    fun `首页外观入口显示当前深浅模式`() {
        val rows = home(
            SettingsUiState(
                appearance = AppearanceUiState(themeMode = ThemeMode.Dark),
                versionName = "1.1.1",
            ),
        )
        assertEquals("深色", (rows.first { it.key == "nav-appearance" } as SettingsRowUi.Action).value)
    }

    @Test
    fun `首页提醒入口数出开了几项`() {
        val rows = home(
            SettingsUiState(
                notify = NotifyUiState(classReminderOn = true, powerLowAlertOn = true),
                versionName = "1.1.1",
            ),
        )
        assertEquals("开了 2 项", (rows.first { it.key == "nav-notify" } as SettingsRowUi.Action).value)
    }

    @Test
    fun `首页提醒入口在全都关着时说都关着`() {
        val rows = home(SettingsUiState(versionName = "1.1.1"))
        assertEquals("都关着", (rows.first { it.key == "nav-notify" } as SettingsRowUi.Action).value)
    }

    @Test
    fun `首页提醒入口把缺失的系统权限写在副标题`() {
        val rows = home(
            SettingsUiState(
                notify = NotifyUiState(classReminderOn = true, notificationsAllowed = false),
                versionName = "1.1.1",
            ),
        )
        val notify = rows.first { it.key == "nav-notify" } as SettingsRowUi.Action
        assertNotNull("开着提醒但没通知权限时，首页就该说出来", notify.subtitle)
        assertTrue("要说清缺的是通知权限", notify.subtitle!!.contains("通知权限"))
    }

    @Test
    fun `首页网盘入口未配置时说未配置`() {
        val rows = home(SettingsUiState(versionName = "1.1.1"))
        assertEquals("未配置", (rows.first { it.key == "nav-dav" } as SettingsRowUi.Action).value)
    }

    @Test
    fun `点首页入口会把对应分组带出来`() {
        var opened: SettingsPage? = null
        val rows = SettingsMapper.homeSections(
            SettingsUiState(versionName = "1.1.1"),
            NOW,
            onOpenPage = { opened = it },
        ).flatMap { it.rows }
        (rows.first { it.key == "nav-notify" } as SettingsRowUi.Action).onClick()
        assertEquals(SettingsPage.Notify, opened)
    }

    @Test
    fun `统一身份那一行必须点得动`() {
        // 这一行曾经是纯展示的 Info：界面说得清「未登录」，但没有任何入口能打开
        // `CardLoginActivity`，于是余额卡永远红着「登录已失效」而用户无处可点。
        // 只有 Action 才带 onClick —— 换回 Info 这条用例会编译不过。
        var bound = false
        val actions = object : SettingsActions by noop {
            override fun bindCard() {
                bound = true
            }
        }
        val rows = SettingsMapper.sectionsFor(
            SettingsPage.Account,
            SettingsUiState(account = SettingsUiState.AccountUi(eduLoggedIn = true)),
            NOW,
            actions,
        ).flatMap { it.rows }
        val row = rows.first { it.key == "account-card" } as SettingsRowUi.Action
        assertEquals("未绑定时说未绑定", "未绑定", row.value)
        row.onClick()
        assertTrue("点了要真的去绑卡，不能是空实现", bound)
    }

    @Test
    fun `统一身份失效与从没绑过说的不是同一句`() {
        // 「未绑定」会让人以为自己没操作过；「已失效」才说得清是对方踢的、
        // 且数字还在盘上。这两种情况的下一步也不同：一个是首次绑定，一个是重绑。
        val fresh = sections(account = SettingsUiState.AccountUi(cardLoggedIn = false))
        assertEquals("未绑定", fresh.valuesOf("account-card"))

        val expired = sections(
            account = SettingsUiState.AccountUi(
                cardLoggedIn = false,
                cardExpired = true,
                lastSyncAt = NOW - 3 * 60 * 60 * 1000L,
            ),
        )
        assertEquals("已失效", expired.valuesOf("account-card"))

        val ok = sections(account = SettingsUiState.AccountUi(cardLoggedIn = true))
        assertEquals("已绑定", ok.valuesOf("account-card"))
    }

    @Test
    fun `账户页和总览页说同一个教务状态`() {
        val account = SettingsUiState.AccountUi(eduLoggedIn = false, expired = true)
        val flat = sections(account = account).valuesOf("account-edu")
        val paged = SettingsMapper.sectionsFor(
            SettingsPage.Account,
            SettingsUiState(account = account),
            NOW,
            noop,
        ).flatMap { it.rows }.first { it.key == "account-edu" }
        assertEquals("同一个状态两处说法必须一致", flat, (paged as SettingsRowUi.Info).value)
    }

    private companion object {
        /** 固定时刻，避免用例随「今天」漂移。 */
        val NOW: Long = SettingsMapper.at(2026, 12, 4, 19, 0)
    }
}