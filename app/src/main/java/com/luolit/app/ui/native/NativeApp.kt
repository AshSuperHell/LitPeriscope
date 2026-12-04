package com.luolit.app.ui.native

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.feature.exams.ExamDraft
import com.luolit.app.feature.exams.ExamsScreen
import com.luolit.app.feature.exams.ExamsUiState
import com.luolit.app.feature.grades.GradesScreen
import com.luolit.app.feature.grades.GradesUiState
import com.luolit.app.feature.overview.OverviewScreen
import com.luolit.app.feature.overview.OverviewTarget
import com.luolit.app.feature.overview.OverviewUiState
import com.luolit.app.feature.schedule.ScheduleScreen
import com.luolit.app.feature.schedule.ScheduleUiState
import com.luolit.app.ui.UiState
import kotlinx.collections.immutable.toPersistentList
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.navigation.rememberMochiTabScaffoldState

/** 指向设置页的路由名。通知、桌面小组件、旧界面都用这几个字符串跳进来。 */
private val SettingsRoutes = setOf("settings", "setting")

/** 导航栈的根路由：标签栏那一页。名字只在本文件里有意义。 */
private const val TabsRoute = "tabs"

/** 设置页在导航栈里的路由。 */
private const val SettingsRoute = "settings"

/** 新原生应用的一级导航。页面逐个迁移期间，未完成的目的地显示明确的占位态。 */
@Composable
fun NativeApp(
    state: UiState,
    overviewState: OverviewUiState,
    gradesState: GradesUiState,
    examsState: ExamsUiState,
    scheduleState: ScheduleUiState,
    onOverviewRefresh: () -> Unit,
    onOverviewJumpToWeek: (Int) -> Unit,
    onOverviewOpenTarget: (OverviewTarget) -> Unit,
    onOverviewOpenSettings: () -> Unit,
    onConsumeRouteHint: () -> Unit,
    onGradeQuery: (String) -> Unit,
    onGradeTerm: (String) -> Unit,
    onGradeRefresh: () -> Unit,
    onGradeLogin: () -> Unit,
    onExamTerm: (String) -> Unit,
    onExamRefresh: () -> Unit,
    onExamSave: (ExamDraft) -> Unit,
    onExamDelete: (String) -> Unit,
    onScheduleWeek: (Int) -> Unit,
    onScheduleBackToThisWeek: () -> Unit,
    onScheduleRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val initial = NativeDestination.fromRoute(state.routeHint)?.ordinal ?: 0
    val tabState = rememberMochiTabScaffoldState(initial)
    // 导航栈：根是标签页，设置是推入的一页。rememberMochiNavigator 自带 saveable，
    // 转屏和进程回收后栈还在。
    val nav = rememberMochiNavigator(TabsRoute)
    val items = remember {
        NativeDestination.entries.map { destination ->
            MochiTabItem(
                label = destination.label,
                // iOS 的习惯：未选中描边，选中换成实心
                selectedIcon = { tint ->
                    LitIcon(
                        name = destination.icon,
                        tint = tint,
                        size = TabIconSize,
                        filled = true,
                        contentDescription = destination.label,
                    )
                },
                icon = { tint ->
                    LitIcon(
                        name = destination.icon,
                        tint = tint,
                        size = TabIconSize,
                        contentDescription = destination.label,
                    )
                },
            )
        }.toPersistentList()
    }

    // 外部的跳转意图（概览卡片、通知、桌面小组件）都走这一个入口。
    //
    // 跳完立刻把 hint 清掉，否则连点同一张卡第二次没有效果：hint 值没变，
    // LaunchedEffect 的 key 不变就不会重启。清空之后 routeHint 从 null → 值
    // 是一次真实变化，第二次点击照样能触发。
    LaunchedEffect(state.routeHint) {
        val hint = state.routeHint ?: return@LaunchedEffect
        // 设置是推入页，不影响标签选中；其余 hint 都是标签路由
        if (hint.trim().lowercase() in SettingsRoutes) {
            // 已经在设置页就别叠第二层：通知连点时不该出现两层设置
            if (nav.current != SettingsRoute) nav.push(SettingsRoute)
        } else {
            // 从设置页按通知跳回某个标签：先退回标签根页，否则标签切换被设置页盖着看不见
            if (nav.current == SettingsRoute) nav.pop()
            NativeDestination.fromRoute(hint)?.let { tabState.select(it.ordinal) }
        }
        onConsumeRouteHint()
    }

    // 设置页由导航栈推入，不跟标签栏挤在一起。
    //
    // 用 MochiNavHost 而不是自己叠一层 Box：预测性返回（Android 13+ 的
    // OnBackInvokedCallback 进度式预览）和右滑返回都是它内建的 —— 推入页会
    // 跟手缩小、圆角形状与来源页配对，松手才决定退不退。手写的 BackHandler
    // 只能做到「按下即返回」，中间那段跟手过程完全没有，用起来是两回事。
    MochiNavHost(
        navigator = nav,
        modifier = modifier,
        predictiveBack = true,
    ) { route ->
        when (route) {
            SettingsRoute -> SettingsScreen()
            else -> MochiTabScaffold(
                items = items,
                state = tabState,
            ) { index ->
                when (NativeDestination.entries[index]) {
                    NativeDestination.Overview -> OverviewScreen(
                        state = overviewState,
                        onRefresh = onOverviewRefresh,
                        onJumpToWeek = onOverviewJumpToWeek,
                        onOpenTarget = onOverviewOpenTarget,
                        onOpenSettings = { nav.push(SettingsRoute) },
                    )

                    NativeDestination.Schedule -> ScheduleScreen(
                        state = scheduleState,
                        onWeekSelected = onScheduleWeek,
                        onBackToThisWeek = onScheduleBackToThisWeek,
                        onRefresh = onScheduleRefresh,
                        onOpenSettings = { nav.push(SettingsRoute) },
                    )

                    NativeDestination.Exams -> ExamsScreen(
                        state = examsState,
                        onTermSelected = onExamTerm,
                        onRefresh = onExamRefresh,
                        onSave = onExamSave,
                        onDelete = onExamDelete,
                        onOpenSettings = { nav.push(SettingsRoute) },
                    )

                    NativeDestination.Grades -> GradesScreen(
                        state = gradesState,
                        onQueryChange = onGradeQuery,
                        onTermSelected = onGradeTerm,
                        onRefresh = onGradeRefresh,
                        onLogin = onGradeLogin,
                        onOpenSettings = { nav.push(SettingsRoute) },
                    )
                }
            }
        }
    }
}

private val SettingsFeatures = listOf(
    PlannedFeature("person-circle", "账号与登录状态"),
    PlannedFeature("cloud-upload", "WebDAV 备份"),
    PlannedFeature("color-palette", "外观与字号"),
    PlannedFeature("notifications", "通知与提醒"),
    PlannedFeature("bug", "诊断日志"),
    PlannedFeature("information-circle", "关于与开源许可"),
)

/** 标签图标 22dp：和 17sp 正文旁的符号框一样大（Mochi 的 iOS 尺寸） */
private val TabIconSize = 22.dp

/**
 * 底部标签栏的四个目的地。
 *
 * **设置不在其中**：它由概览页右上角的按钮推入（见 [SettingsScreen]）。理由有两条：
 *  - 刷新已经只有下拉一个入口，右上角那个刷新按钮就成了重复项；
 *  - 设置是低频页，占一个常驻标签位不划算 —— 四个标签每个都能更宽、更好点。
 *
 * 下标即标签位置，`ordinal` 被用来 `select()`，所以**顺序就是显示顺序**，不能随便插。
 */
private enum class NativeDestination(
    val label: String,
    val icon: String,
) {
    Overview("概览", LitIcons.Overview),
    Schedule("课表", LitIcons.Schedule),
    Exams("考试", LitIcons.Exams),
    Grades("成绩", LitIcons.Grades),
    ;

    companion object {
        fun fromRoute(route: String?): NativeDestination? = when (route?.trim()?.lowercase()) {
            "overview" -> Overview
            "week", "schedule" -> Schedule
            "exam", "exams" -> Exams
            "grades", "grade" -> Grades
            else -> null
        }
    }
}

/**
 * 设置页（M6 之前仍是占位）。
 *
 * 是导航栈里的**推入页**，所以自己带返回按钮。返回按钮不接外部回调：
 * `MochiBackButton` 默认就退 `MochiNavigator` 的上一页，退不了再交给系统的
 * `OnBackPressedDispatcher`。这样页面自己不知道「我是被谁打开的」，
 * 从概览按钮进来、从通知进来、从桌面小组件进来，返回行为都一样。
 */
@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    MochiLazyCompactTitleScaffold(
        title = "设置",
        modifier = modifier,
        navigationIcon = { MochiBackButton() },
    ) {
        // 复用占位内容但不复用它的脚手架：这里已经有带返回按钮的标题栏了，
        // 再套一层会叠出两个「设置」。
        migrationPlaceholderItems(
            description = "账户、WebDAV、外观、通知、诊断与关于页面会分批接入。",
            features = SettingsFeatures,
        )
    }
}
