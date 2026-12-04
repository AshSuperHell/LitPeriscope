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
import com.luolit.app.feature.settings.SettingsActions
import com.luolit.app.feature.settings.SettingsHomeScreen
import com.luolit.app.feature.settings.SettingsPage
import com.luolit.app.feature.settings.SettingsPageScreen
import com.luolit.app.feature.settings.SettingsUiState
import com.luolit.app.feature.schedule.ScheduleUiState
import com.luolit.app.ui.UiState
import kotlinx.collections.immutable.toPersistentList
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.navigation.rememberMochiTabScaffoldState

/** 导航栈的根路由：标签栏那一页。名字只在本文件里有意义。 */
private const val TabsRoute = "tabs"

/** 设置页在导航栈里的路由。 */
private const val SettingsRoute = "settings"

/**
 * 设置分组页的路由前缀。
 *
 * 每个分组是导航栈里独立的一页（`setting/account` 这样），而不是设置页内部的一个
 * `when` 分支 —— 这样预测性返回、右滑手势、返回键对二级页一样有效，
 * 不需要在设置页里再写一套 `BackHandler`。
 */
private const val SettingsPagePrefix = "setting/"

private fun settingsPageRoute(page: SettingsPage): String = SettingsPagePrefix + page.key

/**
 * 当前路由是否在设置里（首页或任一分组页）。
 *
 * 设置现在有两层，判断「要不要再推一层设置」和「要不要退干净」都不能只比
 * `== SettingsRoute`，否则停在分组页时会叠出两层设置页、或者只退一页还留在设置里。
 */
private fun String.isInSettings(): Boolean =
    this == SettingsRoute || startsWith(SettingsPagePrefix)

/**
 * 把外面传进来的 hint 归一成栈里真实存在的路由。
 *
 * 三个来源的写法不一致：通知和小组件用 `"settings"`，老版本还有 `"setting"`，
 * 概览余额卡直接给 `"setting/account"`。不归一的话前面那个旧的 `"setting"`
 * 会被当成标签路由，静默跳不动 —— 这正是上一版「点了没反应也不报错」的老毛病。
 */
private fun normalizeHint(hint: String): String = when (val raw = hint.trim().lowercase()) {
    "setting", "settings" -> SettingsRoute
    else -> raw
}

/** 新原生应用的一级导航。页面逐个迁移期间，未完成的目的地显示明确的占位态。 */
@Composable
fun NativeApp(
    state: UiState,
    overviewState: OverviewUiState,
    gradesState: GradesUiState,
    examsState: ExamsUiState,
    scheduleState: ScheduleUiState,
    settingsState: SettingsUiState,
    settingsActions: SettingsActions,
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
        val raw = state.routeHint ?: return@LaunchedEffect
        val hint = normalizeHint(raw)
        // 设置是推入页，不影响标签选中；其余 hint 都是标签路由
        if (hint.isInSettings()) {
            // 具体到某个分组页（概览余额卡给的就是 "setting/account"）：直接落到那一页，
            // 而不是先推设置首页再让用户自己找。栈里已经是它就不重复推。
            if (nav.current != hint) {
                // 已经在设置里（可能是首页或别的分组页）时，push 会在上面叠一层。
                // 先退干净再推，保证「点余额卡 → 落地账户页」是一条线性栈。
                while (nav.current.isInSettings() && nav.pop()) {
                    // 退到标签页为止
                }
                if (hint != SettingsRoute) nav.push(SettingsRoute)
                nav.push(hint)
            }
        } else {
            // 从设置页按通知跳回某个标签：把设置整条栈退干净。
            // 只 pop 一次不够 —— 用户可能在二级分组页，退一页还是设置。
            while (nav.current.isInSettings() && nav.pop()) {
                // 一直退到标签页为止
            }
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
        when {
            // 分组页优先匹配：它是 "setting/xxx"，也是以 "setting" 开头的
            route.startsWith(SettingsPagePrefix) -> {
                val page = SettingsPage.of(route.removePrefix(SettingsPagePrefix))
                if (page != null) {
                    SettingsPageScreen(
                        page = page,
                        state = settingsState,
                        actions = settingsActions,
                    )
                } else {
                    // 路由拼错了就退回设置首页，别留一屏空白
                    SettingsHomeScreen(
                        state = settingsState,
                        onOpenPage = { nav.push(settingsPageRoute(it)) },
                    )
                }
            }

            route == SettingsRoute -> SettingsHomeScreen(
                state = settingsState,
                onOpenPage = { nav.push(settingsPageRoute(it)) },
            )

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
