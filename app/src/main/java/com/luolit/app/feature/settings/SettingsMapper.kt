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

//不是画错，是说错话（「已登录」掩盖统一身份已过期、开关开着但系统不让发通知），这类判断必须可测。
object SettingsMapper {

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
            if (!state.pages.isVisible(NavPage.Campus)) {
                lifeSection(onOpenBath, onOpenCheckin)
            } else {
                null
            },
        )
    }

    fun lifeSection(
        onOpenBath: (() -> Unit)?,
        onOpenCheckin: (() -> Unit)?,
    ): SettingsSectionUi? {
        if (onOpenBath == null && onOpenCheckin == null) return null
        val rows = buildList {
            if (onOpenBath != null) {
                add(
                    SettingsRowUi.Action(
                        key = "life-bath",
                        title = "用水服务",
                        onClick = onOpenBath,
                    ),
                )
            }
            if (onOpenCheckin != null) {
                add(
                    SettingsRowUi.Action(
                        key = "life-checkin",
                        title = "签到与查寝",
                        onClick = onOpenCheckin,
                    ),
                )
            }
        }
        return SettingsSectionUi(key = "life", header = "校园生活", rows = rows)
    }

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
        if (sections.size == 1) {
            sections.map { if (it.header == page.label) it.copy(header = null) else it }
        } else {
            sections
        }
    }

    private fun pageValue(page: SettingsPage, state: SettingsUiState): String? = when (page) {
        SettingsPage.Account -> null

        SettingsPage.Appearance -> state.appearance.themeMode.label

        SettingsPage.Overview ->
            if (state.overview == OverviewLayout.Default) "默认" else "${state.overview.visible.size} 张在显示"

        SettingsPage.Pages ->
            if (state.pages == PageLayout.Default) "全部显示" else "${state.pages.visible.size} 个页面"

        SettingsPage.Notify, SettingsPage.Refresh, SettingsPage.Dav,
        SettingsPage.About, SettingsPage.Diagnostic -> null    }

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




    private val TIME_FMT = DateTimeFormatter.ofPattern("H:mm")
    private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("M月d日 H:mm")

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

    fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
