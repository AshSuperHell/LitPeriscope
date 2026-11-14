package com.luolit.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 刷新指示器的四种状态。
 *
 * | 状态 | 形态 | 含义 |
 * |---|---|---|
 * | [Idle] | 一段随下拉进度生长的圆弧 | 平时不出现 |
 * | [Busy] | 转圈 | 正在刷新 |
 * | [Ok] | 对号 + 「已更新」 | 至少一个账户刷新成功 |
 * | [Notice] | 锁 + 一句中性说明 | **没有登录数据**（未登录），不是故障 |
 * | [Warn] | 黄三角 + 一句结论 | 登录态失效 / 网络失败 |
 */
sealed interface RefreshState {
    data object Idle : RefreshState
    data object Busy : RefreshState
    data object Ok : RefreshState
    data class Notice(val reason: String) : RefreshState
    data class Warn(val reason: String) : RefreshState
}

/** 拉到这么远松手就触发刷新。 */
private val PullThreshold = 64.dp

/** 下拉最多拉到这里，再拉也不长了（避免把胶囊扯到屏幕中间）。 */
private val PullMax = 108.dp

/**
 * 下拉时内容整体下移的距离。
 *
 * 胶囊高 [Dim.actionSize]（40dp），上方留 [Dim.sm] 的呼吸位，所以下移 56dp 时
 * 胶囊刚好完整地露在标题与第一张卡之间，还余 10dp 间隙。
 *
 * 绘制顺序也是这条设计的一部分：**胶囊在下层，内容在上层**。下拉时内容从上方压下来
 * 盖住胶囊的下半截，手指拉开才逐段露出——像内容把提示「推」出来，而不是提示浮在卡片上。
 * 之前顺序反了，半透明的胶囊正好骑在第一张卡的上边缘，看着像贴了块脏东西。
 */
private val PullLift = 56.dp

/**
 * 胶囊开始「露头」的门限。
 *
 * 没到这一段之前，胶囊的透明度和内容位移都按 0 处理 —— 因为下拉量会有残留：
 * 手势收尾、分页器抢走横向手势、列表回弹都可能让 pull 停在一个几十像素的值上，
 * 而残留值只要大于 0，胶囊就会带着 [0.35, 1] 的不透明度出现在内容顶部，被第一张卡
 * 压掉下半截，露出一个半圆形的「馅」。
 *
 * 阈值（64dp）减去门限（20dp）才是可见行程，所以门限只吃掉前三分之一的无效区，
 * 拉过 20dp 之后照样一帧一帧跟着手指长。
 */
private val PullReveal = 20.dp

/**
 * 「当前页能不能下拉刷新、刷新到哪一步了」——由外壳注入，页面外壳自己取。
 *
 * 用 CompositionLocal 而不是给每个 PageScaffold 加三个参数：全应用有八九处
 * PageScaffold 调用，逐个透传 refreshState / refreshing / onRefresh 只会让每个页面
 * 都长出一段与自身内容无关的样板代码；而它们本来就都在同一个刷新动作之下。
 */
data class RefreshController(
    val state: RefreshState,
    val refreshing: Boolean,
    val onRefresh: () -> Unit,
)

val LocalRefresh = compositionLocalOf<RefreshController?> { null }

/**
 * 下拉刷新外壳。
 *
 * **为什么不用 M3 的 PullToRefreshBox**：它自带的下拉把手是「一条横杠 + 圆环」，
 * 与这里要的「灵动岛式胶囊，从圆心向两端展开/收缩」不是一套视觉；而且它要求内容
 * 自己是可滚动的，套在分页器外层时会与横向翻页互相干扰。这里用一条
 * [NestedScrollConnection] 自己接管竖直方向的越界滚动，只做三件事：
 *
 *  1. **胶囊在下层、内容在上层**：下拉时内容整体下沉，把胶囊从上面「让」出来；
 *     还没拉够时胶囊的下半截被第一张卡压住，不会浮在卡片上；
 *  2. **拉到阈值松手**才触发刷新，未到阈值弹回；
 *  3. 刷新期间/提示停留期间，胶囊稳在阈值位置，收起由状态归零驱动。
 *
 * 之所以用 nestedScroll 而不是 `pointerInput`：只有它知道「列表是不是已经在顶部」。
 * 自己判手势会跟 LazyColumn 的滚动抢事件，表现是滑到一半突然被下拉刷新截胡。
 *
 * @param state 胶囊当前形态
 * @param refreshing 是否正在刷新（决定是否锁定在阈值位置）
 * @param enabled 只在有数据的页面开启
 */
@Composable
fun PullRefreshBox(
    state: RefreshState,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val thresholdPx = with(density) { PullThreshold.toPx() }
    val maxPx = with(density) { PullMax.toPx() }
    val revealPx = with(density) { PullReveal.toPx() }
    val liftPx = with(density) { PullLift.toPx() }
    // 门限之后到阈值之间的行程。progress 从这一段开始算，所以 pull 里的小残留
    // 换算出来是 0，胶囊既不出现、内容也不位移
    val spanPx = (thresholdPx - revealPx).coerceAtLeast(1f)

    val pull = remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    // 同一时刻只允许一个回落动画：LaunchedEffect 与手势收尾都会触发，两个 animate
    // 并发时后启动的不会取消前一个；被组合生命周期打断的那个会把 pull 停在半路，
    // 而「半路」正好是胶囊露出半个头的位置。
    var settleJob by remember { mutableStateOf<Job?>(null) }

    fun progressOf(px: Float): Float = ((px - revealPx) / spanPx).coerceIn(0f, 1f)

    fun settleTo(target: Float) {
        val from = pull.floatValue
        if (from == target) return
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(
                initialValue = from,
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ) { value, _ -> pull.floatValue = value }
        }
    }

    /** 结果提示被用户「推回去」了。 */
    var dismissed by remember { mutableStateOf(false) }

    /**
     * 退场动画：一上推就把胶囊抽走，内容再慢慢回位。
     *
     * 不能只让胶囊跟着位移一起缩小 —— 它在下层，只要还剩一点不透明度，上移的内容
     * （文字有笔画间隙、卡片之间有空隙）就会和它叠在一起，看着像「透过内容看到胶囊」。
     * 所以退场单独走一条快曲线（120ms 消失），位移仍按手势平滑走完。
     */
    val retreat by animateFloatAsState(
        targetValue = if (dismissed) 1f else 0f,
        animationSpec = tween(120),
        label = "pill-retreat",
    )

    /**
     * 上一条结论已经被新的一次下拉作废。
     *
     * 结果提示要停留 4 秒（Warn / Notice），这段时间里用户完全可以再拉一次。
     * 但那时 state 还挂着上一次的结论，直接下拉会把「刷新失败」当成本次下拉的反馈
     * 重新长出来，看着像提醒又被弹了一遍。所以一开拉就把胶囊切回 Idle 形态
     * （进度弧 + 松手刷新），旧结论等新结果覆盖，不再显示。
     */
    var staleMark by remember { mutableStateOf(false) }

    // 回调里读的是「最新一帧」的值：connection 是 remember 的，闭包捕获的普通变量会过期
    val refreshingNow = rememberUpdatedState(refreshing)
    val enabledNow = rememberUpdatedState(enabled)
    val stateNow = rememberUpdatedState(state)
    val onRefreshNow = rememberUpdatedState(onRefresh)

    val connection = remember(thresholdPx, maxPx) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                // available.y > 0 = 手指往下拉，而列表没有把它吃掉 → 说明已经在顶部
                if (!enabledNow.value || refreshingNow.value) return Offset.Zero
                // 亚像素的尾巴不累加：列表回弹时 available.y 常常只有 0.x，
                // 一帧一点地攒起来，攒完又没人清零，就成了「没操作却露着半截」的残留
                if (available.y < 1f) return Offset.Zero
                // 从零开始的一次新下拉：作废上一条结论，胶囊恢复成下拉进度形态。
                // 早先这里直接把下拉挡掉，导致「刚刷完的几秒内拉不动」，体感像是卡死
                if (pull.floatValue <= 0f && stateNow.value !is RefreshState.Idle) {
                    staleMark = true
                    dismissed = false
                }
                // 0.55 的阻尼：手指走 1px，胶囊只走 0.55px，越拉越沉，松手时才有「拉住了」的手感
                pull.floatValue = (pull.floatValue + available.y * 0.55f).coerceAtMost(maxPx)
                return Offset(0f, available.y)
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // 反向推（手指往上）：先把胶囊收回去，收完了才轮到列表滚动，
                // 否则用户想取消下拉时列表会先跟着动一下，看着像两次操作
                if (available.y >= 0f || pull.floatValue <= 0f) return Offset.Zero
                // 刷新进行中不许推走：转圈是这段时间唯一的进度反馈，推没了就成黑盒
                if (refreshingNow.value) return Offset.Zero
                // 停留中的结果提示：从第一下上推就退场，不等位移收完。
                // 不然中间会有几十帧「半透明胶囊 + 上移的文字」叠在一起，比不修还难看
                if (stateNow.value !is RefreshState.Idle) dismissed = true
                val next = (pull.floatValue + available.y).coerceAtLeast(0f)
                val consumed = next - pull.floatValue
                pull.floatValue = next
                return Offset(0f, consumed)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull.floatValue <= 0f) return Velocity.Zero
                val armed = pull.floatValue >= thresholdPx
                if (armed && enabledNow.value && !refreshingNow.value) {
                    // 锁在阈值位置：手指抬起后胶囊不会掉回去，紧接着的转圈就在原地开始
                    pull.floatValue = thresholdPx
                    onRefreshNow.value()
                } else {
                    settleTo(0f)
                }
                return available
            }

            /**
             * fling 收尾兜底。
             *
             * 只靠 [onPreFling] 不够：横向分页器把手势抢走、拖动速度为 0、
             * 组合被重建这几种情况都可能让它不执行，而 pull 里只要还留着几十像素，
             * 胶囊就会在内容顶部露半个头。这里再无条件收一次，价量很小。
             */
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (!refreshingNow.value && pull.floatValue < thresholdPx) settleTo(0f)
                return Velocity.Zero
            }
        }
    }

    /**
     * 状态的收尾由这里统一管：
     *  - 刷新中 → 锁在阈值；
     *  - 有结论（Ok / Notice / Warn）→ 也锁在阈值，让那句原因停留几秒（时长由 ViewModel 控制）；
     *  - 回到 Idle → 弹回屏幕外。
     *
     * 每次状态变化都清掉 [dismissed]：新结论理应重新露出来，哪怕上一条是被用户推走的。
     */
    LaunchedEffect(refreshing, state) {
        dismissed = false
        staleMark = false
        when {
            refreshing -> pull.floatValue = thresholdPx
            state is RefreshState.Idle -> settleTo(0f)
            else -> pull.floatValue = thresholdPx
        }
    }

    // 页面底色。胶囊垫在最下面，内容层要能实打实地盖住它——
    // 只靠绘制顺序不够：内容本身是透明容器，卡与卡之间的缝、标题文字的笔画间隙
    // 都会把下面的胶囊漏出来（上滑回位时最明显，一帧里能看见半截胶囊）。
    val pageBg = MaterialTheme.colorScheme.background

    Box(modifier.background(pageBg)) {
        // 先画胶囊 = 垫在下面；后画内容 = 盖在上面。顺序就是层级，别调换：
        // 反过来的话胶囊会压在第一张卡上，半透明时看着像污渍。
        RefreshPill(
            // 旧结论已作废时按 Idle 画：这次下拉讲的是进度，不是上一次的结果
            state = if (staleMark) RefreshState.Idle else state,
            // 退场动画只作用于胶囊的显隐，不影响内容位移：内容按手势平滑回位，
            // 胶囊已经在 120ms 内抽走，任何一帧都不会出现「半透明胶囊压着文字」
            pull = { progressOf(pull.floatValue) * (1f - retreat) },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = Dim.sm),
        )
        Box(
            Modifier
                .fillMaxSize()
                // 位移只在绘制层做：不动布局，列表的滚动位置与测量结果都不受影响。
                // 在 graphicsLayer 里读 pull，只让这一层重绘，不会整页重组。
                .graphicsLayer {
                    translationY = liftPx * progressOf(pull.floatValue)
                }
                // 底色必须在 graphicsLayer 之后：跟着内容一起下沉，下拉时顶部才让出位置，
                // 回位时又成为压在胶囊上面的实色。放在之前就不会跟着平移了。
                .background(pageBg)
                // 内容下沉后底部会溢出父区域，裁掉——那部分本来就是要「推出去」的
                .clipToBounds()
                .nestedScroll(connection),
        ) { content() }
    }
}

/**
 * 胶囊本体。
 *
 * **从圆心向两端扩展**：整条 Row 居中，文字用 [expandHorizontally] 从图标一侧长出来，
 * 于是左端向左、右端向右同时展开；收起时反向缩回圆心。宽度变化交给布局，
 * 不做位移动画，所以不会出现「字飘过去」的错位感。
 *
 * **进度一律由 [pull] 说话，包括「刷新中」「已更新」这些结果态。** 早先这里在非 Idle
 * 状态下把进度钉死成 1，胶囊于是不吃位移：刷新完往上推，内容回去了，它还留在下层露着，
 * 透过卡片缝隙能看见半截。跟着位移走之后，往上推就是把提示推回屏幕外，靠内容盖过去。
 *
 * [pull] 传 lambda 不传 Float：这个值每帧都在变，传值会让整页跟着重组 ——
 * 传 lambda 后只有胶囊自己重组，下面的列表不受影响。
 */
@Composable
private fun RefreshPill(
    state: RefreshState,
    pull: () -> Float,
    modifier: Modifier = Modifier,
) {
    // 非 Idle 时 pull 由外壳锁在阈值（=1），只有用户主动上推才会降下来
    val progress = pull().coerceIn(0f, 1f)
    val visible = progress > 0f
    val (bg, fg) = when (state) {
        is RefreshState.Ok -> LocalExtraColors.current.cardAlt to LocalExtraColors.current.success
        is RefreshState.Warn -> WarnColor.copy(alpha = 0.18f) to WarnColor
        else -> LocalExtraColors.current.cardAlt to MaterialTheme.colorScheme.onSurfaceVariant
    }

    val text = when (state) {
        is RefreshState.Busy -> "刷新中"
        is RefreshState.Ok -> "已更新"
        is RefreshState.Notice -> state.reason
        is RefreshState.Warn -> state.reason
        // 只在下拉过阈值时出现：这条提示本身就是「可以松手了」的信号
        is RefreshState.Idle -> if (progress >= 1f) "松手刷新" else ""
    }

    // 胶囊始终参与组合（避免外层因 pull 每帧重组），靠透明度/缩放让它「看不见」。
    // 透明度从 0 起：门限已经挡掉「还没拉就冒头」，这里不必再留 0.35 的底亮度去抢存在感
    val appear = if (visible) progress.coerceIn(0f, 1f) else 0f
    val scale = if (visible) 0.88f + 0.12f * progress else 0.88f

    Row(
        modifier = modifier
            .graphicsLayer {
                alpha = appear
                scaleX = scale
                scaleY = scale
                // 从标题下方「落」进来，出现得有点重量
                translationY = -(1f - progress) * 10.dp.toPx()
            }
            .height(Dim.actionSize)
            .clip(Dim.pillShape)
            .background(bg)
            .padding(horizontal = Dim.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(Dim.actionSize - Dim.gap * 2), contentAlignment = Alignment.Center) {
            when {
                state is RefreshState.Busy -> CircularProgressIndicator(
                    modifier = Modifier.size(17.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                state is RefreshState.Ok -> CheckMark(tint = fg, modifier = Modifier.size(19.dp))
                state is RefreshState.Notice -> Icon(
                    Icons.Filled.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = fg,
                )
                state is RefreshState.Warn -> WarningTriangle(tint = fg, modifier = Modifier.size(19.dp))
                // 下拉过程中画一段跟着进度生长的弧：进度到了整圆，就该松手了
                else -> PullArc(progress = progress, tint = MaterialTheme.colorScheme.primary)
            }
        }
        AnimatedVisibility(
            visible = text.isNotBlank(),
            enter = expandHorizontally(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Start,
            ) + fadeIn(tween(140)),
            exit = shrinkHorizontally(
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy),
                shrinkTowards = Alignment.Start,
            ) + fadeOut(tween(90)),
        ) {
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = Dim.xs, end = Dim.md),
            )
        }
    }
}

/** 下拉进度弧：0 是空，1 是整圆。 */
@Composable
private fun PullArc(progress: Float, tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        val stroke = 2.dp.toPx()
        val inset = stroke / 2f
        val diameter = size.minDimension - stroke
        drawArc(
            color = tint,
            startAngle = -90f,
            sweepAngle = 360f * progress.coerceIn(0f, 1f),
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(diameter, diameter),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

private val WarnColor = Color(0xFFE0A11B)

@Composable
fun WarningTriangle(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w / 2f, h * 0.08f)
            lineTo(w * 0.96f, h * 0.92f)
            lineTo(w * 0.04f, h * 0.92f)
            close()
        }
        drawPath(path, tint, style = Stroke(width = h * 0.14f, join = StrokeJoin.Round))
        drawLine(
            tint,
            Offset(w / 2f, h * 0.42f),
            Offset(w / 2f, h * 0.68f),
            strokeWidth = h * 0.12f,
            cap = StrokeCap.Round,
        )
        drawCircle(tint, radius = h * 0.075f, center = Offset(w / 2f, h * 0.80f))
    }
}

@Composable
fun CheckMark(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.16f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.78f)
            lineTo(w * 0.84f, h * 0.24f)
        }
        drawPath(path, tint, style = Stroke(width = h * 0.16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * 旋转箭头（刷新图标）。
 *
 * 小组件与登录页仍在用它；指示器本身在 Idle 时画的是进度弧，不画这个图标。
 */
@Composable
fun RefreshIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val r = minOf(w, h) * 0.36f
        val cx = w / 2f
        val cy = h / 2f
        drawArc(
            color = tint,
            startAngle = -60f,
            sweepAngle = 270f,
            useCenter = false,
            style = Stroke(width = h * 0.13f, cap = StrokeCap.Round),
            topLeft = Offset(cx - r, cy - r),
            size = Size(r * 2, r * 2),
        )
        val angle = 210.0
        val ax = cx + r * Math.cos(Math.toRadians(angle)).toFloat()
        val ay = cy + r * Math.sin(Math.toRadians(angle)).toFloat()
        val arrowW = w * 0.16f
        val arrowH = h * 0.18f
        val arrow = Path().apply {
            moveTo(ax, ay - arrowH)
            lineTo(ax + arrowW, ay + arrowH * 0.6f)
            lineTo(ax - arrowW, ay + arrowH * 0.6f)
            close()
        }
        drawPath(arrow, tint)
    }
}
