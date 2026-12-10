package com.luolit.app.feature.settings

import com.luolit.app.feature.overview.OverviewLayout
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.DavUiState
import com.luolit.app.model.DiagnosticUiState
import com.luolit.app.model.NameMode
import com.luolit.app.model.NavPage
import com.luolit.app.model.NotifyUiState
import com.luolit.app.model.RefreshUiState
import com.luolit.app.model.ThemeMode
import com.luolit.app.model.ThemeSeed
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
        pages: PageLayout = PageLayout.Default,
        diagnostic: DiagnosticUiState = DiagnosticUiState(),
        autoUpdateCheck: Boolean = false,
    ): List<SettingsSectionUi> = listOfNotNull(
        accountSection(account, nowMillis, actions),
        autoLoginSection(account, actions),
        keepAliveSection(notify, actions),
        appearanceSection(appearance, actions),
        overviewSection(overview, actions),
        pagesSection(pages, actions),
        refreshSection(refresh, actions),
        notifySection(notify, actions),
        davSection(dav, actions),
        aboutSection(update, autoUpdateCheck, versionName, actions),
        diagnosticSection(diagnostic, nowMillis, actions),
        signOutSection(account, actions),
    )

    /**
     * 二级菜单：首页只列分组入口。
     *
     * 每个入口只在右侧给一个当前值（深浅模式选了什么、账号活没活着、网盘配好没有）。
     * **不写副标题**：一级菜单要一眼扫完，解释性小字会把八行撑成十六行。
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
        onOpenTasks: (() -> Unit)? = null,
    ): List<SettingsSectionUi> {
        val rows = SettingsPage.entries.map { page ->
            SettingsRowUi.Action(
                key = "nav-${page.key}",
                title = page.label,
                value = pageValue(page, state),
                statusDots = if (page == SettingsPage.Account) accountDots(state) else emptyList(),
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
            // 「校园生活」平时是底部标签页，设置里不再重复给入口。
            // 但用户可以在「页面设置」里把它关掉 —— 那一关，澡堂与查寝就只剩
            // 概览卡那两条**有数据条件**的入口了（澡堂要 `activeOrder != null`、
            // 查寝要 `bound && loaded`，而人恰恰是没订单、没绑定时才最需要进去）。
            // 所以只有它被关掉时，这里才回落出这一组，保证任何配置下都没有死路。
            if (!state.pages.isVisible(NavPage.Campus)) {
                lifeSection(onOpenBath, onOpenCheckin, onOpenTasks)
            } else {
                null
            },
        )
    }

    /**
     * 「校园生活」标签隐藏时的兜底入口。
     *
     * 只加入调用方实际接通的入口。
     */
    fun lifeSection(
        onOpenBath: (() -> Unit)?,
        onOpenCheckin: (() -> Unit)?,
        onOpenTasks: (() -> Unit)? = null,
    ): SettingsSectionUi? {
        if (onOpenBath == null && onOpenCheckin == null && onOpenTasks == null) return null
        val rows = buildList {
            if (onOpenTasks != null) {
                add(SettingsRowUi.Action(key = "life-tasks", title = "任务日程", onClick = onOpenTasks))
            }
            if (onOpenBath != null) {
                add(
                    SettingsRowUi.Action(
                        key = "life-bath",
                        title = "澡堂预约",
                        onClick = onOpenBath,
                    ),
                )
            }
            if (onOpenCheckin != null) {
                add(
                    SettingsRowUi.Action(
                        key = "life-checkin",
                        title = "智能查寝",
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
            keepAliveSection(state.notify, actions),
            signOutSection(state.account, actions),
        )

        SettingsPage.Appearance -> listOf(appearanceSection(state.appearance, actions))
        SettingsPage.Overview -> listOf(overviewSection(state.overview, actions))
        SettingsPage.Pages -> listOf(pagesSection(state.pages, actions))
        SettingsPage.Notify -> listOf(notifySection(state.notify, actions))
        SettingsPage.Refresh -> listOf(refreshSection(state.refresh, actions))
        SettingsPage.Dav -> listOf(davSection(state.dav, actions))
        SettingsPage.About -> listOf(aboutSection(state.update, state.autoUpdateCheck, state.versionName, actions))
        SettingsPage.Diagnostic -> listOf(diagnosticSection(state.diagnostic, nowMillis, actions))
    }.let { sections ->
        // 只有一个分组、组头又和页面标题一模一样时，组头是重复的：页面标题已经说过了
        if (sections.size == 1) {
            sections.map { if (it.header == page.label) it.copy(header = null) else it }
        } else {
            sections
        }
    }

    /** 首页入口的右侧值：只在有必要时给一句结论，标题够说明问题的不再补字。 */
    private fun pageValue(page: SettingsPage, state: SettingsUiState): String? = when (page) {
        SettingsPage.Account -> null

        SettingsPage.Appearance -> state.appearance.themeMode.label

        SettingsPage.Overview ->
            if (state.overview == OverviewLayout.Default) "默认" else "${state.overview.visible.size} 张在显示"

        SettingsPage.Pages ->
            if (state.pages == PageLayout.Default) "全部显示" else "${state.pages.visible.size} 个页面"

        // 以下页面不再写右侧小字：状态已经由页面内的行或状态点表达
        SettingsPage.Notify, SettingsPage.Refresh, SettingsPage.Dav,
        SettingsPage.About, SettingsPage.Diagnostic -> null    }

    /**
     * 首页账户入口的三个状态点：教务、统一身份、WebDAV。
     *
     * 三种颜色只表达三件事：正常、失效、没有。详细原因留在账户页里，
     * 首页不靠一行会被截断的小字来解释。
     */
    private fun accountDots(state: SettingsUiState): List<StatusDot> = listOf(
        when {
            state.account.eduLoggedIn -> StatusDot.Ok
            state.account.expired -> StatusDot.Expired
            else -> StatusDot.Missing
        },
        when {
            state.account.cardLoggedIn -> StatusDot.Ok
            state.account.cardExpired -> StatusDot.Expired
            else -> StatusDot.Missing
        },
        when {
            !state.dav.configured -> StatusDot.Missing
            state.dav.tested == false -> StatusDot.Expired
            else -> StatusDot.Ok
        },
    )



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
