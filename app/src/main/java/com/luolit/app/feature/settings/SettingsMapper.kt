package com.luolit.app.feature.settings

import com.luolit.app.feature.overview.OverviewLayout
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.DavUiState
import com.luolit.app.model.DiagnosticUiState
import com.luolit.app.model.NotifyUiState
import com.luolit.app.model.RefreshUiState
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
 * 各分组的具体行在 `Settings*Sections.kt` 里；这里只负责组装、首页入口与时间文案，
 * 加一行设置时不必再翻千行文件。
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
