package com.luolit.app.feature.settings

import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.DavUiState
import com.luolit.app.model.NameMode
import com.luolit.app.model.NotifyUiState
import com.luolit.app.model.ThemeMode
import com.luolit.app.model.UpdateUiState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 设置页的分组逻辑：把四块 controller 状态拼成一串 [SettingsSectionUi]。
 *
 * **全是纯函数**，时间用毫秒参数传进来，所以能在 JVM 单测里跑 —— 设置页最容易出的错
 * 不是画错，是**说错话**（「已登录」掩盖统一身份已过期、开关开着但系统不让发通知），
 * 这类判断必须可测。
 *
 * 页面拿到分组后只负责画，不再判断任何文案 —— 与概览页 `OverviewMapper` 同一套分工。
 */
object SettingsMapper {

    /**
     * 组装全部分组。
     *
     * @param account 账户与登录状态（已在 ViewModel 里合好）
     * @param appearance 外观
     * @param notify 提醒与系统权限
     * @param dav 网盘同步
     * @param update 检查更新
     * @param versionName 本机版本号
     * @param nowMillis 当前时刻，用来算「上次同步于…」
     * @param actions 全部意图入口
     */
    fun sections(
        account: SettingsUiState.AccountUi,
        appearance: AppearanceUiState,
        notify: NotifyUiState,
        dav: DavUiState,
        update: UpdateUiState,
        versionName: String,
        nowMillis: Long,
        actions: SettingsActions,
    ): List<SettingsSectionUi> = listOfNotNull(
        accountSection(account, nowMillis, actions),
        appearanceSection(appearance, actions),
        notifySection(notify, actions),
        davSection(dav, actions),
        aboutSection(update, versionName, actions),
        signOutSection(account, actions),
    )

    /**
     * 二级菜单：首页只列分组入口。
     *
     * 每个入口的右侧值是该组**最能说明现状的那一句**（深浅模式当前选了什么、
     * 统一身份还活着没有、网盘配好没有）。首页因此不只是导航，扫一眼就知道
     * 有没有哪一项不对 —— 只有一个箭头的入口列表等于逼用户逐页点进去查。
     *
     * 退出不放进首页的分组列表：它是破坏性操作，放在「账户」页最底下
     * （见 [sectionsFor]），跟「我是谁、怎么重登」放在一起才讲得通。
     */
    fun homeSections(
        state: SettingsUiState,
        nowMillis: Long,
        onOpenPage: (SettingsPage) -> Unit,
        onOpenBath: (() -> Unit)? = null,
        onOpenCheckin: (() -> Unit)? = null,
    ): List<SettingsSectionUi> {
        val rows = SettingsPage.entries.map { page ->
            SettingsRowUi.Action(
                key = "nav-${page.key}",
                title = page.label,
                subtitle = pageSubtitle(page, state),
                value = pageValue(page, state),
                onClick = { onOpenPage(page) },
            )
        }
        return listOfNotNull(
            SettingsSectionUi(
                key = "home",
                header = null,
                rows = rows,
                footer = "洛理Lite ${state.versionName}".trim().takeIf { state.versionName.isNotBlank() },
            ),
            lifeSection(state, onOpenBath, onOpenCheckin),
        )
    }

    /**
     * 「校园生活」：澡堂与查寝的常驻入口。
     *
     * 为什么不只靠概览卡：
     *  - **澡堂卡只在有进行中的订单时才出现**（没订单时那张卡只会说「去预约」，
     *    那是澡堂页的事）。可用户恰恰是**没订单时才来约**的；
     *  - **查寝卡要 `bound && loaded`**，而 `loaded` 只有本次进程里读过一次状态才成立。
     *    冷启动直接进设置、或者从没刷新成功的用户，首页上根本没有这张卡。
     *
     * 结果就是「页面做好了、入口却找不到」—— 与 `CardLoginActivity` 声明了很久
     * 却没有一个 `startActivity` 是同一类问题。所以给一个不依赖任何数据的常驻入口。
     *
     * 两个回调都可空：`SettingsHomeScreen` 的预览与「一次性看全」场景不接它们，
     * 这时整组不出现，而不是留两个点了不动的位置。
     */
    fun lifeSection(
        state: SettingsUiState,
        onOpenBath: (() -> Unit)?,
        onOpenCheckin: (() -> Unit)?,
    ): SettingsSectionUi? {
        if (onOpenBath == null && onOpenCheckin == null) return null
        val rows = buildList {
            if (onOpenBath != null) {
                add(
                    SettingsRowUi.Action(
                        key = "life-bath",
                        title = "澡堂预约",
                        // 只说这一页能干什么，不复述状态：状态是概览卡的事，
                        // 两处各写一份迟早说法不一致
                        subtitle = if (state.account.cardLoggedIn) {
                            "预约时段、看用水码与空位"
                        } else {
                            "需先绑定统一身份"
                        },
                        onClick = onOpenBath,
                    ),
                )
            }
            if (onOpenCheckin != null) {
                add(
                    SettingsRowUi.Action(
                        key = "life-checkin",
                        title = "智能查寝",
                        subtitle = if (state.account.cardLoggedIn) {
                            "今日签到状态、位置与一键签到"
                        } else {
                            "需先绑定统一身份"
                        },
                        onClick = onOpenCheckin,
                    ),
                )
            }
        }
        return SettingsSectionUi(key = "life", header = "校园生活", rows = rows)
    }

    /**
     * 某个分组页要显示的内容。
     *
     * 账户页把「退出」接在自己后面：两者讲的都是同一件事（这台机器上还登着谁、
     * 怎么把登录状态收走）。其余分组各自一屏。
     */
    fun sectionsFor(
        page: SettingsPage,
        state: SettingsUiState,
        nowMillis: Long,
        actions: SettingsActions,
    ): List<SettingsSectionUi> = when (page) {
        SettingsPage.Account -> listOfNotNull(
            accountSection(state.account, nowMillis, actions),
            signOutSection(state.account, actions),
        )

        SettingsPage.Appearance -> listOf(appearanceSection(state.appearance, actions))
        SettingsPage.Notify -> listOf(notifySection(state.notify, actions))
        SettingsPage.Dav -> listOf(davSection(state.dav, actions))
        SettingsPage.About -> listOf(aboutSection(state.update, state.versionName, actions))
    }

    /** 首页入口的右侧值：一眼看出这一组是否正常。 */
    private fun pageValue(page: SettingsPage, state: SettingsUiState): String? = when (page) {
        SettingsPage.Account -> when {
            state.account.eduLoggedIn -> "已登录"
            state.account.expired -> "登录已失效"
            state.account.readOnly -> "只读浏览"
            else -> "未登录"
        }

        SettingsPage.Appearance -> state.appearance.themeMode.label
        SettingsPage.Notify -> {
            val on = listOf(
                state.notify.classReminderOn,
                state.notify.powerLowAlertOn,
                state.notify.checkinReminderOn,
                state.notify.keepAliveOn,
            ).count { it }
            if (on == 0) "都关着" else "开了 $on 项"
        }

        SettingsPage.Dav -> if (state.dav.configured) state.dav.user.ifBlank { "已配置" } else "未配置"
        SettingsPage.About -> state.versionName.ifBlank { null }
    }

    /** 首页入口的副标题：只在**需要用户动手**时才写，平时留空保持清爽。 */
    private fun pageSubtitle(page: SettingsPage, state: SettingsUiState): String? = when (page) {
        // 两个账户分开判：统一身份单独过期时，账户页顶上那句「已登录」是教务的
        SettingsPage.Account -> when {
            !state.account.cardLoggedIn && state.account.eduLoggedIn -> "统一身份未登录，余额与电费是旧数据"
            state.account.expired -> "登录已失效，重新登录后才会更新"
            else -> null
        }

        SettingsPage.Notify -> notifyHealthFooter(state.notify)
        else -> null
    }

    /* ---------------- 账户 ---------------- */

    private fun accountSection(
        account: SettingsUiState.AccountUi,
        nowMillis: Long,
        actions: SettingsActions,
    ): SettingsSectionUi {
        val who = when {
            account.name.isNotBlank() && account.id.isNotBlank() -> "${account.name} · ${account.id}"
            account.name.isNotBlank() -> account.name
            account.id.isNotBlank() -> account.id
            else -> ""
        }
        val rows = buildList {
            if (who.isNotBlank()) {
                add(SettingsRowUi.Info(key = "account-who", title = who))
            }
            // 两个账户分开列：它们各自单独过期，合成一句「已登录」会掩盖余额是旧的
            add(
                SettingsRowUi.Info(
                    key = "account-edu",
                    title = "教务账户",
                    value = when {
                        account.eduLoggedIn -> "已登录"
                        account.expired -> "登录已失效"
                        else -> "未登录"
                    },
                ),
            )
            // 统一身份这一行**必须是可点的**。
            //
            // 校园卡走的是学校统一身份认证（带验证码与设备指纹），只能用
            // `CardLoginActivity` 的 WebView 人工登一次。原来这里是一行纯展示的
            // `Info`，界面上说得清「未登录」，却没有任何入口能打开那个登录页 ——
            // 于是余额卡一直红着「登录已失效」，用户点遍整个应用也治不好。
            add(
                SettingsRowUi.Action(
                    key = "account-card",
                    title = "统一身份",
                    subtitle = when {
                        account.cardLoggedIn -> "校园卡、电费与澡堂都靠它"
                        account.cardExpired -> "已失效，重新绑定后余额与电费才会更新"
                        else -> "还没绑定，余额与电费读不到"
                    },
                    value = when {
                        account.cardLoggedIn -> "已绑定"
                        account.cardExpired -> "已失效"
                        else -> "未绑定"
                    },
                    onClick = actions::bindCard,
                ),
            )
            account.lastSyncAt.takeIf { it > 0L }?.let { at ->
                add(
                    SettingsRowUi.Info(
                        key = "account-last-sync",
                        title = "上次读到数据",
                        value = syncTimeLabel(at, nowMillis),
                    ),
                )
            }

            // 统一身份的本地凭证与自动重登。
            //
            // 这两行为什么必须存在：保活探针每 15 分钟换一次子站会话，能一直续住
            // 「2 小时闲置」那道窗口，但 `TGC` 还有 **8 小时绝对上限**，换票延长不了它。
            // 隔天打开、或者上午登完下午再用，`TGC` 必然已废 —— 此时 `CasAutoAuth`
            // 才是唯一的出路，而它的前提是「本机存过账号密码」。
            //
            // 之前这两行不存在，于是底层那 1285 行（自动重登 + 滑块求解）永远不执行，
            // 界面上却看不出缺了什么，只是隔天必定要手动重登一次。
            add(
                SettingsRowUi.Action(
                    key = "account-sso-save",
                    title = if (account.sso.enabled) "统一身份凭证" else "保存统一身份凭证",
                    subtitle = when {
                        account.sso.enabled && account.sso.autoLogin ->
                            "已开启自动重登，TGC 到期后自动过滑块，遇企业微信动态码会停手"
                        account.sso.enabled -> "已存本机（加密），可开启掉线自动重登"
                        else -> "保存后隔天打开不必重新输密码"
                    },
                    value = if (account.sso.enabled) "已保存" else "未保存",
                    onClick = actions::openSsoCredentialEditor,
                ),
            )
            add(
                SettingsRowUi.Toggle(
                    key = "account-sso-auto",
                    title = "掉线自动重登",
                    subtitle = when {
                        !account.sso.enabled -> "先保存凭证才能开启"
                        account.sso.blockedReason.isNotBlank() -> "上次被挡：${account.sso.blockedReason}"
                        else -> "只在会话失效时重登，平时不动"
                    },
                    checked = account.sso.autoLogin,
                    // 没凭证时不给拨：拨了 `SsoController` 会弹「请先保存」，那等于
                    // 在必然失败的位置放一个能点的开关。置灰比弹错好。
                    onChange = if (account.sso.enabled) actions::setSsoAutoLogin else null,
                ),
            )
            if (account.sso.enabled) {
                add(
                    SettingsRowUi.Action(
                        key = "account-sso-clear",
                        title = "清除统一身份凭证",
                        subtitle = "连带关闭自动重登；已登录的会话不受影响",
                        onClick = actions::clearSsoCredentials,
                    ),
                )
            }
            account.sso.error?.takeIf { it.isNotBlank() }?.let { message ->
                add(SettingsRowUi.Info(key = "account-sso-error", title = message))
            }
            add(
                SettingsRowUi.Action(
                    key = "account-login",
                    title = if (account.anyLoggedIn) "重新登录" else "登录",
                    subtitle = if (account.expired && !account.eduLoggedIn) {
                        "登录已失效，重新登录后余额与课表才会更新"
                    } else {
                        null
                    },
                    onClick = actions::requestLogin,
                ),
            )
        }
        return SettingsSectionUi(key = "account", header = "账户", rows = rows)
    }

    /* ---------------- 外观 ---------------- */

    /**
     * 外观组。
     *
     * **只放真正生效的项**。曾经这一带列过一行「AMOLED、dock 形态、课表视图/天数/隐藏空周末
     * 暂时不放」的说明 —— 那几项后来连同底层偏好一起删了：它们在新界面一个消费方都没有，
     * 留着偏好键只会让下一个人以为「功能已实现、只差接线」。约定见 `docs/NAMING.md`。
     */
    private fun appearanceSection(
        appearance: AppearanceUiState,
        actions: SettingsActions,
    ): SettingsSectionUi {
        val rows = buildList {
            add(
                SettingsRowUi.Choice(
                    key = "appearance-theme",
                    title = "深浅模式",
                    value = appearance.themeMode.label,
                    options = ThemeMode.entries.map { mode ->
                        SettingsRowUi.Choice.Option(
                            label = mode.label,
                            selected = appearance.themeMode == mode,
                            onSelect = { actions.setThemeMode(mode) },
                        )
                    },
                ),
            )
            add(
                SettingsRowUi.Toggle(
                    key = "appearance-dynamic",
                    title = "跟随壁纸取色",
                    subtitle = if (appearance.dynamicColor) {
                        "配色由系统壁纸生成"
                    } else {
                        "使用洛理蓝"
                    },
                    checked = appearance.dynamicColor,
                    onChange = actions::setDynamicColor,
                ),
            )
            add(
                SettingsRowUi.Choice(
                    key = "appearance-name",
                    title = "概览称呼",
                    value = appearance.nameMode.label,
                    options = NameMode.entries.map { mode ->
                        SettingsRowUi.Choice.Option(
                            label = mode.label,
                            selected = appearance.nameMode == mode,
                            onSelect = { actions.setNameMode(mode) },
                        )
                    },
                ),
            )
            // 昵称只在「用昵称」时才有意义：显示着却改不了，比不显示更让人困惑。
            //
            // 这一行**只展示、不在这里编辑**：输入框要占据一整个 cell（MochiTextField 的
            // 高度和列表行的 52dp 对不上），塞进列表会把整组的高度节奏打乱。
            // 编辑入口是行尾那个「改」，页面用 sheet 打开输入框，见 SettingsScreen。
            if (appearance.nameMode == NameMode.Nick) {
                add(
                    SettingsRowUi.Action(
                        key = "appearance-nickname",
                        title = "昵称",
                        subtitle = if (appearance.nickname.isBlank()) "还没设，概览会显示「同学」" else null,
                        value = appearance.nickname.ifBlank { "未设置" },
                        // 真正的编辑在页面里用 sheet 做；这里给空实现会让人以为点了没反应，
                        // 所以由 ViewModel 提供一个「打开编辑」的意图
                        onClick = { actions.editNickname(appearance.nickname) },
                    ),
                )
            }
        }
        return SettingsSectionUi(
            key = "appearance",
            header = "外观",
            rows = rows,
            footer = "改完立刻生效，桌面小组件也会跟着换。",
        )
    }

    /* ---------------- 提醒 ---------------- */

    private fun notifySection(
        notify: NotifyUiState,
        actions: SettingsActions,
    ): SettingsSectionUi {
        val rows = buildList {
            add(
                SettingsRowUi.Toggle(
                    key = "notify-class",
                    title = "课前提醒",
                    subtitle = "上课前 15 分钟",
                    checked = notify.classReminderOn,
                    onChange = actions::setClassReminder,
                ),
            )
            add(
                SettingsRowUi.Toggle(
                    key = "notify-power",
                    title = "低电费提醒",
                    subtitle = "低于 10 度时提醒一次",
                    checked = notify.powerLowAlertOn,
                    onChange = actions::setPowerLowAlert,
                ),
            )
            add(
                SettingsRowUi.Toggle(
                    key = "notify-checkin",
                    title = "晚间查寝提醒",
                    subtitle = "每晚 20:35",
                    checked = notify.checkinReminderOn,
                    onChange = actions::setCheckinReminder,
                ),
            )
            add(
                SettingsRowUi.Toggle(
                    key = "notify-keepalive",
                    title = "统一身份后台保活",
                    subtitle = "每 15 分钟续一次会话，避免校园卡与电费掉线",
                    checked = notify.keepAliveOn,
                    onChange = actions::setKeepAlive,
                ),
            )
            // 探针：手动跑一次，比等定时任务直观
            add(
                SettingsRowUi.Action(
                    key = "notify-probe",
                    title = if (notify.probeBusy) "正在检查…" else "立刻检查一次会话",
                    subtitle = if (notify.keepAliveLastAt > 0L) {
                        "上次：${notify.keepAliveLastSummary.ifBlank { "已完成" }}"
                    } else {
                        null
                    },
                    onClick = actions::runProbeNow,
                ),
            )
        }
        return SettingsSectionUi(
            key = "notify",
            header = "提醒",
            rows = rows,
            footer = notifyHealthFooter(notify),
        )
    }

    /**
     * 「你开了」与「系统让不让」是两件事，必须分开说。
     *
     * 只显示开关打开、实际一条通知都发不出去，是最难排查的那种「看起来正常」——
     * 所以这里把缺的权限逐条写出来，而不是笼统一句「可能无法提醒」。
     */
    private fun notifyHealthFooter(notify: NotifyUiState): String? {
        val missing = buildList {
            if (!notify.notificationsAllowed) add("通知权限")
            if (!notify.ignoringBatteryOptimizations) add("电池优化白名单")
            if (!notify.exactAlarmAllowed) add("精确闹钟")
        }
        val anyOn = notify.classReminderOn ||
            notify.powerLowAlertOn ||
            notify.checkinReminderOn ||
            notify.keepAliveOn
        if (!anyOn) return null
        if (missing.isEmpty()) return "系统限制都已放开，提醒能按时响。"
        return "还差${missing.joinToString("、")}，提醒可能不响。"
    }

    /* ---------------- 网盘 ---------------- */

    private fun davSection(
        dav: DavUiState,
        actions: SettingsActions,
    ): SettingsSectionUi {
        val rows = buildList {
            // 配置入口放在最前：没配好之前，下面那些同步按钮点了也只会报错
            add(
                SettingsRowUi.Action(
                    key = "dav-config",
                    title = "服务器与账号",
                    subtitle = if (dav.configured) null else "还没填完整，填好后才能同步",
                    value = if (dav.configured) dav.user else "未配置",
                    onClick = actions::openDavEditor,
                ),
            )
            add(
                SettingsRowUi.Action(
                    key = "dav-test",
                    title = when {
                        dav.busy -> dav.busyLabel.ifBlank { "处理中…" }
                        else -> "测试连接"
                    },
                    subtitle = dav.message,
                    value = when (dav.tested) {
                        true -> "可用"
                        false -> "不可用"
                        null -> null
                    },
                    onClick = actions::davTest,
                ),
            )
            add(
                SettingsRowUi.Toggle(
                    key = "dav-auto-upload",
                    title = "自动上传",
                    subtitle = "数据变化后推一份到网盘",
                    checked = dav.autoUpload,
                    onChange = actions::setDavAutoUpload,
                ),
            )
            add(
                SettingsRowUi.Toggle(
                    key = "dav-auto-download",
                    title = "刷新失败时用网盘兜底",
                    subtitle = "教务连不上时读云端那份",
                    checked = dav.autoDownload,
                    onChange = actions::setDavAutoDownload,
                ),
            )
            add(
                SettingsRowUi.Action(
                    key = "dav-upload",
                    title = "立即上传",
                    value = if (dav.lastAt > 0L) syncTimeLabel(dav.lastAt, System.currentTimeMillis()) else null,
                    onClick = actions::davUpload,
                ),
            )
            add(
                SettingsRowUi.Action(
                    key = "dav-download",
                    title = "从网盘取回",
                    subtitle = "取回后要确认才会覆盖本机数据",
                    onClick = actions::davDownload,
                ),
            )
        }
        val footer = when {
            dav.pendingImport != null -> "云端那份已下载，确认后才会覆盖本机数据与设置。"
            !dav.configured -> "还没填服务器与账号密码，填好后才能同步。"
            else -> "密码加密存在本机，不会明文出现在同步包里。"
        }
        return SettingsSectionUi(
            key = "dav",
            header = "网盘同步",
            rows = rows,
            footer = footer,
        )
    }

    /* ---------------- 关于 ---------------- */

    private fun aboutSection(
        update: UpdateUiState,
        versionName: String,
        actions: SettingsActions,
    ): SettingsSectionUi {
        val (title, subtitle) = when (update) {
            UpdateUiState.Idle -> "检查更新" to null
            UpdateUiState.Checking -> "正在检查…" to null
            UpdateUiState.UpToDate -> "已是最新版本" to null
            is UpdateUiState.Available -> "有新版本 ${update.info.version}" to update.info.notes.ifBlank { null }
            is UpdateUiState.Failed -> "检查更新" to update.message
        }
        val rows = listOf(
            SettingsRowUi.Action(
                key = "about-update",
                title = title,
                subtitle = subtitle,
                value = versionName.ifBlank { null },
                onClick = {
                    // 查完再看一眼：有结果时点一下等于收起提示，避免一直挂着
                    if (update == UpdateUiState.Idle) actions.checkUpdate() else actions.dismissUpdate()
                },
            ),
            SettingsRowUi.Info(
                key = "about-app",
                title = "洛理Lite",
                subtitle = "课表、成绩、考试与校园卡",
            ),
        )
        return SettingsSectionUi(key = "about", header = "关于", rows = rows)
    }

    /* ---------------- 退出 ---------------- */

    /**
     * 退出相关单独一组、放在最底下：它是破坏性操作，不该跟日常开关混在一起。
     *
     * 两种退出的区别要在副标题里写清楚 —— 「退出登录」保留缓存，仍然能看课表；
     * 「完全退出」连本地数据和网盘配置一起清，回到刚装好的样子。用户分不清这两个
     * 就会选错：以为只是退出账号，结果数据没了。
     */
    private fun signOutSection(
        account: SettingsUiState.AccountUi,
        actions: SettingsActions,
    ): SettingsSectionUi? {
        if (!account.anyLoggedIn && !account.readOnly) return null
        val rows = buildList {
            add(
                SettingsRowUi.Action(
                    key = "signout-account",
                    title = "退出登录",
                    subtitle = "保留本机缓存，仍可浏览课表；网盘配置也留着",
                    onClick = actions::logout,
                ),
            )
            add(
                SettingsRowUi.Action(
                    key = "signout-all",
                    title = "完全退出",
                    subtitle = "同时清空本地数据与网盘配置，回到刚装好的样子",
                    onClick = actions::fullLogout,
                ),
            )
        }
        return SettingsSectionUi(key = "signout", header = null, rows = rows)
    }

    /* ---------------- 时间文案 ---------------- */

    private val TIME_FMT = DateTimeFormatter.ofPattern("H:mm")
    private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("M月d日 H:mm")

    /**
     * 「上次读到数据」用相对说法还是绝对时间，取决于隔了多久。
     *
     * 十分钟内说「刚刚」，同一天说「今天 15:30」，更早带日期 —— 这与概览页
     * `staleOf` 的口径一致。凌晨看到「3:15」而不知道是哪天的 3:15，是这个项目
     * 已经修过一次的旧问题。
     */
    fun syncTimeLabel(at: Long, nowMillis: Long): String {
        if (at <= 0L) return "从未"
        val diff = nowMillis - at
        if (diff in 0 until 10 * 60 * 1000L) return "刚刚"
        val zone = ZoneId.systemDefault()
        val time = Instant.ofEpochMilli(at).atZone(zone)
        val today: LocalDate = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        return when (time.toLocalDate()) {
            today -> "今天 ${time.format(TIME_FMT)}"
            today.minusDays(1) -> "昨天 ${time.format(TIME_FMT)}"
            else -> time.format(DATE_TIME_FMT)
        }
    }

    /** 给单测用：构造一个「某年某月某日某时某分」的毫秒值。 */
    fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}