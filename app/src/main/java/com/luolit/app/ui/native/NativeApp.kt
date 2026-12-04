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
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.rememberMochiTabScaffoldState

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
        NativeDestination.fromRoute(hint)?.let { tabState.select(it.ordinal) }
        onConsumeRouteHint()
    }

    MochiTabScaffold(
        items = items,
        state = tabState,
        modifier = modifier,
    ) { index ->
        when (NativeDestination.entries[index]) {
            NativeDestination.Overview -> OverviewScreen(
                state = overviewState,
                onRefresh = onOverviewRefresh,
                onJumpToWeek = onOverviewJumpToWeek,
                onOpenTarget = onOverviewOpenTarget,
            )

            NativeDestination.Schedule -> ScheduleScreen(
                state = scheduleState,
                onWeekSelected = onScheduleWeek,
                onBackToThisWeek = onScheduleBackToThisWeek,
                onRefresh = onScheduleRefresh,
            )

            NativeDestination.Exams -> ExamsScreen(
                state = examsState,
                onTermSelected = onExamTerm,
                onRefresh = onExamRefresh,
                onSave = onExamSave,
                onDelete = onExamDelete,
            )

            NativeDestination.Grades -> GradesScreen(
                state = gradesState,
                onQueryChange = onGradeQuery,
                onTermSelected = onGradeTerm,
                onRefresh = onGradeRefresh,
                onLogin = onGradeLogin,
            )

            NativeDestination.Settings -> NativeMigrationPlaceholder(
                title = "设置",
                description = "账户、WebDAV、外观、通知、诊断与关于页面会分批接入。",
                features = SettingsFeatures,
            )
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

private enum class NativeDestination(
    val label: String,
    val icon: String,
) {
    Overview("概览", LitIcons.Overview),
    Schedule("课表", LitIcons.Schedule),
    Exams("考试", LitIcons.Exams),
    Grades("成绩", LitIcons.Grades),
    Settings("设置", LitIcons.Settings),
    ;

    companion object {
        fun fromRoute(route: String?): NativeDestination? = when (route?.trim()?.lowercase()) {
            "overview" -> Overview
            "week", "schedule" -> Schedule
            "exam", "exams" -> Exams
            "grades", "grade" -> Grades
            "settings", "setting" -> Settings
            else -> null
        }
    }
}
