package com.luolit.app.feature.settings

import com.luolit.app.feature.overview.OverviewLayout
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.DavUiState
import com.luolit.app.model.DiagnosticUiState
import com.luolit.app.model.NameMode
import com.luolit.app.model.NotifyUiState
import com.luolit.app.model.RefreshUiState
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
        refresh: RefreshUiState = RefreshUiState(),
        overview: OverviewLayout = OverviewLayout.Default,
        diagnostic: DiagnosticUiState = DiagnosticUiState(),
    ): List<SettingsSectionUi> = listOfNotNull(
        accountSection(account, nowMillis, actions),
        autoLoginSection(account, actions),
        appearanceSection(appearance, actions),
        overviewSection(overview, actions),
        refreshSection(refresh, actions),
        notifySection(notify, actions),
        davSection(dav, actions),
        aboutSection(update, versionName, actions),
        diagnosticSection(diagnostic, nowMillis, actions),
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
            autoLoginSection(state.account, actions),
            signOutSection(state.account, actions),
        )

        SettingsPage.Appearance -> listOf(appearanceSection(state.appearance, actions))
        SettingsPage.Overview -> listOf(overviewSection(state.overview, actions))
        SettingsPage.Notify -> listOf(notifySection(state.notify, actions))
        SettingsPage.Refresh -> listOf(refreshSection(state.refresh, actions))
        SettingsPage.Dav -> listOf(davSection(state.dav, actions))
        SettingsPage.About -> listOf(aboutSection(state.update, state.versionName, actions))
        SettingsPage.Diagnostic -> listOf(diagnosticSection(state.diagnostic, nowMillis, actions))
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

        SettingsPage.Overview ->
            if (state.overview == OverviewLayout.Default) "默认" else "${state.overview.visible.size} 张在显示"
        SettingsPage.Notify -> {
            val on = listOf(
                state.notify.classReminderOn,
                state.notify.powerLowAlertOn,
                state.notify.checkinReminderOn,
                state.notify.keepAliveOn,
            ).count { it }
            if (on == 0) "都关着" else "开了 $on 项"
        }

        SettingsPage.Refresh -> state.refresh.summary

        SettingsPage.Dav -> if (state.dav.configured) state.dav.user.ifBlank { "已配置" } else "未配置"
        SettingsPage.About -> state.versionName.ifBlank { null }
        SettingsPage.Diagnostic -> state.diagnostic.summary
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
        // 定时刷新不需要任何系统权限，只在真开着时提醒一句「只在应用运行时跑」——
        // 这是它和「后台保活」最容易混淆的地方，用户会以为关屏也一直刷。
        SettingsPage.Refresh -> if (state.refresh.eduOn || state.refresh.cardOn) {
            "只在应用运行时生效，关掉进程后要等下次打开"
        } else {
            null
        }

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
            // 解绑只在「绑过」或「绑过但失效」时出现：从没绑过的人不需要这一行。
            //
            // 它一直不存在 —— `CampusCoordinator.unbind()` 写好了、能跑，零调用。
            // 于是用户绑过一次之后唯一的出路是「完全退出」，那会把网盘配置与提醒一起清掉，
            // 代价远大于「我只是不想再用校园卡了」（见 `docs/DEFECTS.md` D4）。
            if (account.cardLoggedIn || account.cardExpired) {
                add(
                    SettingsRowUi.Action(
                        key = "account-card-unbind",
                        title = "解绑校园卡",
                        subtitle = "清掉余额、电费与统一身份凭证",
                        destructive = true,
                        onClick = actions::unbindCard,
                    ),
                )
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

    /**
     * 「自动登录」：两套账号密码 + 两个开关，各三行。
     *
     * 为什么单独成组，不塞进账户组：账户组回答的是「我是谁、现在活着吗」，
     * 这里回答的是「掉线了怎么办」。混在一起时长这样（真机实测）：教务账户、
     * 教务凭证、教务开关、清除教务、统一身份、上次同步、统一身份凭证…——
     * 两个账户的登录状态被六行配置隔开，扫一眼根本看不出余额是不是旧的。
     *
     * ## 这两组为什么必须存在
     *
     * 保活探针能续住「子站会话 2 小时闲置」，但统一身份的 `TGC` 有 **8 小时绝对
     * 上限**，换票延长不了；教务那边 cookie 被服务端判掉也是同理。隔天打开必然
     * 失效，那时只有自动重登能救 —— 而它的前提是「本机存过账号密码」。
     *
     * 在此之前，`SsoController.save` / `setAutoLogin` 与 `EduAuthController.saveAuto`
     * / `disableAuto` 全部零调用（只到 `TaskViewModel` 就断了），于是：统一身份那
     * 1285 行（自动重登 + 滑块求解）永远不执行；教务更糟 —— 它是「有凭证就静默重登」，
     * **连关都关不掉**，用户唯一的办法是回登录页取消那个默认勾选的「记住账号密码」。
     *
     * ## 文案字数
     *
     * 副标题在 1440px 的真机上大约 13 个汉字就折行，而 `MochiListRow` 的副标题折行
     * 后会独占一行、把已有两行的行再撑高（实测「只在会话失效时重登，平时不动」被切成
     * 「…平时不」+「动」）。这类话只留最必要的半句，细节靠下面那行 footer 讲。
     */
    private fun autoLoginSection(
        account: SettingsUiState.AccountUi,
        actions: SettingsActions,
    ): SettingsSectionUi {
        // 有凭证的账户数量 —— footer 用来说「现在到底谁会自己登回来」。
        // 没有开关，所以这一句话就是全部的控制面板：存了就是会，没存就是不会。
        val stored = listOf(account.edu, account.sso).count { it.enabled }
        val rows = buildList {
            /* 教务 */
            add(
                SettingsRowUi.Action(
                    key = "account-edu-save",
                    title = if (account.edu.enabled) "教务凭证" else "保存教务凭证",
                    subtitle = if (account.edu.enabled) "掉线时会自动重登" else "存下后隔天免输密码",
                    value = if (account.edu.enabled) "已保存" else "未保存",
                    onClick = actions::openEduCredentialEditor,
                ),
            )
            if (account.edu.enabled) {
                add(
                    SettingsRowUi.Action(
                        key = "account-edu-clear",
                        title = "清除教务凭证",
                        subtitle = "清除后掉线就要重新输密码",
                        onClick = actions::clearEduCredentials,
                    ),
                )
            }
            account.edu.error?.takeIf { it.isNotBlank() }?.let { message ->
                add(SettingsRowUi.Info(key = "account-edu-error", title = message))
            }

            /* 统一身份 */
            add(
                SettingsRowUi.Action(
                    key = "account-sso-save",
                    title = if (account.sso.enabled) "统一身份凭证" else "保存统一身份凭证",
                    subtitle = when {
                        !account.sso.enabled -> "存下后隔天免输密码"
                        // 「开着但当前不生效」必须说出来，否则用户以为它会自己恢复
                        account.sso.blockedReason.isNotBlank() -> "被动态码挡住，需手动登一次"
                        else -> "掉线时会自动过滑块重登"
                    },
                    value = if (account.sso.enabled) "已保存" else "未保存",
                    onClick = actions::openSsoCredentialEditor,
                ),
            )
            if (account.sso.enabled) {
                add(
                    SettingsRowUi.Action(
                        key = "account-sso-clear",
                        title = "清除统一身份凭证",
                        subtitle = "清除后掉线就要手动重登",
                        onClick = actions::clearSsoCredentials,
                    ),
                )
            }
            account.sso.error?.takeIf { it.isNotBlank() }?.let { message ->
                add(SettingsRowUi.Info(key = "account-sso-error", title = message))
            }
            // 被动态码挡住时给一个「再试一次」。
            //
            // 熔断是永久的（`canAttempt` 看到 blockedReason 非空就返回 false），
            // 而界面上原来只有一句「需手动登一次」，没有任何按钮能替他做这件事。
            // 用户只能等下次自己撞上，或者重新存一遍凭证 —— 后者要求他记得密码。
            if (account.sso.enabled && account.sso.blockedReason.isNotBlank()) {
                add(
                    SettingsRowUi.Action(
                        key = "account-sso-retry",
                        title = if (account.sso.testBusy) "正在重试…" else "立即重试自动登录",
                        subtitle = "重新过一遍滑块，成了就恢复",
                        onClick = actions::retrySsoAutoLogin,
                    ),
                )
            }
            account.sso.testMessage?.takeIf { it.isNotBlank() }?.let { message ->
                add(SettingsRowUi.Info(key = "account-sso-test", title = message))
            }
        }
        return SettingsSectionUi(
            key = "auto-login",
            header = "自动登录",
            rows = rows,
            footer = when {
                stored == 0 -> "存下账号密码后，隔天打开不必重新登录。密码加密存在本机，不上传、不写进网盘同步包。"
                account.sso.blockedReason.isNotBlank() ->
                    "统一身份被企业微信动态码挡住了，自动重登已停手。手动登一次或重新保存凭证即可恢复。"
                else -> "两个账户掉线时都会自己登回来，平时不打扰。"
            },
        )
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
                SettingsRowUi.Toggle(
                    key = "appearance-glass",
                    title = "液态玻璃",
                    // 副标题都控制在 10 字上下：真机上超过约 13 个汉字会折行，
                    // 同组行高就参差不齐（见 SettingsMapperTest 的那条守卫）。
                    subtitle = if (appearance.glass) "顶栏与标签栏模糊" else "纯色顶栏，更跟手",
                    checked = appearance.glass,
                    onChange = actions::setGlass,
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

    /* ---------------- 概览卡片 ---------------- */

    /**
     * 概览卡片的顺序与显隐。
     *
     * 模型（`moved` / `withVisible` / `canHide` / 持久化）早在概览页上线时就写好了，
     * 但三个写方法一直零调用 —— 用户能看见卡片，却调不了顺序、关不掉「寝室电费」
     * 这种自己用不上的卡（见 `docs/DEFECTS.md` D2）。这一组就是那三个方法的消费方。
     *
     * 每张卡一行，三件事挤在一行里：上移、下移、显隐。隐藏的卡**不消失**，
     * 仍在列表里、仍在原位置 —— 只是开关关着。否则「关掉之后想再打开」就要
     * 翻遍整个列表找它。
     */
    private fun overviewSection(
        layout: OverviewLayout,
        actions: SettingsActions,
    ): SettingsSectionUi {
        val rows = layout.order.mapIndexed { index, section ->
            val visible = layout.isVisible(section)
            SettingsRowUi.Sortable(
                key = "overview-${section.name.lowercase()}",
                title = section.label,
                // 只有「关不掉」那一种情况需要解释；其余留空，行高才整齐
                subtitle = if (visible && !layout.canHide(section)) "最后一张，不能隐藏" else null,
                visible = visible,
                canHide = layout.canHide(section),
                canUp = index > 0,
                canDown = index < layout.order.lastIndex,
                onToggle = { actions.setOverviewSectionVisible(section, it) },
                onMove = { up -> actions.moveOverviewSection(section, up) },
            )
        }
        val hidden = layout.order.count { !layout.isVisible(it) }
        return SettingsSectionUi(
            key = "overview",
            header = "概览卡片",
            rows = rows + SettingsRowUi.Action(
                key = "overview-reset",
                title = "恢复默认顺序",
                subtitle = if (hidden > 0) "顺带把藏起来的 $hidden 张放出来" else null,
                onClick = actions::resetOverview,
            ),
            footer = "隐藏的卡片保留原来的位置，重新打开还在原处。至少留一张，最后一张不能关。",
        )
    }

    /* ---------------- 诊断 ---------------- */

    /**
     * 诊断：本机会话 / 凭证状态 + 日志。
     *
     * 这一页之前**不存在**，而 `AuthLog` 一直在写（登录、CAS 换票、滑块、探针、
     * 解绑都有记录），全仓却只有测试读过它 —— 用户想知道「为什么又掉线了」
     * 只能靠 adb（见 `docs/DEFECTS.md` D8）。
     *
     * 日志本身已经脱敏（不写密码、不写 cookie 值、学号打码），所以「整份复制」
     * 是安全的：用户把那段文字发给开发者，比让他去装 adb 现实得多。
     */
    private fun diagnosticSection(
        diagnostic: DiagnosticUiState,
        nowMillis: Long,
        actions: SettingsActions,
    ): SettingsSectionUi {
        val rows = buildList {
            add(
                SettingsRowUi.Info(
                    key = "diag-version",
                    title = "版本",
                    value = diagnostic.versionName.ifBlank { "未知" },
                ),
            )
            add(
                SettingsRowUi.Info(
                    key = "diag-edu",
                    title = "教务会话",
                    value = if (diagnostic.eduSession) "已连接" else "未连接",
                ),
            )
            add(
                SettingsRowUi.Info(
                    key = "diag-sso",
                    title = "统一身份会话",
                    value = if (diagnostic.ssoSession) "已连接" else "未连接",
                ),
            )
            add(
                SettingsRowUi.Info(
                    key = "diag-creds",
                    title = "本机凭证",
                    // 只说「有没有」，不出现学号 —— 这一页很可能被截图发给别人
                    value = when {
                        diagnostic.eduCredential && diagnostic.ssoCredential -> "两个都存了"
                        diagnostic.eduCredential -> "只存了教务"
                        diagnostic.ssoCredential -> "只存了统一身份"
                        else -> "都没存"
                    },
                ),
            )
            /*
             * 自动重登频次：这一页存在的意义就是「不用 adb 也能回答为什么掉线」。
             * 次数摆在明面上，用户和开发者都能看出「今天已经登了 6 次」这种异常，
             * 而不是等学校那边把账号锁了才发现。
             */
            add(
                SettingsRowUi.Info(
                    key = "diag-auto-login",
                    title = "自动重登",
                    subtitle = if (diagnostic.autoLoginLastOkAt <= 0L) {
                        "还没成功过"
                    } else {
                        "最近 ${syncTimeLabel(diagnostic.autoLoginLastOkAt, nowMillis)}"
                    },
                    value = "今天 ${diagnostic.autoLoginToday} 次",
                ),
            )
            add(
                SettingsRowUi.Action(
                    key = "diag-view",
                    title = "查看最近记录",
                    subtitle = if (diagnostic.logLines == 0) "还没有记录" else null,
                    value = if (diagnostic.logLines == 0) null else "${diagnostic.logLines} 行",
                    onClick = actions::openDiagnosticLog,
                ),
            )
            add(
                SettingsRowUi.Action(
                    key = "diag-copy",
                    title = "复制全部日志",
                    subtitle = "发给开发者时用这个",
                    onClick = actions::copyDiagnosticLog,
                ),
            )
            if (diagnostic.logLines > 0) {
                add(
                    SettingsRowUi.Action(
                        key = "diag-clear",
                        title = "清空日志",
                        subtitle = "只删记录，不动任何数据",
                        destructive = true,
                        onClick = actions::clearDiagnosticLog,
                    ),
                )
            }
        }
        return SettingsSectionUi(
            key = "diagnostic",
            header = "诊断",
            rows = rows,
            footer = "日志不含密码与 Cookie 内容，只记域名、状态码与耗时。清空不影响课表、成绩与登录状态。",
        )
    }

    /* ---------------- 提醒 ---------------- */

    /**
     * 后台定时刷新：教务、校园卡各一套开关 + 间隔。
     *
     * **这一组曾经整组不存在。** `AutoRefreshScheduler` 一直在跑一个 60 秒循环，
     * 但拨开它的唯一入口是旧 Web 界面的 `WebBridge`，Web 界面删除后没人补，
     * 于是到期判定里的 `enabled` 恒为假，刷新从来没跑过
     * （见 `docs/DEFECTS.md` D1）。所以这里的重点不是「加两个开关」，
     * 而是**让这条链有第二个、也是唯一的消费方**。
     *
     * 与「提醒」组分开：这组不发通知、不要任何系统权限，只是静默地把数据更新。
     * 混进提醒组会让「还差通知权限」那句话变成假话。
     *
     * 默认关着 —— 这与刚撤掉的「自动重登开关」不是同一条判据：
     * 自动重登的判据是「本机有没有凭证」（用户不需要学）；
     * 定时刷新的代价是真实的（后台请求、耗电、可能撞上教务风控），
     * **这个代价必须由用户知情地选择**，所以它就该是一个显式的开关。
     */
    private fun refreshSection(
        refresh: RefreshUiState,
        actions: SettingsActions,
    ): SettingsSectionUi {
        val rows = buildList {
            add(
                SettingsRowUi.Toggle(
                    key = "refresh-edu",
                    title = "教务数据",
                    subtitle = "课表、考试、成绩",
                    checked = refresh.eduOn,
                    onChange = actions::setEduRefreshOn,
                ),
            )
            // 间隔只在开着的时候出现：关着时给一个能改的间隔，会让人以为改完就生效了
            if (refresh.eduOn) {
                add(
                    SettingsRowUi.Choice(
                        key = "refresh-edu-interval",
                        title = "教务刷新间隔",
                        value = RefreshUiState.label(refresh.eduMinutes),
                        options = RefreshUiState.INTERVALS.map { minutes ->
                            SettingsRowUi.Choice.Option(
                                label = RefreshUiState.label(minutes),
                                selected = minutes == refresh.eduMinutes,
                                onSelect = { actions.setEduRefreshMinutes(minutes) },
                            )
                        },
                    ),
                )
            }
            add(
                SettingsRowUi.Toggle(
                    key = "refresh-card",
                    title = "校园卡余额",
                    subtitle = "余额与寝室电费",
                    checked = refresh.cardOn,
                    onChange = actions::setCardRefreshOn,
                ),
            )
            if (refresh.cardOn) {
                add(
                    SettingsRowUi.Choice(
                        key = "refresh-card-interval",
                        title = "校园卡刷新间隔",
                        value = RefreshUiState.label(refresh.cardMinutes),
                        options = RefreshUiState.INTERVALS.map { minutes ->
                            SettingsRowUi.Choice.Option(
                                label = RefreshUiState.label(minutes),
                                selected = minutes == refresh.cardMinutes,
                                onSelect = { actions.setCardRefreshMinutes(minutes) },
                            )
                        },
                    ),
                )
            }
        }
        return SettingsSectionUi(
            key = "refresh",
            header = "自动刷新",
            rows = rows,
            footer = refreshFooter(refresh),
        )
    }

    private fun refreshFooter(refresh: RefreshUiState): String = when {
        !refresh.eduOn && !refresh.cardOn ->
            "打开后不用手动下拉，数据会自己更新。"
        // 别把「只在应用运行时」藏起来：这是它和「后台保活」最大的差别，
        // 用户很容易以为开了就能关屏一直刷
        else ->
            "只在应用运行时生效。手动下拉刷新不受影响。"
    }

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
            // 缺哪项给哪项的出口。以前页脚只是「说」，用户看到「还差通知权限」之后
            // 只能自己去系统设置里翻 —— 诊断准确、动作缺失（D16）。
            // 只有真开了提醒才出现：没开提醒时去开权限是白费功夫。
            if (notify.anyReminderOn()) {
                if (notify.needsNotifications() && !notify.notificationsAllowed) {
                    add(
                        SettingsRowUi.Action(
                            key = "notify-perm-notification",
                            title = "去开通知权限",
                            subtitle = "没有它，提醒一条都发不出来",
                            onClick = actions::openNotificationSettings,
                        ),
                    )
                }
                if (notify.needsBatteryExemption() && !notify.ignoringBatteryOptimizations) {
                    add(
                        SettingsRowUi.Action(
                            key = "notify-perm-battery",
                            title = "加入电池优化白名单",
                            subtitle = "不然系统会在后台把提醒清掉",
                            onClick = actions::openBatterySettings,
                        ),
                    )
                }
                if (notify.needsExactAlarm() && !notify.exactAlarmAllowed) {
                    add(
                        SettingsRowUi.Action(
                            key = "notify-perm-alarm",
                            title = "允许精确闹钟",
                            subtitle = "没有它，提醒可能晚几分钟到几十分钟",
                            onClick = actions::openExactAlarmSettings,
                        ),
                    )
                }
            }
        }
        return SettingsSectionUi(
            key = "notify",
            header = "提醒",
            rows = rows,
            footer = notifyHealthFooter(notify),
        )
    }

    /** 有没有真的开着提醒。没开时「去开权限」的行与页脚的诊断都不出现。 */
    private fun NotifyUiState.anyReminderOn(): Boolean =
        classReminderOn || powerLowAlertOn || checkinReminderOn || keepAliveOn

    /** 会真正发通知的提醒。保活探针只续会话，不发任何通知。 */
    private fun NotifyUiState.needsNotifications(): Boolean =
        classReminderOn || powerLowAlertOn || checkinReminderOn

    /** 依赖 AlarmManager 准点触发的那几项。电费提醒只在刷新时判断，不用闹钟。 */
    private fun NotifyUiState.needsExactAlarm(): Boolean =
        classReminderOn || checkinReminderOn

    /** 需要后台唤醒的能力：提醒闹钟与被系统冻结后会断链的保活任务。 */
    private fun NotifyUiState.needsBatteryExemption(): Boolean =
        classReminderOn || checkinReminderOn || keepAliveOn

    /**
     * 「你开了」与「系统让不让」是两件事，必须分开说。
     *
     * 只显示开关打开、实际一条通知都发不出去，是最难排查的那种「看起来正常」——
     * 所以这里把缺的权限逐条写出来，而不是笼统一句「可能无法提醒」。
     */
    private fun notifyHealthFooter(notify: NotifyUiState): String? {
        if (!notify.anyReminderOn()) return null
        val missing = buildList {
            if (notify.needsNotifications() && !notify.notificationsAllowed) add("通知权限")
            if (notify.needsBatteryExemption() && !notify.ignoringBatteryOptimizations) add("电池优化白名单")
            if (notify.needsExactAlarm() && !notify.exactAlarmAllowed) add("精确闹钟")
        }
        if (missing.isEmpty()) {
            return if (notify.needsNotifications()) {
                "系统限制都已放开，提醒能按时响。"
            } else {
                "后台保活已开启，系统限制都已放开。"
            }
        }
        val tail = "点上面的行可以直接去改。"
        return if (notify.needsNotifications()) {
            "还差${missing.joinToString("、")}，提醒可能不响。$tail"
        } else {
            "还差${missing.joinToString("、")}，后台保活可能被系统清掉。$tail"
        }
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
                    // 不说「要确认才会覆盖」了：本机没有可覆盖的数据时会直接导入，
                    // 那句话在那种情况下是假的（详见 DEFECTS D15）。
                    subtitle = "把云端那份取回本机",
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
                    destructive = true,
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