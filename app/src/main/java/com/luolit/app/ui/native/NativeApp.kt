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
    gradesState: GradesUiState,
    examsState: ExamsUiState,
    scheduleState: ScheduleUiState,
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

    LaunchedEffect(state.routeHint) {
        NativeDestination.fromRoute(state.routeHint)?.let { tabState.select(it.ordinal) }
    }

    MochiTabScaffold(
        items = items,
        state = tabState,
        modifier = modifier,
    ) { index ->
        when (NativeDestination.entries[index]) {
            NativeDestination.Overview -> NativeMigrationPlaceholder(
                title = "概览",
                description = "课程状态、校园卡、电费、洗浴、查寝与考试信息会在这里汇总。",
                features = OverviewFeatures,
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

private val OverviewFeatures = listOf(
    PlannedFeature("megaphone", "校园通知"),
    PlannedFeature("id-card", "校园卡余额"),
    PlannedFeature("flash", "宿舍电费"),
    PlannedFeature("water", "洗浴记录"),
    PlannedFeature("bed", "查寝情况"),
)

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
