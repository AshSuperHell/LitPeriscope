package com.luolit.app.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.neoInset
import com.luolit.app.ui.theme.neoRaised
import com.luolit.app.ui.theme.LocalExtraColors

/**
 * dock 栏的两种外观。
 *
 * 只有竖屏用得到 dock；横屏的导航固定在左侧悬浮栏里，与这里的样式无关。
 * 默认「经典」——老用户升级后界面不变，想换再到设置里切。
 */
enum class DockStyle(val label: String) {
    /** 通栏底栏，占据自己的位置，选中项一块圆角色块。 */
    Classic("经典"),

    /** 悬浮在内容之上的胶囊，不占位，选中项跟着页面连续滑动。 */
    Capsule("胶囊"),
    ;

    companion object {
        fun of(name: String?): DockStyle =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: Classic
    }
}

data class NavItem(val route: Route, val icon: ImageVector)

/**
 * 每页对应的 dock 图标。
 *
 * 「课表」和「考试」用自绘图标（网格 / 卷面），不再用 Material 的 DateRange 与
 * EventNote —— 那两个都是「带行的纸」，缩到 20dp 后辨识度太低。
 */
private val navIcons: Map<Route, ImageVector> = mapOf(
    Route.Overview to Icons.Filled.Dashboard,
    Route.Week to AppIcons.Timetable,
    Route.Exam to AppIcons.Exam,
    Route.Grades to Icons.Filled.BarChart,
    Route.Settings to Icons.Filled.Settings,
)

fun navItemOf(route: Route): NavItem = NavItem(route, navIcons.getValue(route))

/**
 * 把「可见页面列表」翻成 dock 的条目。
 *
 * 不再是一个写死的五元 list：页面顺序与显隐由用户在设置里定，[routes] 已经是排好、
 * 过滤过的结果，dock 只负责画出来。分页的页数、页码也都从同一份列表推出来，
 * 三处不会再各说各话。
 */
fun navItemsOf(routes: List<Route>): List<NavItem> = routes.map(::navItemOf)

/**
 * 按用户选择的外观渲染 dock。
 *
 * 高亮统一读 [pager] 而不读路由：滑动过半页立刻亮起，点击也在动画开始时就跟上，
 * 不必等路由写回（那一下要等翻页停稳）。
 */
@Composable
fun DockBar(
    style: DockStyle,
    routes: List<Route>,
    pager: PagerState,
    onSelect: (Route) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (style) {
        DockStyle.Classic -> ClassicDock(routes, routes.getOrNull(pager.currentPage), onSelect, modifier)
        DockStyle.Capsule -> CapsuleDock(routes, pager, onSelect, modifier)
    }
}

/* ------------------------------------------------------------------ */
/* 经典：通栏底栏                                                      */
/* ------------------------------------------------------------------ */

@Composable
private fun ClassicDock(
    routes: List<Route>,
    current: Route?,
    onSelect: (Route) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 底栏通栏铺满，底部额外让出手势条，否则按钮会贴到系统手势条上
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = modifier
            .fillMaxWidth()
            // 底栏是整页最下面那块"凸起"：强度压到 0.8，
            // 它面积大、贴着内容区，跟卡片一样深会抢走第一屏的注意力
            .neoRaised(
                shape = RoundedCornerShape(topStart = Dim.cardRadius, topEnd = Dim.cardRadius),
                depth = 7.dp,
                strength = 0.8f,
            )
            .padding(bottom = bottomInset),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .padding(Dim.sm),
            horizontalArrangement = Arrangement.spacedBy(Dim.xs),
        ) {
            navItemsOf(routes).forEach { item ->
                ClassicItem(
                    item = item,
                    selected = current == item.route,
                    onClick = { onSelect(item.route) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun ClassicItem(
    item: NavItem,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 选中时图标轻微放大：比只换颜色更明显，又不至于跳动。
    // 用无回弹的弹簧——回弹会让「选中」看起来慢半拍，正是要治的那种迟滞感。
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.1f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "dockScale",
    )
    // 按下就缩一点，**手指还按着**就看得见。这是点下去「有没有反应」的全部依据：
    // 翻页本身要等下一帧才动，没有这个即时反馈，那 1~2 帧的空档会被读成卡了一下。
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = tween(110),
        label = "dockPress",
    )
    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = press
                scaleY = press
            }
            // 选中 = 按下去的一块：凹面。圆角与 neoInset 用同一个形状，
            // 上一版这里写死 14dp、凹面用 16dp，边线上差 2dp 能看出来
            .then(if (selected) Modifier.neoInset(Dim.innerShape, depth = 3.dp) else Modifier)
            .hapticClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            item.icon,
            contentDescription = item.route.label,
            modifier = Modifier
                .size(21.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            tint = tint,
        )
        Spacer(Modifier.height(Dim.xs))
        Text(
            item.route.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = tint,
            maxLines = 1,
        )
    }
}

/* ------------------------------------------------------------------ */
/* 胶囊：悬浮圆角条                                                    */
/* ------------------------------------------------------------------ */

@Composable
private fun CapsuleDock(
    routes: List<Route>,
    pager: PagerState,
    onSelect: (Route) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 手势条压在屏幕最底部。但这台机器（MIUI 手势导航 + edge-to-edge）不报
    // navigationBars 高度，交回 0 —— 直接用它，胶囊会贴到屏幕边缘、按钮落在手势区里。
    // 所以给一个下限，保证胶囊下方始终有一条能按到的空白。
    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomGap = if (inset > 8.dp) inset else 16.dp

    val pill = RoundedCornerShape(percent = 50)
    val current = pager.currentPage
    val marker = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = bottomGap)
            .padding(horizontal = Dim.section),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 上一版这里是 .shadow(12.dp, pill) + .neoRaised(pill)：
                // 系统 elevation 影和拟态影同向叠加，胶囊圆角外面糊出一圈灰边。
                // 拟态只认自己那套光影，系统影只留给真正浮在整页之上的弹层。
                .neoRaised(shape = pill, depth = 7.dp, strength = 0.8f)
                .clip(pill)
                .drawBehind {
                    // 选中块跟着分页位置**连续**移动：手指拖到哪、点到哪，它就跟到哪，
                    // 不会在「刚过半页」那一瞬间从一格跳到另一格。
                    //
                    // 分页状态在绘制阶段读取（而不是组合阶段）：滚动时只重绘这一块，
                    // 不触发任何重组，五页内容也不会因此被判为「参数变了」。
                    val count = routes.size
                    if (count == 0) return@drawBehind
                    val pad = 5.dp.toPx()
                    val gap = 2.dp.toPx()
                    val cell = (size.width - pad * 2) / count
                    val position = (pager.currentPage + pager.currentPageOffsetFraction)
                        .coerceIn(0f, (count - 1).toFloat())
                    val innerHeight = size.height - pad * 2
                    drawRoundRect(
                        color = marker,
                        topLeft = Offset(pad + cell * position + gap, pad),
                        size = Size(cell - gap * 2, innerHeight),
                        cornerRadius = CornerRadius(innerHeight / 2),
                    )
                }
                // 与上面 drawBehind 里的 pad 是同一个数：选中块的圆角/高度都由它推出来，
                // 属于绘制几何而不是间距
                .padding(5.dp),
        ) {
            navItemsOf(routes).forEachIndexed { index, item ->
                CapsuleItem(
                    item = item,
                    selected = index == current,
                    onClick = { onSelect(item.route) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun CapsuleItem(
    item: NavItem,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 选中块由 CapsuleDock 统一绘制（要跟着翻页连续滑动），条目这边只负责颜色：
    // 选中时文字图标压在实心块上，用 onPrimary；未选中走次要色。
    val tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    // 与经典样式同理：按下即缩，给手指一个当场就能看到的回应。
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = tween(110),
        label = "capsulePress",
    )
    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = press
                scaleY = press
            }
            .clip(RoundedCornerShape(percent = 50))
            .hapticClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = Dim.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            item.icon,
            contentDescription = item.route.label,
            modifier = Modifier.size(20.dp),
            tint = tint,
        )
        Spacer(Modifier.height(Dim.xs))
        Text(
            item.route.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}
