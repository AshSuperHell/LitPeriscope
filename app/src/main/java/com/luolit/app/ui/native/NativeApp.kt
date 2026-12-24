package com.luolit.app.ui.native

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
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.feature.bath.BathActions
import com.luolit.app.feature.bath.BathScreen
import com.luolit.app.feature.bath.BathUiState
import com.luolit.app.feature.campus.CampusScreen
import com.luolit.app.feature.charger.ChargerActions
import com.luolit.app.feature.charger.ChargerDetailScreen
import com.luolit.app.feature.charger.ChargerDetailUiState
import com.luolit.app.feature.charger.ChargerListUiState
import com.luolit.app.feature.charger.ChargerScreen
import com.luolit.app.feature.checkin.CheckinActions
import com.luolit.app.feature.checkin.CheckinScreen
import com.luolit.app.feature.checkin.CheckinUiState
import com.luolit.app.feature.exams.AcademicSection
import com.luolit.app.feature.exams.ExamDraft
import com.luolit.app.feature.exams.ExamsScreen
import com.luolit.app.feature.exams.ExamsUiState
import com.luolit.app.feature.exams.HomeworkUiState
import com.luolit.app.feature.grades.GradesScreen
import com.luolit.app.feature.grades.GradesUiState
import com.luolit.app.feature.overview.OverviewScreen
import com.luolit.app.feature.overview.OverviewTarget
import com.luolit.app.feature.overview.OverviewUiState
import com.luolit.app.feature.schedule.ScheduleScreen
import com.luolit.app.feature.schedule.ScheduleUiState
import com.luolit.app.feature.schedule.ScheduleViewMode
import com.luolit.app.feature.settings.SettingsActions
import com.luolit.app.feature.settings.SettingsHomeScreen
import com.luolit.app.feature.settings.SettingsPage
import com.luolit.app.feature.settings.SettingsPageScreen
import com.luolit.app.feature.settings.SettingsUiState
import com.luolit.app.feature.settings.UpdateDialogHost
import com.luolit.app.model.NavPage
import com.luolit.app.model.RechargeTarget
import com.luolit.app.ui.UiState
import kotlinx.collections.immutable.toPersistentList
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiScreenCorners
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.navigation.rememberMochiTabScaffoldState
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme

/** 导航栈的根路由：标签栏那一页。名字只在本文件里有意义。 */
private const val TabsRoute = "tabs"

/** 设置页在导航栈里的路由。 */
private const val SettingsRoute = "settings"

/** 用水服务页的路由（推入页）。 */
private const val BathRoute = "bath"

/** 查寝打卡页的路由（推入页）。 */
private const val CheckinRoute = "checkin"

/** 充电桩列表页与详情页的路由（推入页）。 */
private const val ChargersRoute = "chargers"
private const val ChargerDetailPrefix = "charger/"

private fun chargerRoute(id: Long): String = ChargerDetailPrefix + id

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
 * 这个路由是不是「压标签页上面的一层」。
 *
 * 设置与澡堂、查寝都是推入页：它们共用同一条栈、共用同一套退栈规则。
 * 曾经只有设置算推入页，判断写成 `isInSettings()`；再加两个页面时如果照抄
 * 那个写法，会出现「从澡堂点通知回课表」时澡堂页还压在栈里、返回键退不干净的怪事。
 */
private fun String.isPushedPage(): Boolean =
    isInSettings() || this == BathRoute || this == CheckinRoute ||
        this == ChargersRoute || startsWith(ChargerDetailPrefix)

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

/** 标签页的图标。图标是画法，属于外壳；[NavPage] 只负责 key / 文案 / 顺序。 */
private fun NavPage.icon(): String = when (this) {
    NavPage.Overview -> LitIcons.Overview
    NavPage.Schedule -> LitIcons.Schedule
    NavPage.Exams -> LitIcons.Exams
    NavPage.Grades -> LitIcons.Grades
    NavPage.Campus -> LitIcons.Campus
}

/** 新原生应用的一级导航。页面逐个迁移期间，未完成的目的地显示明确的占位态。 */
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
    /** 外部跳转落到了一个被用户关掉的页面时，把它重新打开（否则点了没反应）。 */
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
    // 标签栏显示哪几页由偏好决定（设置 → 页面设置）。概览与课表恒在其中。
    val pages = state.pages.visible

    // 选中的是**页面**而不是下标：页面列表会随设置变化，存下标会在关掉一页之后
    // 悄悄跳到邻居页上去。存枚举名则跨重建、跨列表变化都稳定。
    var currentPage by rememberSaveable {
        mutableStateOf(NavPage.fromRoute(state.routeHint) ?: NavPage.Overview)
    }
    var academicSection by rememberSaveable {
        mutableStateOf(AcademicSection.fromRoute(state.routeHint) ?: AcademicSection.Homework)
    }
    // 当前页可能被用户关掉（或外部跳转还没来得及把它打开）：**在组合里**算一个
    // 兜底页，而不是等 `LaunchedEffect` 事后改。否则中间那一帧会拿 -1 当选中下标，
    // 标签栏高亮跳到第一页再跳回来，肉眼可见地闪一下。
    val effectivePage = if (currentPage in pages) currentPage else pages.firstOrNull() ?: NavPage.Overview
    // 被关掉的当前页要真的退下去（否则用户重新打开它时会被莫名扔回去）。
    // `routeHint` 非空时先不动 —— 那条意图马上会把它重新打开。
    LaunchedEffect(pages, currentPage, state.routeHint) {
        if (currentPage !in pages && state.routeHint == null) currentPage = effectivePage
    }

    val currentIndex = pages.indexOf(effectivePage).coerceAtLeast(0)
    val tabState = rememberMochiTabScaffoldState(currentIndex)
    // 列表顺序变了才把下标对回当前页，避免标签栏高亮错位。
    LaunchedEffect(pages, effectivePage) {
        val target = pages.indexOf(effectivePage)
        if (target >= 0 && tabState.selectedIndex != target) tabState.select(target)
    }

    // 导航栈：根是标签页，设置是推入的一页。rememberMochiNavigator 自带 saveable，
    // 转屏和进程回收后栈还在。
    val nav = rememberMochiNavigator(TabsRoute)
    val items = remember(pages) {
        pages.map { page ->
            MochiTabItem(
                label = page.label,
                // iOS 的习惯：未选中描边，选中换成实心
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

    // 外部的跳转意图（概览卡片、通知、桌面小组件）都走这一个入口。
    //
    // 跳完立刻把 hint 清掉，否则连点同一张卡第二次没有效果：hint 值没变，
    // LaunchedEffect 的 key 不变就不会重启。清空之后 routeHint 从 null → 值
    // 是一次真实变化，第二次点击照样能触发。
    LaunchedEffect(state.routeHint) {
        val raw = state.routeHint ?: return@LaunchedEffect
        val hint = normalizeHint(raw)
        // 设置 / 澡堂 / 查寝都是推入页，不影响标签选中；其余 hint 都是标签路由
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
        } else if (hint == BathRoute || hint == CheckinRoute || hint == ChargersRoute ||
            hint.startsWith(ChargerDetailPrefix)
        ) {
            // 澡堂 / 查寝 / 充电桩：单层推入页。栈里已经有别的推入页就先退干净 ——
            // 从澡堂点通知跳查寝，栈里留着澡堂页会让返回键退不干净。
            if (nav.current != hint) {
                while (nav.current.isPushedPage() && nav.pop()) {
                    // 退到标签页为止
                }
                nav.push(hint)
            }
        } else {
            // 从推入页按通知跳回某个标签：把上面那层全部退干净。
            // 只 pop 一次不够 —— 用户可能在设置二级分组页，退一页还是设置。
            while (nav.current.isPushedPage() && nav.pop()) {
                // 一直退到标签页为止
            }
            NavPage.fromRoute(hint)?.let { page ->
                // 目标页被用户关掉了：重新打开它。关掉只代表「不想在标签栏看到」，
                // 不代表「永远不去」，而通知 / 小组件是用户自己点的。
                if (page !in pages) onShowPage(page)
                AcademicSection.fromRoute(hint)?.let { academicSection = it }
                currentPage = page
            }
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
        // 转场圆角关掉：这是这台机器上推入动画卡顿的**主因**。
        //
        // 开着时（`null` = 用屏幕物理圆角）每帧要走一遍 `clipPath` +
        // `occluderMask.clearOutside` 的整屏 EvenOdd DstOut 清除 + `saveLayer`，
        // 1440×3200 上 GPU 提交 p50 8.8ms、p90 16.7ms，实测进入设置页的动画
        // p50 21~28ms、janky 3~10%。
        //
        // 关掉之后同一条动画 p50 11~12ms、janky 0.5%。**静态页面外观完全不变**，
        // 差别只在转场那 300ms 里页面边缘是直角而不是圆角 —— 而且默认
        // `underScale = 1f`（下层页不缩放），正常推入/返回时边缘本来就在屏幕外。
        //
        // 如果以后 Mochi 优化了这条遮罩路径，把这一行删掉即可恢复圆角。
        corners = MochiScreenCorners.None,
        // 关掉最外层整窗 backdrop 叠录：开启液态玻璃时，默认 windowGlass=true 会让
        // MochiNavHost 每帧再录一整屏（和内层 MochiTabScaffold、MochiTitleScaffold 叠成
        // 三层全屏离屏录制）。关掉后从页面打开的下拉菜单 / 弹窗会自动回退到页面已录好的
        // backdrop（见 MochiBackdrop.overlayBackdropSource），效果不丢且少一层整屏录制。
        windowGlass = false,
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
                // 进页面刷一次。
                //
                // `BathController` 的初始状态只有磁盘上的默认浴室码，`bathrooms` 是空的
                // —— 不刷的话这一页永远是「还没读到浴室开放情况」。同理查寝那边
                // 不刷就永远显示「还没读到状态」。
                //
                // 只在离开时停、不在重组时重复：key 是 Unit，一页只跑一次。
                LaunchedEffect(Unit) { bathActions.refresh() }
                BathScreen(
                    state = bathState,
                    actions = bathActions,
                )
            }

            route == CheckinRoute -> {
                LaunchedEffect(Unit) { checkinActions.refresh() }
                CheckinScreen(
                    state = checkinState,
                    actions = checkinActions,
                )
            }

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
                // 2.3.2 平板是底部标签栏；0.5.10 默认 600dp 以上会切成左侧导航栏，
                // 显式关掉以保持原来的平板布局。
                adaptiveNavigation = false,
                state = tabState,
                onSelect = { index -> pages.getOrNull(index)?.let { currentPage = it } },
            ) { index ->
                // 外层 MochiTabScaffold 已经持有完整的液态玻璃（底部悬浮标签栏 + 按压玻璃泡透镜），
                // 并把整页录成 backdrop 供下拉菜单 / 弹窗 / 弹层取样。
                // 内层标签页若再开启 control 玻璃，每个 MochiLazyLargeTitleScaffold 会重复叠录
                // 第二层全屏 barBackdrop + fadeLayer + 顶栏按钮 4-pass AGSL，真机实测会把四页的
                // Sync 耗时统一从 0.3ms 拖到 4.0ms（总帧耗 10.6ms，跌破 120Hz 8.3ms 预算）。
                // 这里只关掉内层重复的 bar/control 玻璃，保留底部玻璃栏和所有浮层玻璃。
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
                            // 澡堂和查寝的行尾是「用水码 / 今日签到状态」这类会过期的值。
                            // 进页面刷一次，免得用户看到昨天那条「已签到」——两个 Controller 的
                            // 初始状态都是空的，不刷就永远停在「还没读到」。
                            LaunchedEffect(Unit) {
                                bathActions.refresh()
                                checkinActions.refresh()
                            }
                            CampusScreen(
                                bathState = bathState,
                                checkinState = checkinState,
                                onOpenBath = { nav.push(BathRoute) },
                                onOpenCheckin = { nav.push(CheckinRoute) },
                                onOpenChargers = { nav.push(ChargersRoute) },
                                onOpenSettings = { nav.push(SettingsRoute) },
                                onRefresh = {
                                    bathActions.refresh()
                                    checkinActions.refresh()
                                },
                            )
                        }

                        null -> Unit
                    }
                }
            }
        }
    }

    // 应用内更新：确认 → 下载 → 安装。同样挂在外壳，避免自动检查完成后看不到弹层。
    UpdateDialogHost(update = settingsState.update, actions = settingsActions)
}

/** 标签图标 22dp：和 17sp 正文旁的符号框一样大（Mochi 的 iOS 尺寸） */
private val TabIconSize = 22.dp
