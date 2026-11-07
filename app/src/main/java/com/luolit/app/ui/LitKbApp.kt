package com.luolit.app.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveable
import com.journeyapps.barcodescanner.ScanContract
import com.luolit.app.login.LoginActivity
import com.luolit.app.scan.buildScanOptions
import kotlinx.coroutines.delay
import java.time.LocalDate

private data class NavItem(val route: Route, val icon: ImageVector)

private val navItems = listOf(
    NavItem(Route.Overview, Icons.Filled.Dashboard),
    NavItem(Route.Week, Icons.Filled.DateRange),
    NavItem(Route.Exam, Icons.Filled.EventNote),
    NavItem(Route.Grades, Icons.Filled.BarChart),
    NavItem(Route.Settings, Icons.Filled.Settings),
)

@Composable
fun LitKbApp(state: UiState, vm: TaskViewModel) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val cookie = if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra(LoginActivity.RESULT_COOKIE)
        } else {
            null
        }
        vm.onLoginResult(cookie)
    }

    val startLogin: () -> Unit = {
        loginLauncher.launch(Intent(context, LoginActivity::class.java))
    }

    // ZXing 扫码：CaptureActivity 自己处理相机权限，回传扫到的文本
    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        vm.onScanResult(result.contents)
    }
    val startScan: () -> Unit = {
        vm.setScanning(true)
        runCatching { scanLauncher.launch(buildScanOptions()) }
            .onFailure { vm.onScanResult(null) }
    }

    LaunchedEffect(state.toast) {
        val message = state.toast ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        delay(600)
        vm.consumeToast()
    }

    LitKbTheme(theme = state.theme, fontScale = state.fontScale) {
        val configuration = LocalConfiguration.current
        val portrait = configuration.screenHeightDp >= configuration.screenWidthDp
        val wide = configuration.screenWidthDp >= 620
        val gridLayout = wide && !portrait

        if (portrait) {
            // 手机 / 竖屏平板：底部标签栏
            //
            // 布局分三层，各管一段安全区，避免互相打架：
            //   Scaffold 负责「状态栏 + 导航栏」两侧的系统 inset，
            //   底栏自己额外吃掉底部手势条 inset，
            //   内容区拿 Scaffold 给的 innerPadding（含底栏高度 + 状态栏高度）。
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbar) },
                // 默认 safeDrawing 会把上下都算进来；这里保留它，
                // 让内容区自动避开状态栏与底栏，不再自己手算。
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    FloatingTabBar(
                        current = state.route,
                        onSelect = { vm.setRoute(it) },
                        state = state,
                        vm = vm,
                    )
                },
            ) { inner ->
                Box(Modifier.padding(inner).fillMaxSize()) {
                    ContentArea(
                        state = state,
                        vm = vm,
                        grid = gridLayout,
                        onLogin = startLogin,
                            onScan = startScan,
                        onRefresh = { vm.refresh() },
                    )
                }
            }
        } else {
            // 横屏：左侧悬浮圆角侧栏 + 右侧内容
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(WindowInsets.safeDrawing.asPaddingValues())
                    .padding(10.dp),
            ) {
                Row(Modifier.fillMaxSize()) {
                    FloatingSidePanel(
                        current = state.route,
                        onSelect = { vm.setRoute(it) },
                        state = state,
                        vm = vm,
                    )
                    Spacer(Modifier.width(14.dp))
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        ContentArea(
                            state = state,
                            vm = vm,
                            grid = gridLayout,
                            onLogin = startLogin,
                            onScan = startScan,
                            onRefresh = { vm.refresh() },
                        )
                    }
                }
                SnackbarHost(
                    snackbar,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                )
            }
        }
    }
}

/** 横屏侧栏：悬浮圆角面板，顶部品牌、中间导航、底部账号。 */
@Composable
private fun FloatingSidePanel(
    current: Route,
    onSelect: (Route) -> Unit,
    state: UiState,
    vm: TaskViewModel,
) {
    Column(
        modifier = Modifier
            .width(216.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(22.dp))
            .background(LocalExtraColors.current.card)
            .padding(horizontal = 10.dp, vertical = 14.dp),
    ) {
        // 长按「课表」呼出周次轴、长按「考试」呼出学期轴：横屏下导航区原地变形
        var weekPickerOpen by rememberSaveable { mutableStateOf(false) }
        var examPickerOpen by rememberSaveable { mutableStateOf(false) }
        val weeks = state.snapshot?.data?.weeks.orEmpty()
        val examTerms = remember(state.snapshot) {
            val d = state.snapshot?.data
            // 三个来源都要算：考试里出现过的学期 + 成绩里的学期 +
            // 当前学期（可能还没发布考试，不能漏）
            mergeTerms(
                d?.exams.orEmpty().map { it.term } + listOf(d?.term?.code.orEmpty()),
                d?.grades?.terms.orEmpty().map { it.name },
            )
        }
        val canOpenWeek = current == Route.Week && weeks.isNotEmpty()
        val canOpenExam = current == Route.Exam && examTerms.isNotEmpty()
        val pickerState = when {
            weekPickerOpen && canOpenWeek -> 1
            examPickerOpen && canOpenExam -> 2
            else -> 0
        }
        LaunchedEffect(current) {
            if (current != Route.Week) weekPickerOpen = false
            if (current != Route.Exam) examPickerOpen = false
        }
        // 品牌
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "L",
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Black,
                )
            }
            Spacer(Modifier.width(9.dp))
            Column {
                Text("洛lit", style = MaterialTheme.typography.titleMedium)
                Text(
                    "洛阳理工学院",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        // 导航区 / 周次轴交叉淡入淡出：
        // 之前是 if/else 硬切，收起时内容「闪没」，动效生硬。
        // Crossfade 500ms 让两块内容交叉过渡，与竖屏底栏的弹簧节奏一致。
        Crossfade(
            targetState = pickerState,
            animationSpec = tween(500, easing = FastOutSlowInEasing),
            label = "sideNavCrossfade",
        ) { mode ->
            when (mode) {
                1 -> {
                    // 纵向周次轴：上下滚动浏览整学期，点选即切周；标题行右侧可收起
                    Column(Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "选择周次",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                "收起",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { weekPickerOpen = false }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        VerticalWeekPicker(
                            weeks = weeks,
                            currentIndex = state.weekIndex.coerceIn(0, weeks.lastIndex),
                            today = LocalDate.now(),
                            onPick = { index ->
                                vm.onWeek(index)
                                weekPickerOpen = false
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                2 -> {
                    // 纵向学期轴：横屏侧栏里用同一条带，点击切学期
                    Column(Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "选择学期",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                "收起",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { examPickerOpen = false }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        VerticalTermPicker(
                            terms = examTerms,
                            selected = state.examTerm,
                            onPick = { code ->
                                vm.onExamTerm(code)
                                examPickerOpen = false
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                else -> {
                    // 普通导航项
                    Column {
                        SideSectionLabel("导航")
                        navItems.forEach { item ->
                            SideNavRow(
                                item = item,
                                selected = current == item.route,
                                onClick = { onSelect(item.route) },
                                onLongClick = when {
                                    item.route == Route.Week && canOpenWeek -> { { weekPickerOpen = true } }
                                    item.route == Route.Exam && canOpenExam -> { { examPickerOpen = true } }
                                    else -> null
                                },
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        SideSectionLabel("本学期")
        val data = state.snapshot?.data
        SideInfoRow("当前周", if ((data?.currentWeek ?: 0) > 0) "第 ${data!!.currentWeek} 周" else "—")
        SideInfoRow("课程数", data?.let { "${it.grades.stat.courses} 门成绩" } ?: "—")
        SideInfoRow("课表", data?.let { "${it.weeks.size} 周" } ?: "—")

        Spacer(Modifier.weight(1f))

        // 底部账号
        val user = state.snapshot?.user
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(LocalExtraColors.current.cardAlt)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    (user?.name?.take(1) ?: "?"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    user?.name?.ifBlank { "未登录" } ?: if (state.phase == Phase.NeedLogin) "未登录" else "同学",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
                Text(
                    user?.id?.ifBlank { "只读查询" } ?: "只读查询",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SideSectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        modifier = Modifier.padding(start = 10.dp, bottom = 6.dp),
    )
}

@Composable
private fun SideNavRow(
    item: NavItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                // 横屏下长按「课表」同样呼出周次轴（无 onLongClick 时普通点击）
                onLongClick = onLongClick,
            )
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            item.icon,
            contentDescription = null,
            modifier = Modifier.size(19.dp),
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(11.dp))
        Text(
            item.route.label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun SideInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/** 竖屏底部标签栏：悬浮胶囊。在课表页长按「课表」→ 整条导航栏变成周次轴。 */
@Composable
private fun FloatingTabBar(
    current: Route,
    onSelect: (Route) -> Unit,
    state: UiState,
    vm: TaskViewModel,
) {
    var weekPickerOpen by rememberSaveable { mutableStateOf(false) }
    var examPickerOpen by rememberSaveable { mutableStateOf(false) }
    val weeks = state.snapshot?.data?.weeks.orEmpty()
    // 学期列表：考试数据里出现过的学期 + 成绩学期，倒序
    val examTerms = remember(state.snapshot) {
        val d = state.snapshot?.data
        // 考试学期 + 成绩学期 + 当前学期（可能尚未发布考试，不能漏）
        mergeTerms(
            d?.exams.orEmpty().map { it.term } + listOf(d?.term?.code.orEmpty()),
            d?.grades?.terms.orEmpty().map { it.name },
        )
    }
    val canOpenWeek = current == Route.Week && weeks.isNotEmpty()
    val canOpenExam = current == Route.Exam && examTerms.isNotEmpty()
    val pickerOpen = (weekPickerOpen && canOpenWeek) || (examPickerOpen && canOpenExam)
    // 离开对应页面时自动收起
    LaunchedEffect(current) {
        if (current != Route.Week) weekPickerOpen = false
        if (current != Route.Exam) examPickerOpen = false
    }

    // 展开时整个导航栏高度平滑增长。
    // 收起动效之前太生硬：LowBouncy + MediumLow 刚度高，收起时「啪」一下弹回去。
    // 改为：低刚度让高度变化全程柔和，收起方向不回弹（LowBouncy 只在逼近目标时轻缓，
    // 这里统一用 NoBouncy + 低刚度，展开与收起都是同一套缓动，手感一致）。
    val barHeight by animateDpAsState(
        targetValue = if (pickerOpen) 96.dp else 62.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            // 刚度越低动画越长越柔；50f 约给 400-500ms 的缓动
            stiffness = 50f,
        ),
        label = "barHeight",
    )
    // 普通按钮的淡出 / 周次轴的淡入，二者交叉进行；
    // 透明度同样放慢（刚度 120f），避免收起瞬间内容「闪没」
    val tabsAlpha by animateFloatAsState(
        targetValue = if (pickerOpen) 0f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 120f),
        label = "tabsAlpha",
    )
    val pickerAlpha by animateFloatAsState(
        targetValue = if (pickerOpen) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 120f),
        label = "pickerAlpha",
    )

    // 底栏通栏铺满，四周不留缝：不再做成悬浮胶囊——
    // 悬浮时周围会露出一圈页面背景色（浅黄），看起来就像导航栏有淡黄色边框。
    // 底部额外加上手势条安全区，否则按钮会贴到系统手势条上。
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(LocalExtraColors.current.card)
            .padding(bottom = bottomInset),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(LocalExtraColors.current.hairline))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight),
        ) {
            if (weekPickerOpen && canOpenWeek) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = pickerAlpha }) {
                    WeekPickerBar(
                        weeks = weeks,
                        currentIndex = state.weekIndex.coerceIn(0, weeks.lastIndex),
                        today = LocalDate.now(),
                        onPick = { index ->
                            vm.onWeek(index)
                            weekPickerOpen = false
                        },
                        onCollapse = { weekPickerOpen = false },
                    )
                }
            } else if (examPickerOpen && canOpenExam) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = pickerAlpha }) {
                    TermPickerBar(
                        terms = examTerms,
                        selected = state.examTerm,
                        onPick = { code ->
                            vm.onExamTerm(code)
                            examPickerOpen = false
                        },
                        onCollapse = { examPickerOpen = false },
                    )
                }
            }

            if (!pickerOpen) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = tabsAlpha }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                navItems.forEach { item ->
                    val selected = current == item.route
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                else androidx.compose.ui.graphics.Color.Transparent,
                            )
                            .combinedClickable(
                                onClick = { onSelect(item.route) },
                                // 课表 → 周次轴；考试 → 学期轴；均需当前已在该页
                                onLongClick = when {
                                    item.route == Route.Week && canOpenWeek -> { { weekPickerOpen = true } }
                                    item.route == Route.Exam && canOpenExam -> { { examPickerOpen = true } }
                                    else -> null
                                },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            item.icon,
                            contentDescription = item.route.label,
                            modifier = Modifier.size(20.dp),
                            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            item.route.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    }
}

/** 页面外壳：大标题 + 右上角动作 + 内容。 */
@Composable
fun PageScaffold(
    title: String,
    subtitle: String? = null,
    wide: Boolean,
    actions: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = if (wide) 22.dp else 16.dp),
    ) {
        Spacer(Modifier.height(if (wide) 14.dp else 10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.displaySmall)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (actions != null) actions()
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun ContentArea(
    state: UiState,
    vm: TaskViewModel,
    grid: Boolean,
    onLogin: () -> Unit,
    onScan: () -> Unit,
    onRefresh: () -> Unit,
) {
    when (state.phase) {
        Phase.Boot, Phase.Loading -> LoadingScreen()
        Phase.Failed -> ErrorScreen(state.error) { onRefresh() }
        Phase.NeedLogin -> LoginGate(
            busy = state.scanning,
            message = state.scanMessage,
            onLogin = onLogin,
            onScan = onScan,
        )
        Phase.Ready -> when (state.route) {
            Route.Overview -> OverviewScreen(state, vm, grid)
            Route.Week -> WeekScreen(state, vm, grid, Modifier.fillMaxWidth())
            Route.Exam -> ExamScreen(state, vm)
            Route.Grades -> GradesScreen(state, vm, Modifier.fillMaxWidth())
            Route.Settings -> SettingsScreen(state, vm, onLogin, onScan, Modifier.fillMaxWidth())
        }
    }
}

/**
 * 刷新按钮：转圈 → 对号 / 叉。
 *
 * 结果直接画在按钮上，不再弹「已更新」那种 snackbar 黑条。
 */
@Composable
fun RefreshAction(
    busy: Boolean,
    mark: RefreshMark = RefreshMark.None,
    onClick: () -> Unit,
) {
    val accent = when (mark) {
        RefreshMark.Success -> LocalExtraColors.current.success
        RefreshMark.Failure -> MaterialTheme.colorScheme.error
        RefreshMark.None -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(LocalExtraColors.current.cardAlt)
            .clickable(enabled = !busy, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when {
            busy -> CircularProgressIndicator(
                modifier = Modifier.size(17.dp),
                strokeWidth = 2.dp,
            )
            mark == RefreshMark.Success -> Icon(
                Icons.Filled.Check,
                contentDescription = "已更新",
                modifier = Modifier.size(20.dp),
                tint = accent,
            )
            mark == RefreshMark.Failure -> Icon(
                Icons.Filled.Close,
                contentDescription = "刷新失败",
                modifier = Modifier.size(20.dp),
                tint = accent,
            )
            else -> Icon(
                Icons.Filled.Refresh,
                contentDescription = "刷新数据",
                modifier = Modifier.size(19.dp),
                tint = accent,
            )
        }
    }
}

@Composable
private fun LoadingScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text("正在从教务系统读取…", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ErrorScreen(message: String?, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("读取失败", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(
                message ?: "未知错误",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
private fun LoginGate(
    busy: Boolean,
    message: String?,
    onLogin: () -> Unit,
    onScan: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(WindowInsets.safeDrawing.asPaddingValues()),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 460.dp).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "洛阳理工学院 · 教务",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(12.dp))
            Text("先登录教务系统", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(10.dp))
            Text(
                "登录一次即可查看课表与成绩。会打开内置登录页，账号密码只在教务站内提交，登录态只保存在这台设备上。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onLogin,
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
            ) { Text("登录教务系统", style = MaterialTheme.typography.titleSmall) }
            Spacer(Modifier.height(6.dp))
            androidx.compose.material3.OutlinedButton(
                onClick = onScan,
                enabled = !busy,
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
            ) { Text(if (busy) "识别中…" else "扫码登录", style = MaterialTheme.typography.titleSmall) }
            Spacer(Modifier.height(8.dp))
            Text(
                if (message != null) message else "另一台设备已登录？扫描它的同步码可直接登录",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "只读查询，不改动任何教务数据",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
