package com.luolit.app.feature.settings

import com.luolit.app.feature.overview.OverviewLayout
import com.luolit.app.feature.overview.OverviewSection
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.AutoLoginUiState
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import com.luolit.app.model.DiagnosticUiState
import com.luolit.app.model.NameMode
import com.luolit.app.model.NotifyUiState
import com.luolit.app.model.RefreshUiState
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

    private val noop: SettingsActions = object : SettingsActions {
        override fun setThemeMode(mode: ThemeMode) = Unit
        override fun setDynamicColor(on: Boolean) = Unit
        override fun setThemeSeed(argb: Long) = Unit
        override fun setGlass(on: Boolean) = Unit
        override fun setNameMode(mode: NameMode) = Unit
        override fun editNickname(current: String) = Unit
        override fun setNickname(value: String) = Unit
        override fun setClassReminder(on: Boolean) = Unit
        override fun setPowerLowAlert(on: Boolean) = Unit
        override fun setCheckinReminder(on: Boolean) = Unit
        override fun setKeepAlive(on: Boolean) = Unit
        override fun runProbeNow() = Unit
        override fun refreshNotifyHealth() = Unit
        override fun openNotificationSettings() = Unit
        override fun openBatterySettings() = Unit
        override fun openExactAlarmSettings() = Unit
        override fun setEduRefreshOn(on: Boolean) = Unit
        override fun setEduRefreshMinutes(minutes: Int) = Unit
        override fun setCardRefreshOn(on: Boolean) = Unit
        override fun setCardRefreshMinutes(minutes: Int) = Unit
        override fun moveOverviewSection(section: OverviewSection, up: Boolean) = Unit
        override fun setOverviewSectionVisible(section: OverviewSection, visible: Boolean) = Unit
        override fun resetOverview() = Unit
        override fun openDiagnosticLog() = Unit
        override fun copyDiagnosticLog() = Unit
        override fun clearDiagnosticLog() = Unit
        override fun refreshDiagnostics() = Unit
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
        override fun checkUpdate() = Unit
        override fun downloadUpdate() = Unit
        override fun dismissUpdate() = Unit
        override fun requestLogin() = Unit
        override fun bindCard() = Unit
        override fun openSsoCredentialEditor() = Unit
        override fun saveSsoCredentials(account: String, password: String) = Unit
        override fun setSsoAutoLogin(on: Boolean) = Unit
        override fun openEduCredentialEditor() = Unit
        override fun saveEduCredentials(account: String, password: String) = Unit
        override fun setEduAutoLogin(on: Boolean) = Unit
        override fun retrySsoAutoLogin() = Unit
        override fun logoutEdu() = Unit
        override fun logoutSso() = Unit
        override fun fullLogout() = Unit
    }

    private fun sections(
        account: SettingsUiState.AccountUi = SettingsUiState.AccountUi(),
        appearance: AppearanceUiState = AppearanceUiState(),
        overview: OverviewLayout = OverviewLayout.Default,
        notify: NotifyUiState = NotifyUiState(),
        refresh: RefreshUiState = RefreshUiState(),
        dav: DavUiState = DavUiState(),
        update: UpdateUiState = UpdateUiState.Idle,
        diagnostic: DiagnosticUiState = DiagnosticUiState(),
        versionName: String = "1.1.1",
        now: Long = NOW,
        actions: SettingsActions = noop,
    ) = SettingsMapper.sections(
        account = account,
        appearance = appearance,
        overview = overview,
        notify = notify,
        refresh = refresh,
        dav = dav,
        update = update,
        diagnostic = diagnostic,
        versionName = versionName,
        nowMillis = now,
        actions = actions,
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
    fun `教务账户行自己就是登录入口`() {
        // 不再单列一行「登录」：账户行可点，点它就去登录页。
        // 只展示不能点的那一版，用户知道「失效了」却没有任何入口能修好。
        var loginRequested = false
        var cardRequested = false
        val actions = object : SettingsActions by noop {
            override fun requestLogin() {
                loginRequested = true
            }

            override fun bindCard() {
                cardRequested = true
            }
        }
        val rows = sections(
            account = SettingsUiState.AccountUi(eduLoggedIn = false, expired = true),
            actions = actions,
        )
        assertNull("不该再有单独的登录行", rows.row("account-login"))
        val edu = rows.row("account-edu") as SettingsRowUi.Action
        assertEquals("失效的事实由账户行自己说", "登录已失效", edu.value)
        edu.onClick()
        assertTrue("点教务账户去登录页", loginRequested)
        (rows.row("account-card") as SettingsRowUi.Action).onClick()
        assertTrue("点统一身份认证去绑卡页", cardRequested)
    }

    /* ---------------- 自动登录 ---------------- */

    @Test
    fun `自动登录只有两个开关`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(
                edu = AutoLoginUiState(enabled = true, autoLogin = true),
                sso = AutoLoginUiState(enabled = true, autoLogin = true),
            ),
        ).first { it.key == "auto-login" }.rows
        // 用户说的是「搞成两个开关」，不是「开关 + 存凭证 + 清凭证」六行
        assertEquals("只该有两个开关：${rows.map { it.key }}", 2, rows.size)
        assertTrue("两行都得是开关：${rows.map { it.key }}", rows.all { it is SettingsRowUi.Toggle })
    }

    @Test
    fun `被动态码挡住时要说清它现在不会自己恢复`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(
                sso = AutoLoginUiState(
                    enabled = true,
                    autoLogin = true,
                    blockedReason = "统一身份触发企业微信动态验证码，请手动登录",
                ),
            ),
        )
        // 开关开着但实际在熔断，这件事只能由副标题说，否则「开着」会被读成一切正常
        val auto = rows.row("account-sso-auto") as SettingsRowUi.Toggle
        assertTrue(
            "副标题要说明被挡住了、需要手动登，实际是 ${auto.subtitle}",
            auto.subtitle.orEmpty().contains("动态码"),
        )
        // 「怎么办」由重试入口承载，不再写一段 footer
        assertNotNull("要能立刻重试", rows.row("account-sso-retry"))
    }

    @Test
    fun `两个开关各管一边，开着却没凭据要说明`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(
                edu = AutoLoginUiState(enabled = false, autoLogin = true),
                sso = AutoLoginUiState(enabled = true, autoLogin = false),
            ),
        )
        val edu = rows.row("account-edu-auto") as SettingsRowUi.Toggle
        val sso = rows.row("account-sso-auto") as SettingsRowUi.Toggle
        assertTrue("教务开关读 edu.autoLogin", edu.checked)
        assertFalse("统一身份开关读 sso.autoLogin", sso.checked)
        // 开着却没凭证只是空转：用户会以为会自己重登，其实什么都不会发生
        assertEquals("未保存凭证", edu.subtitle)
        assertNull("有凭据时不用唠叨", sso.subtitle)
    }

    @Test
    fun `没有凭据时拨开开关会打开凭证编辑`() {
        var openedEdu = false
        var openedSso = false
        val actions = object : SettingsActions by noop {
            override fun openEduCredentialEditor() {
                openedEdu = true
            }
            override fun openSsoCredentialEditor() {
                openedSso = true
            }
        }
        val rows = sections(account = SettingsUiState.AccountUi(), actions = actions)
        (rows.row("account-edu-auto") as SettingsRowUi.Toggle).onChange!!(true)
        (rows.row("account-sso-auto") as SettingsRowUi.Toggle).onChange!!(true)
        assertTrue("教务没存凭据，拨开就得让别人当场填", openedEdu)
        assertTrue("统一身份同理", openedSso)
    }

    @Test
    fun `已有凭据时拨开关不再弹编辑`() {
        var opened = false
        val actions = object : SettingsActions by noop {
            override fun openEduCredentialEditor() {
                opened = true
            }
        }
        val rows = sections(
            account = SettingsUiState.AccountUi(
                edu = AutoLoginUiState(enabled = true, autoLogin = false),
            ),
            actions = actions,
        )
        (rows.row("account-edu-auto") as SettingsRowUi.Toggle).onChange!!(true)
        assertFalse("已经存过凭据，拨开直接生效", opened)
    }

    @Test
    fun `拨关开关只停自动登录，不删已存密码`() {
        var toggled: Boolean? = null
        var openedEditor = false
        val actions = object : SettingsActions by noop {
            override fun setEduAutoLogin(on: Boolean) {
                toggled = on
            }

            override fun openEduCredentialEditor() {
                openedEditor = true
            }
        }
        val rows = sections(
            account = SettingsUiState.AccountUi(
                edu = AutoLoginUiState(enabled = true, autoLogin = true),
            ),
            actions = actions,
        )
        (rows.row("account-edu-auto") as SettingsRowUi.Toggle).onChange!!(false)
        assertEquals("只是把开关拨到关", false, toggled)
        assertFalse("关自动登录不等于忘记密码，密码还在就不用重填", openedEditor)
    }

    @Test
    fun `教务保存失败的原因挂在开关上`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(
                edu = AutoLoginUiState(enabled = false, error = "学号或密码不正确"),
            ),
        )
        val auto = rows.row("account-edu-auto") as SettingsRowUi.Toggle
        assertEquals("保存失败（密码错、验证码没过）必须说出来", "学号或密码不正确", auto.subtitle)
    }

    @Test
    fun `副标题不超过一行能放下的长度`() {
        // 真机实测（1440px / 411dp 宽）：副标题大约 13 个汉字就折行，而
        // `MochiListRow` 折行后会把这一行撑高，同组的行高就参差不齐 ——
        // 「只在会话失效时重登，平时不动」被切成「…平时不」+「动」，
        // 最后那个「动」字单独占一行，看起来像渲染坏了。
        //
        // 这里拿「所有账户状态都最啰嗦的那一档」跑一遍，任何一条超长都算红。
        val rows = sections(
            account = SettingsUiState.AccountUi(
                name = "张万昌",
                id = "B24041620",
                eduLoggedIn = true,
                cardLoggedIn = true,
                lastSyncAt = NOW - 60_000L,
                edu = AutoLoginUiState(enabled = true, autoLogin = true),
                sso = AutoLoginUiState(enabled = true, autoLogin = true),
            ),
        )
        // 只查「账户」与「自动登录」两组：这两组的行高必须整齐（是同一类状态行），
// 而提醒 / 退出那几组的副标题是**说明性长句**，折行是有意的，不在此列。
        val tooLong = rows.filter { it.key == "account" || it.key == "auto-login" }
            .flatMap { it.rows }
            .mapNotNull { row -> row.subtitle?.takeIf { it.length > 14 }?.let { "${row.key}: $it" } }
        assertTrue("这些副标题会折行：$tooLong", tooLong.isEmpty())
    }

    @Test
    fun `通知权限缺失时给出对应入口而不是一段说明`() {
        val rows = sections(
            notify = NotifyUiState(
                classReminderOn = true,
                notificationsAllowed = false,
                ignoringBatteryOptimizations = false,
                exactAlarmAllowed = false,
            ),
        )
        // 不再用 footer 写长句：缺哪项就给哪一行入口，标题本身就是结论
        assertNull(rows.first { it.key == "notify" }.footer)
        val keys = rows.first { it.key == "notify" }.rows.map { it.key }
        assertTrue(keys.contains("notify-perm-notification"))
        assertTrue(keys.contains("notify-perm-battery"))
        assertTrue(keys.contains("notify-perm-alarm"))
    }

    @Test
    fun `权限齐全时不摆多余入口`() {
        val rows = sections(
            notify = NotifyUiState(
                classReminderOn = true,
                notificationsAllowed = true,
                ignoringBatteryOptimizations = true,
                exactAlarmAllowed = true,
            ),
        )
        assertNull(rows.first { it.key == "notify" }.footer)
        val keys = rows.first { it.key == "notify" }.rows.map { it.key }
        assertTrue("什么都放开了就别再摆入口：$keys", keys.none { it.startsWith("notify-perm-") })
    }

    @Test
    fun `一个提醒都没开时不啰嗦系统权限`() {
        val rows = sections(notify = NotifyUiState(notificationsAllowed = false))
        // 没开任何提醒时提「通知权限缺失」是噪音：用户根本没打算要提醒
        assertNull(rows.first { it.key == "notify" }.footer)
        val keys = rows.first { it.key == "notify" }.rows.map { it.key }
        assertTrue("同理也不该给「去开权限」的入口：$keys", keys.none { it.startsWith("notify-perm-") })
    }

    @Test
    fun `只开保活时不去要通知和精确闹钟`() {
        val rows = sections(
            notify = NotifyUiState(
                keepAliveOn = true,
                notificationsAllowed = false,
                ignoringBatteryOptimizations = false,
                exactAlarmAllowed = false,
            ),
        )
        val keys = rows.first { it.key == "notify" }.rows.map { it.key }
        assertFalse("保活不发通知：$keys", keys.contains("notify-perm-notification"))
        assertFalse("保活不依赖精确闹钟：$keys", keys.contains("notify-perm-alarm"))
        assertTrue("保活仍需要后台白名单：$keys", keys.contains("notify-perm-battery"))
        val footer = rows.first { it.key == "notify" }.footer.orEmpty()
        assertFalse("不该说缺通知权限：$footer", footer.contains("通知权限"))
        assertFalse("不该说提醒可能不响：$footer", footer.contains("提醒可能不响"))
    }

    @Test
    fun `缺哪项权限就给哪一行的出口`() {
        val rows = sections(
            notify = NotifyUiState(
                classReminderOn = true,
                notificationsAllowed = false,
                ignoringBatteryOptimizations = true,
                exactAlarmAllowed = false,
            ),
        )
        val notify = rows.first { it.key == "notify" }.rows
        val keys = notify.map { it.key }
        // 精确闹钟是允许的，就不该出现「允许精确闹钟」这一行
        assertTrue("缺通知权限要有出口：$keys", keys.contains("notify-perm-notification"))
        assertTrue("缺精确闹钟要有出口：$keys", keys.contains("notify-perm-alarm"))
        assertFalse("电池优化已经放开了：$keys", keys.contains("notify-perm-battery"))
    }

    @Test
    fun `权限齐全时不给多余的出口`() {
        val rows = sections(
            notify = NotifyUiState(
                classReminderOn = true,
                notificationsAllowed = true,
                ignoringBatteryOptimizations = true,
                exactAlarmAllowed = true,
            ),
        )
        val keys = rows.first { it.key == "notify" }.rows.map { it.key }
        assertTrue("什么都放开了就别再摆入口：$keys", keys.none { it.startsWith("notify-perm-") })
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
    fun `网盘配置行只给入口，不在行尾塞账号`() {
        // 账号邮箱塞在行尾会被截成「a21472481@163.…」，还不如只留大字标题
        val rows = sections(dav = DavUiState(server = "", user = "me@example.com", hasPassword = true))
        val row = rows.row("dav-config") as SettingsRowUi.Action
        assertEquals("服务器与账号", row.title)
        assertNull(row.value)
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
    fun `退出区一个账号一行，最后是完全退出`() {
        var loggedOutEdu = false
        var loggedOutSso = false
        val actions = object : SettingsActions by noop {
            override fun logoutEdu() {
                loggedOutEdu = true
            }
            override fun logoutSso() {
                loggedOutSso = true
            }
        }
        val rows = sections(
            account = SettingsUiState.AccountUi(eduLoggedIn = true, cardLoggedIn = true),
            actions = actions,
        )
        val signOut = rows.first { it.key == "signout" }.rows
        assertEquals(
            "两个账号各一行，最后才是完全退出",
            listOf("signout-edu", "signout-sso", "signout-all"),
            signOut.map { it.key },
        )
        (signOut.first { it.key == "signout-edu" } as SettingsRowUi.Action).onClick()
        assertTrue("点教务那行只退教务", loggedOutEdu)
        assertFalse("不能顺手把统一身份也退了", loggedOutSso)
        assertTrue("完全退出是破坏性操作", (signOut.last() as SettingsRowUi.Action).destructive)
    }

    @Test
    fun `关于组带上版本号`() {
        val rows = sections(versionName = "2.0.0")
        assertEquals("2.0.0", (rows.row("about-update") as SettingsRowUi.Action).value)
    }

    @Test
    fun `有新版本时标题写版本号且点击跳转下载`() {
        val info = UpdateInfo(
            version = "1.2.0",
            name = "1.2.0",
            notes = "修了几个问题",
            apkUrl = "https://gitee.com/x.apk",
            pageUrl = "https://gitee.com/releases",
            publishedAt = "",
        )
        var downloaded = false
        var dismissed = false
        val actions = object : SettingsActions by noop {
            override fun downloadUpdate() {
                downloaded = true
            }

            override fun dismissUpdate() {
                dismissed = true
            }
        }
        val rows = sections(update = UpdateUiState.Available(info), actions = actions)
        val row = rows.row("about-update") as SettingsRowUi.Action
        assertEquals("有新版本 1.2.0", row.title)
        row.onClick()
        assertTrue("发现新版本时点这一行应跳转下载", downloaded)
        assertFalse("不能把新版本提示直接收起", dismissed)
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
    fun `分组顺序是账户自动登录外观概览卡片自动刷新提醒网盘关于诊断退出`() {
        val keys = sections(
            account = SettingsUiState.AccountUi(eduLoggedIn = true),
        ).map { it.key }
        // 自动登录单独一组、紧跟账户：混在账户组里时，两套账号的登录状态会被
        // 六行凭证配置隔开，「余额是旧的」这件事扫一眼看不出来（真机实测）
        //
        // 「自动刷新」单独一组、紧跟在提醒旁边，但**不能并进提醒**：
        // 那一组的 footer 讲「还差通知权限」，而定时刷新不要任何权限。
        //
        // 「概览卡片」紧跟外观（都是「首页长什么样」），「诊断」垫底（日常用不到）。
        assertEquals(
            listOf(
                "account", "auto-login", "appearance", "overview",
                "refresh", "notify", "dav", "about", "diagnostic", "signout",
            ),
            keys,
        )
    }

    /* ---------------- 自动刷新 ---------------- */

    @Test
    fun `自动刷新默认两个都关`() {
        // 这是「有没有消费方」那条判据的反面：定时刷新有真实代价（后台请求、
        // 耗电、可能撞教务风控），代价必须由用户知情地选择，所以默认关、
        // 且必须有一个可见的开关 —— 不能像自动重登那样只看「有没有凭证」。
        val state = RefreshUiState()
        assertFalse(state.eduOn)
        assertFalse(state.cardOn)
        val keys = sections().flatMap { it.rows }.map { it.key }
        assertTrue("关闭状态下也要能看到开关", keys.contains("refresh-edu"))
        assertTrue("关闭状态下也要能看到开关", keys.contains("refresh-card"))
    }

    @Test
    fun `没打开的科目不显示间隔选项`() {
        // 关着却给一个能改的间隔，会让人以为改完就生效了
        val off = sections().flatMap { it.rows }.map { it.key }
        assertFalse(off.contains("refresh-edu-interval"))
        assertFalse(off.contains("refresh-card-interval"))

        val on = sections(refresh = RefreshUiState(eduOn = true, cardOn = true))
            .flatMap { it.rows }
            .map { it.key }
        assertTrue(on.contains("refresh-edu-interval"))
        assertTrue(on.contains("refresh-card-interval"))
    }

    @Test
    fun `自动刷新的 footer 要说清它只在应用运行时生效`() {
        // 最容易误解的一条：用户会拿它当「后台保活」，以为关屏也一直刷。
        // 打开之后必须显式说清差别，而不是等用户发现数字没变。
        val on = sections(refresh = RefreshUiState(eduOn = true))
        val footer = on.first { it.key == "refresh" }.footer
        assertNotNull(footer)
        assertTrue("要说清只在应用运行时生效，实际是 $footer", footer!!.contains("应用运行时"))
    }

    @Test
    fun `自动刷新的间隔都是可读的中文`() {
        // 60 分钟写成「60 分钟」也能懂，但列表里一堆分钟数不如「1 小时」
        assertEquals("30 分钟", RefreshUiState.label(30))
        assertEquals("1 小时", RefreshUiState.label(60))
        assertEquals("6 小时", RefreshUiState.label(360))
    }

    @Test
    fun `首页自动刷新入口不再写右侧小字`() {
        val state = SettingsUiState(
            refresh = RefreshUiState(eduOn = true, cardOn = true),
            versionName = "1.1.1",
        )
        val row = home(state).first { it.key == "nav-refresh" } as SettingsRowUi.Action
        assertNull(row.value)
        assertNull(row.subtitle)
    }

    /* ---------------- 概览卡片编排 ---------------- */

    private fun List<SettingsRowUi>.sortable(key: String) = first { it.key == key } as SettingsRowUi.Sortable

    @Test
    fun `概览编排按默认顺序列出全部卡片`() {
        // 模型、持久化、概览页渲染全都在，缺的一直是写入口 —— 这一页就是它
        val rows = sections().first { it.key == "overview" }.rows
        val order = rows.filterIsInstance<SettingsRowUi.Sortable>().map { it.title }
        assertEquals(OverviewSection.entries.map { it.label }, order)
        // 全部可见时，「至少留一张」那条规则还没生效，八张都关得掉
        assertTrue(rows.filterIsInstance<SettingsRowUi.Sortable>().all { it.canHide })
    }

    @Test
    fun `只剩一张可见时它关不掉，并且要说清为什么`() {
        // 整页空白会被当成加载失败，而不是「我自己全关了」。所以最后一张要置灰，
        // 但只置灰不解释会被读成 bug —— 副标题必须写出来。
        val layout = OverviewLayout.Default.copy(
            hidden = OverviewSection.entries.drop(1).toSet(),
        )
        val row = sections(overview = layout).first { it.key == "overview" }.rows
            .sortable("overview-timeline")
        assertTrue("唯一可见的那张还看得见", row.visible)
        assertFalse("最后一张不能关", row.canHide)
        assertEquals("最后一张，不能隐藏", row.subtitle)
    }

    @Test
    fun `隐藏的卡片仍留在列表里且保留原位置`() {
        // 关掉之后从列表里消失的话，用户想再打开就得翻遍整页找它
        val layout = OverviewLayout.Default.withVisible(OverviewSection.Power, false)
        val rows = sections(overview = layout).first { it.key == "overview" }.rows
        val keys = rows.filterIsInstance<SettingsRowUi.Sortable>().map { it.key }
        assertEquals(
            "顺序不变、只是开关关着",
            OverviewSection.entries.map { "overview-${it.name.lowercase()}" },
            keys,
        )
        assertFalse(rows.sortable("overview-power").visible)
        assertTrue("藏起来的卡可以再打开", rows.sortable("overview-power").canHide)
    }

    @Test
    fun `上下移点的是对应那张卡和方向`() {
        // 三个写方法曾经零调用（`moveOverviewSection` / `setOverviewSectionVisible` /
        // `resetOverview`），接错方向是这一页最容易犯的错：上移变成下移不会崩，
        // 只是「点上去它往下走了」。
        val moved = mutableListOf<Pair<OverviewSection, Boolean>>()
        val toggled = mutableListOf<Pair<OverviewSection, Boolean>>()
        var reset = false
        val actions = object : SettingsActions by noop {
            override fun moveOverviewSection(section: OverviewSection, up: Boolean) {
                moved += section to up
            }

            override fun setOverviewSectionVisible(section: OverviewSection, visible: Boolean) {
                toggled += section to visible
            }

            override fun resetOverview() {
                reset = true
            }
        }
        val rows = SettingsMapper.sections(
            account = SettingsUiState.AccountUi(),
            appearance = AppearanceUiState(),
            notify = NotifyUiState(),
            dav = DavUiState(),
            update = UpdateUiState.Idle,
            versionName = "1.1.1",
            nowMillis = NOW,
            actions = actions,
        ).first { it.key == "overview" }.rows

        val card = rows.first { it.key == "overview-card" } as SettingsRowUi.Sortable
        card.onMove(true)
        card.onMove(false)
        assertEquals(
            listOf(OverviewSection.Card to true, OverviewSection.Card to false),
            moved,
        )
        card.onToggle(false)
        assertEquals(listOf(OverviewSection.Card to false), toggled)

        val resetRow = rows.first { it.key == "overview-reset" } as SettingsRowUi.Action
        resetRow.onClick()
        assertTrue("恢复默认必须真的调下去", reset)
    }

    @Test
    fun `第一张不能上移、最后一张不能下移`() {
        val rows = sections().first { it.key == "overview" }.rows
        val first = rows.sortable("overview-${OverviewSection.entries.first().name.lowercase()}")
        val last = rows.sortable("overview-${OverviewSection.entries.last().name.lowercase()}")
        assertFalse("第一张上面没有东西", first.canUp)
        assertTrue(first.canDown)
        assertTrue(last.canUp)
        assertFalse("最后一张下面没有东西", last.canDown)
    }

    /* ---------------- 退出 ---------------- */

    @Test
    fun `没有解绑校园卡这一行，退出统一身份时一起清`() {
        // 校园卡走的就是统一身份认证，不该再摆一个「解绑校园卡」的另一套说法。
        // 退统一身份时卡、电费、澡堂、查寝本来就一起清（见 TaskViewModel.logoutSso）。
        val bound = sections(account = SettingsUiState.AccountUi(cardLoggedIn = true))
        assertNull("没有「解绑校园卡」这个说法", bound.row("account-card-unbind"))
        assertEquals("统一身份认证", (bound.row("account-card") as SettingsRowUi.Action).title)
    }

    /* ---------------- 自动重登重试 ---------------- */

    @Test
    fun `被动态码挡住时才给重试入口`() {
        // 熔断是永久的：`canAttempt` 看到 blockedReason 非空就返回 false。
        // 没有这个按钮，用户只能等下次自己撞上，或者重新存一遍凭证（要求他记得密码）。
        val blocked = sections(
            account = SettingsUiState.AccountUi(
                sso = AutoLoginUiState(enabled = true, blockedReason = "被动态码挡住"),
            ),
        )
        assertNotNull(blocked.row("account-sso-retry"))

        val healthy = sections(
            account = SettingsUiState.AccountUi(sso = AutoLoginUiState(enabled = true)),
        )
        assertNull("没被挡住时不啰嗦", healthy.row("account-sso-retry"))

        val noCreds = sections(
            account = SettingsUiState.AccountUi(
                sso = AutoLoginUiState(enabled = false, blockedReason = "被动态码挡住"),
            ),
        )
        assertNull("没凭证就没有可重试的", noCreds.row("account-sso-retry"))
    }

    @Test
    fun `重试结果要显示出来`() {
        val rows = sections(
            account = SettingsUiState.AccountUi(
                sso = AutoLoginUiState(
                    enabled = true,
                    blockedReason = "被动态码挡住",
                    testMessage = "重登失败（2.1s）：仍要求动态码",
                ),
            ),
        )
        val info = rows.row("account-sso-test") as? SettingsRowUi.Info
        assertNotNull("失败原因不能只弹个 toast 就没了", info)
        assertEquals("重登失败（2.1s）：仍要求动态码", info!!.title)
    }

    /* ---------------- 诊断 ---------------- */

    @Test
    fun `没有日志时不给清空入口`() {
        val rows = sections(diagnostic = DiagnosticUiState())
        assertNull("空日志没有可清的", rows.row("diag-clear"))
        val view = rows.row("diag-view") as SettingsRowUi.Action
        assertEquals("还没有记录", view.subtitle)
    }

    @Test
    fun `有日志时给出行数并允许清空`() {
        val rows = sections(
            diagnostic = DiagnosticUiState(logLines = 42, logBytes = 4096, logTail = listOf("a", "b")),
        )
        assertEquals("42 行", (rows.row("diag-view") as SettingsRowUi.Action).value)
        assertNotNull(rows.row("diag-clear"))
        // 首页入口不再写右侧小字
        assertNull(
            (home(SettingsUiState(diagnostic = DiagnosticUiState(logLines = 42), versionName = "1.1.1"))
                .first { it.key == "nav-diagnostic" } as SettingsRowUi.Action).value,
        )
    }

    @Test
    fun `诊断只说有没有凭证，不出现学号`() {
        // 这一页很可能被截图发给别人。日志本身已经脱敏，界面再漏一个学号就前功尽弃。
        val rows = sections(
            diagnostic = DiagnosticUiState(eduCredential = true, ssoCredential = false),
        )
        assertEquals("只存了教务", (rows.row("diag-creds") as SettingsRowUi.Info).value)
    }

    @Test
    fun `自动重登次数摆在诊断页上`() {
        // 这一行是为了不用 adb 也能回答「为什么又掉线了」：次数摆出来，
        // 「今天已经登了 6 次」这种异常一眼可见，而不是等学校把账号锁了才发现。
        val never = sections(diagnostic = DiagnosticUiState(autoLoginToday = 0))
        val neverRow = never.row("diag-auto-login") as SettingsRowUi.Info
        assertEquals("今天失败 0 次", neverRow.value)
        assertEquals("还没成功过", neverRow.subtitle)

        val rows = sections(
            diagnostic = DiagnosticUiState(
                autoLoginToday = 6,
                autoLoginLastOkAt = NOW - 3 * 60 * 60 * 1000L,
            ),
        )
        val row = rows.row("diag-auto-login") as SettingsRowUi.Info
        assertEquals("今天失败 6 次", row.value)
        assertEquals("最近 今天 16:00", row.subtitle)
    }

    @Test
    fun `自动重登行不是开关`() {
        // 上一轮刚把「要不要自动重登」这个开关删掉（判据是「有没有凭证」，
        // 不是「用户记不记得拨」）。这一行只负责显示，别让它长成开关的样子。
        val rows = sections(diagnostic = DiagnosticUiState(autoLoginToday = 2))
        assertTrue(rows.row("diag-auto-login") is SettingsRowUi.Info)
    }

    /* ---------------- 二级菜单 ---------------- */

    private fun home(
        state: SettingsUiState = SettingsUiState(versionName = "1.1.1"),
    ) = SettingsMapper.homeSections(state, NOW, onOpenPage = {}).flatMap { it.rows }

    @Test
    fun `首页只列分组入口，退出不在其中`() {
        val keys = home().map { it.key }
        // 「概览卡片」跟在外观后面、「诊断」垫底：两个都是低频页，
        // 但一个改的是首页内容、一个是排错用的。
        assertEquals(
            listOf(
                "nav-account", "nav-appearance", "nav-overview", "nav-notify",
                "nav-refresh", "nav-dav", "nav-about", "nav-diagnostic",
            ),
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
        assertEquals(
            "账户页要有账户组、自动登录组和退出组",
            listOf("account", "auto-login", "signout"),
            keys,
        )
    }

    @Test
    fun `每个分组页只出自己那一组`() {
        val state = SettingsUiState(versionName = "1.1.1")
        // 账户页例外：它还接自动登录组（同一件事的两半）与最底下的退出组
        SettingsPage.entries.filter { it != SettingsPage.Account }.forEach { page ->
            val sections = SettingsMapper.sectionsFor(page, state, NOW, noop)
            assertEquals("${page.label} 页应当只有一组", 1, sections.size)
            assertEquals("${page.label} 页的组 key 不对", page.key, sections.first().key)
        }
    }

    @Test
    fun `首页账户入口用三个状态点表示教务、统一身份与网盘`() {
        // 教务活着、统一身份死了、网盘没配：绿 / 黄 / 黄
        val rows = home(
            SettingsUiState(
                account = SettingsUiState.AccountUi(eduLoggedIn = true, cardLoggedIn = false),
                dav = DavUiState(server = "", user = "", hasPassword = false),
                versionName = "1.1.1",
            ),
        )
        val account = rows.first { it.key == "nav-account" } as SettingsRowUi.Action
        assertNull("一级菜单不再显示「已登录」这类文字", account.value)
        assertEquals(
            listOf(StatusDot.Ok, StatusDot.Missing, StatusDot.Missing),
            account.statusDots,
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
    fun `液态玻璃开关在开和关时说清代价`() {
        // 开关本身是个 Toggle，但两个副标题必须让人看懂「关掉换到什么」——
        // 只说「液态玻璃」没人知道关掉会发生什么。
        val on = sections(appearance = AppearanceUiState(glass = true))
            .row("appearance-glass") as SettingsRowUi.Toggle
        val off = sections(appearance = AppearanceUiState(glass = false))
            .row("appearance-glass") as SettingsRowUi.Toggle
        assertTrue("开着时应说明它是模糊", on.checked)
        assertTrue("关掉时应说明换来什么", !off.checked)
        assertFalse("两种状态的说法要不一样", on.subtitle == off.subtitle)
    }

    @Test
    fun `玻璃开关和取色是两个独立开关`() {
        // 两个都是外观组里的 Toggle，改一个不能顺带改另一个 ——
        // 它们背后是两条不同的偏好，共用一次 update 很容易写成互相覆盖。
        val rows = sections(appearance = AppearanceUiState(dynamicColor = false, glass = true))
        assertTrue((rows.row("appearance-glass") as SettingsRowUi.Toggle).checked)
        assertTrue(!(rows.row("appearance-dynamic") as SettingsRowUi.Toggle).checked)
    }

    @Test
    fun `首页提醒入口不再显示开了几项`() {
        val rows = home(
            SettingsUiState(
                notify = NotifyUiState(classReminderOn = true, powerLowAlertOn = true),
                versionName = "1.1.1",
            ),
        )
        val notify = rows.first { it.key == "nav-notify" } as SettingsRowUi.Action
        assertNull(notify.value)
        assertNull(notify.subtitle)
    }

    @Test
    fun `首页网盘入口不再写未配置`() {
        val rows = home(SettingsUiState(versionName = "1.1.1"))
        assertNull((rows.first { it.key == "nav-dav" } as SettingsRowUi.Action).value)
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
        assertEquals("同一个状态两处说法必须一致", flat, (paged as SettingsRowUi.Action).value)
    }

    private companion object {
        /** 固定时刻，避免用例随「今天」漂移。 */
        val NOW: Long = SettingsMapper.at(2026, 12, 4, 19, 0)
    }
}