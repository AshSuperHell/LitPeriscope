package com.openlit.litkoi.ui.native

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.openlit.litkoi.core.designsystem.icon.LitIcon
import com.openlit.litkoi.core.designsystem.icon.LitIcons
import com.openlit.litkoi.feature.attendance.AttendanceActions
import com.openlit.litkoi.feature.attendance.AttendanceUiState
import com.openlit.litkoi.feature.bath.BathActions
import com.openlit.litkoi.feature.bath.BathScreen
import com.openlit.litkoi.feature.bath.BathUiState
import com.openlit.litkoi.feature.calendar.SchoolCalendarScreen
import com.openlit.litkoi.feature.campus.CampusScreen
import com.openlit.litkoi.feature.charger.ChargerActions
import com.openlit.litkoi.feature.charger.ChargerDetailScreen
import com.openlit.litkoi.feature.charger.ChargerDetailUiState
import com.openlit.litkoi.feature.charger.ChargerListUiState
import com.openlit.litkoi.feature.charger.ChargerScreen
import com.openlit.litkoi.feature.checkin.CheckinActions
import com.openlit.litkoi.feature.checkin.CheckinScreen
import com.openlit.litkoi.feature.checkin.CheckinUiState
import com.openlit.litkoi.feature.exams.AcademicSection
import com.openlit.litkoi.feature.exams.ExamDraft
import com.openlit.litkoi.feature.exams.ExamsScreen
import com.openlit.litkoi.feature.exams.ExamsUiState
import com.openlit.litkoi.feature.exams.HomeworkUiState
import com.openlit.litkoi.feature.grades.GradesScreen
import com.openlit.litkoi.feature.grades.GradesUiState
import com.openlit.litkoi.feature.overview.OverviewScreen
import com.openlit.litkoi.feature.overview.OverviewTarget
import com.openlit.litkoi.feature.overview.OverviewUiState
import com.openlit.litkoi.feature.schedule.ScheduleScreen
import com.openlit.litkoi.feature.schedule.ScheduleUiState
import com.openlit.litkoi.feature.schedule.ScheduleViewMode
import com.openlit.litkoi.feature.settings.SettingsActions
import com.openlit.litkoi.feature.settings.SettingsHomeScreen
import com.openlit.litkoi.feature.settings.SettingsPage
import com.openlit.litkoi.feature.settings.SettingsPageScreen
import com.openlit.litkoi.feature.settings.SettingsUiState
import com.openlit.litkoi.feature.settings.UpdateDialogHost
import com.openlit.litkoi.model.NavPage
import com.openlit.litkoi.model.RechargeTarget
import com.openlit.litkoi.ui.UiState
import kotlinx.collections.immutable.toPersistentList
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiScreenCorners
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.navigation.rememberMochiTabScaffoldState
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme

private const val TabsRoute = "tabs"

private const val SettingsRoute = "settings"

private const val BathRoute = "bath"

private const val CheckinRoute = "checkin"

private const val ChargersRoute = "chargers"
private const val ChargerDetailPrefix = "charger/"

private const val SchoolCalendarRoute = "school-calendar"

private fun chargerRoute(id: Long): String = ChargerDetailPrefix + id

private const val SettingsPagePrefix = "setting/"

private fun settingsPageRoute(page: SettingsPage): String = SettingsPagePrefix + page.key

//设置有两层，进出要按 SettingsRoute 完整路径判断，不能只比相等，否则会叠层或退不干净。
private fun String.isInSettings(): Boolean =
    this == SettingsRoute || startsWith(SettingsPagePrefix)

private fun String.isPushedPage(): Boolean =
    isInSettings() || this == BathRoute || this == CheckinRoute ||
        this == ChargersRoute || startsWith(ChargerDetailPrefix) ||
        this == SchoolCalendarRoute

private fun normalizeHint(hint: String): String = when (val raw = hint.trim().lowercase()) {
    "setting", "settings" -> SettingsRoute
    "calendar", "school-calendar" -> SchoolCalendarRoute
    else -> raw
}

private fun NavPage.icon(): String = when (this) {
    NavPage.Overview -> LitIcons.Overview
    NavPage.Schedule -> LitIcons.Schedule
    NavPage.Exams -> LitIcons.Exams
    NavPage.Grades -> LitIcons.Grades
    NavPage.Campus -> LitIcons.Campus
}

@Composable
fun NativeApp(
    state: UiState,
    overviewState: OverviewUiState,
    gradesState: GradesUiState,
    examsState: ExamsUiState,
    homeworkState: HomeworkUiState = HomeworkUiState(),
    scheduleState: ScheduleUiState,
    settingsState: SettingsUiState,
    settingsActions: SettingsActions,
    bathState: BathUiState,
    bathActions: BathActions,
    checkinState: CheckinUiState,
    checkinActions: CheckinActions,
    attendanceState: AttendanceUiState,
    attendanceActions: AttendanceActions,
    chargerState: ChargerListUiState,
    chargerDetailState: ChargerDetailUiState,
    chargerActions: ChargerActions,
    onOverviewRefresh: () -> Unit,
    onOverviewJumpToWeek: (Int) -> Unit,
    onOverviewOpenTarget: (OverviewTarget) -> Unit,
    onOverviewOpenSettings: () -> Unit,
    onOverviewOpenRecharge: (RechargeTarget) -> Unit,
    onOverviewLoadCardTrades: (Int, Boolean) -> Unit = { _, _ -> },
    onOverviewLoadCardStatus: (Boolean) -> Unit = {},
    onConsumeRouteHint: () -> Unit,
    //外部跳转落到了一个被用户关掉的页面时，把它重新打开（否则点了没反应）。
    onShowPage: (NavPage) -> Unit,
    onGradeQuery: (String) -> Unit,
    onGradeTerm: (String) -> Unit,
    onGradeRefresh: () -> Unit,
    onGradeLogin: () -> Unit,
    onExamTerm: (String) -> Unit,
    onExamRefresh: () -> Unit,
    onExamSave: (ExamDraft) -> Unit,
    onExamDelete: (String) -> Unit,
    onLoadHomework: (Boolean) -> Unit = {},
    onIgnoreHomework: (String) -> Unit = {},
    onRestoreHomework: (String) -> Unit = {},
    onScheduleWeek: (Int) -> Unit,
    onScheduleViewMode: (ScheduleViewMode) -> Unit,
    onScheduleBackToThisWeek: () -> Unit,
    onScheduleRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pages = state.pages.visible

    var currentPage by rememberSaveable {
        mutableStateOf(NavPage.fromRoute(state.routeHint) ?: NavPage.Overview)
    }
    var academicSection by rememberSaveable {
        mutableStateOf(AcademicSection.fromRoute(state.routeHint) ?: AcademicSection.Homework)
    }
    //否则中间那一帧会拿 -1 当选中下标
    val effectivePage = if (currentPage in pages) currentPage else pages.firstOrNull() ?: NavPage.Overview
    //被关掉的当前页要真的退下去（否则用户重新打开它时会被莫名扔回去）。
    LaunchedEffect(pages, currentPage, state.routeHint) {
        if (currentPage !in pages && state.routeHint == null) currentPage = effectivePage
    }

    val currentIndex = pages.indexOf(effectivePage).coerceAtLeast(0)
    val tabState = rememberMochiTabScaffoldState(currentIndex)
    //列表顺序变了才把下标对回当前页，避免标签栏高亮错位。
    LaunchedEffect(pages, effectivePage) {
        val target = pages.indexOf(effectivePage)
        if (target >= 0 && tabState.selectedIndex != target) tabState.select(target)
    }

    val nav = rememberMochiNavigator(TabsRoute)
    val items = remember(pages) {
        pages.map { page ->
            MochiTabItem(
                label = page.label,
                selectedIcon = { tint ->
                    LitIcon(
                        name = page.icon(),
                        tint = tint,
                        size = TabIconSize,
                        filled = true,
                        contentDescription = page.label,
                    )
                },
                icon = { tint ->
                    LitIcon(
                        name = page.icon(),
                        tint = tint,
                        size = TabIconSize,
                        contentDescription = page.label,
                    )
                },
            )
        }.toPersistentList()
    }

    //跳完立刻把 hint 清掉，否则连点同一张卡第二次没有效果：hint 值没变
    LaunchedEffect(state.routeHint) {
        val raw = state.routeHint ?: return@LaunchedEffect
        val hint = normalizeHint(raw)
        if (hint.isInSettings()) {
            if (nav.current != hint) {
                //先退干净再推，保证「点余额卡，落地账户页」是一条线性栈。
                while (nav.current.isInSettings() && nav.pop()) {
                }
                if (hint != SettingsRoute) nav.push(SettingsRoute)
                nav.push(hint)
            }
        } else if (hint == BathRoute || hint == CheckinRoute || hint == ChargersRoute ||
            hint.startsWith(ChargerDetailPrefix) || hint == SchoolCalendarRoute
        ) {
            if (nav.current != hint) {
                while (nav.current.isPushedPage() && nav.pop()) {
                }
                nav.push(hint)
            }
        } else {
            while (nav.current.isPushedPage() && nav.pop()) {
            }
            NavPage.fromRoute(hint)?.let { page ->
                if (page !in pages) onShowPage(page)
                AcademicSection.fromRoute(hint)?.let { academicSection = it }
                currentPage = page
            }
        }
        onConsumeRouteHint()
    }

    //只能做到「按下即返回」，中间那段跟手过程完全没有，用起来是两回事。
    MochiNavHost(
        navigator = nav,
        modifier = modifier,
        predictiveBack = true,
        //转场圆角关掉：这是这台机器上推入动画卡顿的主因。
        corners = MochiScreenCorners.None,
        windowGlass = false,
    ) { route ->
        when {
            route.startsWith(SettingsPagePrefix) -> {
                val page = SettingsPage.of(route.removePrefix(SettingsPagePrefix))
                if (page != null) {
                    SettingsPageScreen(
                        page = page,
                        state = settingsState,
                        actions = settingsActions,
                    )
                } else {
                    SettingsHomeScreen(
                        state = settingsState,
                        onOpenPage = { nav.push(settingsPageRoute(it)) },
                        onOpenBath = { nav.push(BathRoute) },
                        onOpenCheckin = { nav.push(CheckinRoute) },
                    )
                }
            }

            route == SettingsRoute -> SettingsHomeScreen(
                state = settingsState,
                onOpenPage = { nav.push(settingsPageRoute(it)) },
                onOpenBath = { nav.push(BathRoute) },
                onOpenCheckin = { nav.push(CheckinRoute) },
            )

            route == BathRoute -> {
                LaunchedEffect(Unit) { bathActions.refresh() }
                BathScreen(
                    state = bathState,
                    actions = bathActions,
                    onOpenKeepAliveSettings = { nav.push(settingsPageRoute(SettingsPage.Account)) },
                )
            }

            route == CheckinRoute -> {
                LaunchedEffect(Unit) {
                    checkinActions.refresh()
                    attendanceActions.refresh()
                }
                CheckinScreen(
                    state = checkinState,
                    actions = checkinActions,
                    attendanceState = attendanceState,
                    attendanceActions = attendanceActions,
                )
            }

            route == SchoolCalendarRoute -> SchoolCalendarScreen()

            route == ChargersRoute -> {
                LaunchedEffect(Unit) { chargerActions.refreshIfStale() }
                ChargerScreen(
                    state = chargerState,
                    actions = chargerActions,
                    onOpenCharger = { id ->
                        nav.push(chargerRoute(id))
                    },
                )
            }

            route.startsWith(ChargerDetailPrefix) -> {
                val id = route.removePrefix(ChargerDetailPrefix).toLongOrNull()
                if (id != null) {
                    LaunchedEffect(id) {
                        chargerActions.openDetail(id)
                    }
                    ChargerDetailScreen(
                        state = chargerDetailState,
                        onRefresh = { chargerActions.refreshDetail(id) },
                    )
                } else {
                    ChargerDetailScreen(
                        state = ChargerDetailUiState(error = "充电桩编号无效"),
                        onRefresh = { nav.pop() },
                    )
                }
            }

            else -> MochiTabScaffold(
                items = items,
                adaptiveNavigation = false,
                state = tabState,
                onSelect = { index -> pages.getOrNull(index)?.let { currentPage = it } },
            ) { index ->
                val outerMaterials = MochiTheme.materials
                val tabContentMaterials = remember(outerMaterials) {
                    outerMaterials.copy(bar = null, control = null)
                }
                MochiMaterialsScope(tabContentMaterials) {
                    when (pages.getOrNull(index)) {
                        NavPage.Overview -> {
                            LaunchedEffect(Unit) { onLoadHomework(false) }
                            OverviewScreen(
                                state = overviewState,
                                onRefresh = onOverviewRefresh,
                                onJumpToWeek = onOverviewJumpToWeek,
                                onOpenTarget = onOverviewOpenTarget,
                                onOpenSettings = { nav.push(SettingsRoute) },
                                onOpenRecharge = onOverviewOpenRecharge,
                                onLoadCardTrades = onOverviewLoadCardTrades,
                                onLoadCardStatus = onOverviewLoadCardStatus,
                            )
                        }

                        NavPage.Schedule -> ScheduleScreen(
                            state = scheduleState,
                            onWeekSelected = onScheduleWeek,
                            onViewModeSelected = onScheduleViewMode,
                            onBackToThisWeek = onScheduleBackToThisWeek,
                            onRefresh = onScheduleRefresh,
                            onOpenSettings = { nav.push(SettingsRoute) },
                            isActive = effectivePage == NavPage.Schedule,
                            onOpenSchoolCalendar = { nav.push(SchoolCalendarRoute) },
                        )

                        NavPage.Exams -> ExamsScreen(
                            state = examsState,
                            homeworkState = homeworkState,
                            onTermSelected = onExamTerm,
                            onRefresh = onExamRefresh,
                            onSave = onExamSave,
                            onDelete = onExamDelete,
                            onLoadHomework = onLoadHomework,
                            onIgnoreHomework = onIgnoreHomework,
                            onRestoreHomework = onRestoreHomework,
                            onOpenSettings = { nav.push(SettingsRoute) },
                            selectedSection = academicSection,
                            onSelectSection = { academicSection = it },
                        )

                        NavPage.Grades -> GradesScreen(
                            state = gradesState,
                            onQueryChange = onGradeQuery,
                            onTermSelected = onGradeTerm,
                            onRefresh = onGradeRefresh,
                            onLogin = onGradeLogin,
                            onOpenSettings = { nav.push(SettingsRoute) },
                        )

                        NavPage.Campus -> {
                            LaunchedEffect(Unit) {
                                bathActions.refresh()
                                checkinActions.refresh()
                                attendanceActions.refresh()
                            }
                            CampusScreen(
                                bathState = bathState,
                                checkinState = checkinState,
                                attendanceState = attendanceState,
                                onOpenBath = { nav.push(BathRoute) },
                                onOpenCheckin = { nav.push(CheckinRoute) },
                                onOpenChargers = { nav.push(ChargersRoute) },
                                onOpenSchoolCalendar = { nav.push(SchoolCalendarRoute) },
                                onOpenSettings = { nav.push(SettingsRoute) },
                                onRefresh = {
                                    bathActions.refresh()
                                    checkinActions.refresh()
                                    attendanceActions.refresh()
                                },
                            )
                        }

                        null -> Unit
                    }
                }
            }
        }
    }

    //同样挂在外壳，避免自动检查完成后看不到弹层。
    UpdateDialogHost(update = settingsState.update, actions = settingsActions)
}

private val TabIconSize = 22.dp
