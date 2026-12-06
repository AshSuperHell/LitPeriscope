package com.luolit.app.feature.overview

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.luolit.app.core.designsystem.component.emph
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.model.RechargeTarget
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ui.feice.mochi.anim.mochiSpring
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.metaball.MochiBlob
import ui.feice.mochi.effect.metaball.MochiMetaballColors
import ui.feice.mochi.effect.metaball.MochiMetaballFrame
import ui.feice.mochi.effect.metaball.MochiMetaballShadow
import ui.feice.mochi.effect.metaball.drawMochiMetaball
import ui.feice.mochi.effect.metaball.proximityFuse
import ui.feice.mochi.effect.metaball.rememberMochiMetaballRenderer
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.utils.MochiHapticProfile
import ui.feice.mochi.utils.rememberMochiHaptics

/**
 * 融球拖动金额组合舞台：沿用原充值弹层的清爽配色（浅灰面额芯片 + 主色蓝金额胶囊），
 * 仿照 `mochi-compose` 官方「融球连接」AGSL 着色器实现强磁吸与零掉帧吸附动效。
 *
 * 性能关键点：
 * 1. 所有融球填充色均预合成 100% 不透明实色，走 `MochiMetaball` 快速路径（不建离屏 `saveLayer`）；
 * 2. 面额块未进入吸附区（以及原位 `appear` 弹回）时，胶囊与活动块分别由独立渲染器绘制，
 *    避免联合包围盒撑满整个舞台导致每帧跑上百万像素的 6-SDF 着色器；
 * 3. 金额数字滚轮隔离在独立的 [CapsuleCounterLabel] 内，累加金额时舞台画布与 6 个面额槽零重组。
 */
@Composable
internal fun LitRechargeMetaballStage(
    target: RechargeTarget,
    denominations: List<Int>,
    totalAmountProvider: () -> Int,
    maxAmount: Int?,
    enabled: Boolean,
    onAdd: (Int) -> Unit,
    onExceedLimit: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptics = rememberMochiHaptics(MochiHapticProfile.IosLike)
    val mergedRenderer = rememberMochiMetaballRenderer()

    val currentTotalProvider by rememberUpdatedState(totalAmountProvider)
    val currentMax by rememberUpdatedState(maxAmount)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnAdd by rememberUpdatedState(onAdd)
    val currentOnExceedLimit by rememberUpdatedState(onExceedLimit)

    val activeIndex = remember { mutableIntStateOf(-1) }
    val dragging = remember { mutableStateOf(false) }
    val dragTarget = remember { mutableStateOf(Offset.Zero) }
    val dragAnim = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val absorb = remember { Animatable(0f) }
    val appear = remember { Animatable(1f) }
    val capsulePulse = remember { Animatable(0f) }
    val settleJobRef = remember { arrayOfNulls<Job>(1) }

    DisposableEffect(Unit) {
        onDispose { settleJobRef[0]?.cancel() }
    }

    // 沿用原充值弹窗（MochiChip + 主色按钮）的原始配色，并保证 100% 不透明以走融球快速渲染路径
    val cardBase = if (cs.isDark) cs.surfaceContainerLow else cs.surfaceContainerLowest
    val tokenFill = remember(cardBase, cs.onSurfaceVariant, cs.isDark) {
        lerp(cardBase, cs.onSurfaceVariant, if (cs.isDark) 0.22f else 0.10f).copy(alpha = 1f)
    }
    val capsuleFill = remember(cs.primary) { cs.primary.copy(alpha = 1f) }
    val ghostFill = remember(cardBase, cs.onSurfaceVariant, cs.isDark) {
        lerp(cardBase, cs.onSurfaceVariant, if (cs.isDark) 0.10f else 0.045f).copy(alpha = 1f)
    }
    val ghostStroke = cs.outlineVariant.copy(alpha = if (cs.isDark) 0.36f else 0.45f)
    val softShadowColor = remember(cs.shadow, cs.isDark) {
        cs.shadow.copy(alpha = if (cs.isDark) 0.26f else 0.10f)
    }
    val capsuleShadowColor = remember(cs.primary, cs.isDark) {
        cs.primary.copy(alpha = if (cs.isDark) 0.28f else 0.20f)
    }

    val mergedColors = remember(capsuleFill, tokenFill, cs.shadow) {
        MochiMetaballColors(a = capsuleFill, b = tokenFill, shadow = cs.shadow)
    }

    val fuseRangePx = with(density) { FuseRange.toPx() }
    val fuseMaxPx = with(density) { FuseMax.toPx() }
    val slotStrokePx = with(density) { 1.dp.toPx() }
    val softShadowOffsetY = with(density) { 3.dp.toPx() }
    val tokenStyle = remember(ts.titleMedium) { emph(ts.titleMedium, FontWeight.SemiBold) }
    val amountStyle = remember(ts.titleLarge) { emph(ts.titleLarge, FontWeight.SemiBold) }

    fun currentDrag(): Offset = if (dragging.value) dragTarget.value else dragAnim.value

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(StageHeight),
    ) {
        val stageWPx = with(density) { maxWidth.toPx() }
        val stageHPx = with(density) { maxHeight.toPx() }
        val geometry = remember(stageWPx, stageHPx, denominations.size, density) {
            computeRechargeStageGeometry(stageWPx, stageHPx, denominations.size, density)
        }

        // 底层：静止面额芯片底板 + 当前拖起槽位的虚影底槽
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0f)
                .drawBehind {
                    val active = activeIndex.intValue
                    val tokenRadius = CornerRadius(geometry.tokenCornerPx, geometry.tokenCornerPx)
                    geometry.tokens.forEachIndexed { idx, rect ->
                        if (idx == active) {
                            drawRoundRect(
                                color = ghostFill,
                                topLeft = rect.topLeft,
                                size = rect.size,
                                cornerRadius = tokenRadius,
                            )
                            drawRoundRect(
                                color = ghostStroke,
                                topLeft = rect.topLeft,
                                size = rect.size,
                                cornerRadius = tokenRadius,
                                style = Stroke(width = slotStrokePx),
                            )
                        } else {
                            drawRoundRect(
                                color = tokenFill,
                                topLeft = rect.topLeft,
                                size = rect.size,
                                cornerRadius = tokenRadius,
                            )
                        }
                    }
                },
        )

        // 静止面额块文字层（活动槽位仅在 graphicsLayer 隐藏，零重组）
        denominations.forEachIndexed { idx, value ->
            val rect = geometry.tokens.getOrNull(idx) ?: return@forEachIndexed
            RestingTokenLabel(
                value = value,
                rect = rect,
                idx = idx,
                activeIndexProvider = { activeIndex.intValue },
                maxAmount = maxAmount,
                totalAmountProvider = totalAmountProvider,
                style = tokenStyle,
                textColor = cs.onSurface,
                density = density,
            )
        }

        // 中层：手势捕获 + 融球着色器画布（按距离动态切换分离/融合渲染，全程高帧率）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1f)
                .pointerInput(geometry, denominations, fuseRangePx) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (!currentEnabled || absorb.isRunning) return@awaitEachGesture
                        val hitIndex = geometry.tokens.indexOfFirst { it.contains(down.position) }
                        if (hitIndex < 0) return@awaitEachGesture

                        // 正在播上一枚的弹回/回弹尾声时，允许无缝打断直接抓起下一枚
                        if (activeIndex.intValue != -1) {
                            settleJobRef[0]?.cancel()
                            settleJobRef[0] = null
                        }

                        // 立刻消费按下事件，避免 MochiSheet 外层下滑手势与竖向滚动抢走拖球
                        down.consume()
                        val b0 = geometry.tokens[hitIndex]
                        activeIndex.intValue = hitIndex
                        dragTarget.value = Offset.Zero
                        dragging.value = true
                        scope.launch {
                            dragAnim.stop()
                            dragAnim.snapTo(Offset.Zero)
                            absorb.snapTo(0f)
                            appear.snapTo(1f)
                        }

                        var last = down.position
                        var maxTravelSq = 0f
                        var crossedThreshold = false
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            val delta = change.position - last
                            dragTarget.value += delta
                            last = change.position
                            change.consume()

                            val totalTravel = change.position - down.position
                            val distSq = totalTravel.x * totalTravel.x + totalTravel.y * totalTravel.y
                            if (distSq > maxTravelSq) maxTravelSq = distSq

                            val nearNow = proximityFuse(geometry.capsule, b0.translate(dragTarget.value), fuseRangePx)
                            if (nearNow > SnapThreshold && !crossedThreshold) {
                                haptics.tick()
                                crossedThreshold = true
                            } else if (nearNow < SnapThreshold - 0.12f) {
                                crossedThreshold = false
                            }
                        }

                        val finalDrag = dragTarget.value
                        val touchSlop = viewConfiguration.touchSlop
                        val isTap = maxTravelSq <= touchSlop * touchSlop
                        val near = proximityFuse(geometry.capsule, b0.translate(finalDrag), fuseRangePx)
                        val denomination = denominations[hitIndex]
                        val limit = currentMax
                        val wouldExceed = limit != null && currentTotalProvider() + denomination > limit

                        val job = scope.launch {
                            dragAnim.snapTo(finalDrag)
                            dragging.value = false
                            val shouldAbsorb = (isTap || near > SnapThreshold) && !wouldExceed
                            if (shouldAbsorb) {
                                // 如果拖进了磁吸区，让起点无缝承接磁吸偏移，松手直接顺滑吸进胶囊
                                if (!isTap && near > 0f) {
                                    val pullOffset = (geometry.capsule.center - b0.translate(finalDrag).center) *
                                        (near * near * MagneticPullFactor)
                                    dragAnim.snapTo(finalDrag + pullOffset)
                                }
                                absorb.animateTo(1f, AbsorbTween)
                                haptics.confirm()
                                currentOnAdd(denomination)
                                // 触发胶囊果冻吞咽回弹，与数字滚动同步爆发
                                scope.launch {
                                    capsulePulse.snapTo(1f)
                                    capsulePulse.animateTo(0f, GulpSpring)
                                }
                                dragAnim.snapTo(Offset.Zero)
                                dragTarget.value = Offset.Zero
                                appear.snapTo(0f)
                                absorb.snapTo(0f)
                                appear.animateTo(1f, AppearSpring)
                            } else {
                                if ((isTap || near > SnapThreshold) && wouldExceed) {
                                    haptics.threshold()
                                    currentOnExceedLimit(denomination)
                                }
                                dragAnim.animateTo(Offset.Zero, ReturnSpring)
                                dragTarget.value = Offset.Zero
                            }
                        }
                        settleJobRef[0] = job
                        job.invokeOnCompletion {
                            if (settleJobRef[0] === job) {
                                settleJobRef[0] = null
                                activeIndex.intValue = -1
                            }
                        }
                    }
                }
                .drawBehind {
                    val active = activeIndex.intValue
                    val baseA = geometry.capsule
                    val k = absorb.value
                    val pulse = capsulePulse.value

                    // 计算当前活动面额块的位置与吸附状态
                    var activeBlob: MochiBlob? = null
                    var near = 0f
                    var magnetNear = 0f
                    if (active in geometry.tokens.indices) {
                        val b0 = geometry.tokens[active]
                        val appearScale = appear.value.coerceAtLeast(0.01f)
                        val dragged = b0.translate(currentDrag())
                        val rawNear = if (dragging.value) proximityFuse(baseA, dragged, fuseRangePx) else 0f
                        magnetNear = rawNear
                        // 拖动靠近时施加非线性磁吸偏移，手感上有明显的向胶囊探头吸附的拉力
                        val pull = if (dragging.value) rawNear * rawNear * MagneticPullFactor else 0f
                        val pulledCenter = dragged.center + (baseA.center - dragged.center) * pull
                        val center = pulledCenter + (baseA.center - pulledCenter) * k
                        // 吸入时保持接近胶囊高度的饱满水滴，液桥全程厚实连续
                        val targetSide = baseA.height * 0.92f
                        val bw = (b0.width + (targetSide - b0.width) * k) * appearScale
                        val bh = (b0.height + (targetSide - b0.height) * k) * appearScale
                        val bRect = Rect(
                            left = center.x - bw / 2f,
                            top = center.y - bh / 2f,
                            right = center.x + bw / 2f,
                            bottom = center.y + bh / 2f,
                        )
                        val maxCorner = min(bw, bh) / 2f
                        val morphT = maxOf(k, rawNear * 0.55f)
                        val corner = (geometry.tokenCornerPx + (maxCorner - geometry.tokenCornerPx) * morphT)
                            .coerceAtMost(maxCorner)
                        near = proximityFuse(baseA, bRect, fuseRangePx)
                        activeBlob = MochiBlob(bRect, corner)
                    }

                    // 目标胶囊在靠近磁吸时微微张大迎接，吞咽瞬间叠加果冻弹跳
                    val swellX = 1f + magnetNear * 0.045f + pulse * 0.075f
                    val swellY = 1f + magnetNear * 0.03f + pulse * 0.045f
                    val aw = baseA.width * swellX
                    val ah = baseA.height * swellY
                    val aRect = Rect(
                        left = baseA.center.x - aw / 2f,
                        top = baseA.center.y - ah / 2f,
                        right = baseA.center.x + aw / 2f,
                        bottom = baseA.center.y + ah / 2f,
                    )
                    val capsuleBlob = MochiBlob(aRect, ah / 2f)

                    val fuseFactor = if (activeBlob != null && near > 0f) maxOf(near, k) else 0f
                    val fusePx = fuseMaxPx * fuseFactor

                    // 底部胶囊轻量色影（原生 drawRoundRect 零着色器开销）
                    drawRoundRect(
                        color = capsuleShadowColor,
                        topLeft = Offset(aRect.left + 4f, aRect.top + softShadowOffsetY),
                        size = Size((aRect.width - 8f).coerceAtLeast(1f), aRect.height),
                        cornerRadius = CornerRadius(ah / 2f, ah / 2f),
                    )

                    if (activeBlob != null && fusePx > 0.5f) {
                        // 靠近/吸附阶段：用 MochiMetaballShadow.None 将 AGSL 包围盒缩到最紧凑（像素数降 75%），
                        // 只画紧邻的胶囊 + 液桥 + 面额球，兼顾灵动拉丝与 120fps 帧率
                        val frame = MochiMetaballFrame(
                            a = capsuleBlob,
                            b = activeBlob,
                            fuse = fusePx,
                        )
                        drawMochiMetaball(
                            mergedRenderer,
                            frame,
                            mergedColors,
                            MochiMetaballShadow.None,
                            smoothing = 1f,
                        )
                    } else {
                        // 分离 / 弹回 / 吞咽果冻回弹阶段：纯硬件 drawRoundRect（< 0.2ms），彻底消除 20ms 着色器掉帧
                        drawRoundRect(
                            color = capsuleFill,
                            topLeft = aRect.topLeft,
                            size = aRect.size,
                            cornerRadius = CornerRadius(ah / 2f, ah / 2f),
                        )
                        if (activeBlob != null) {
                            val bRect = activeBlob.rect
                            val cr = CornerRadius(activeBlob.cornerRadius, activeBlob.cornerRadius)
                            drawRoundRect(
                                color = softShadowColor,
                                topLeft = Offset(bRect.left, bRect.top + softShadowOffsetY),
                                size = bRect.size,
                                cornerRadius = cr,
                            )
                            drawRoundRect(
                                color = tokenFill,
                                topLeft = bRect.topLeft,
                                size = bRect.size,
                                cornerRadius = cr,
                            )
                        }
                    }
                },
        )

        // 顶层：底部主色金额胶囊文字（隔离重组域 + 跟随果冻吞咽微缩放）
        CapsuleCounterLabel(
            target = target,
            capsule = geometry.capsule,
            totalAmountProvider = totalAmountProvider,
            pulseProvider = { capsulePulse.value },
            amountStyle = amountStyle,
            contentColor = cs.onPrimary,
            density = density,
        )

        // 顶层：当前活动面额块的浮起文字（压在融球着色器之上，跟随磁吸偏移与吸入缩放）
        ActiveTokenLabel(
            denominations = denominations,
            geometry = geometry,
            activeIndexProvider = { activeIndex.intValue },
            draggingProvider = { dragging.value },
            dragProvider = ::currentDrag,
            absorbProvider = { absorb.value },
            appearProvider = { appear.value },
            fuseRangePx = fuseRangePx,
            style = tokenStyle,
            textColor = cs.onSurface,
            density = density,
        )
    }
}

@Composable
private fun RestingTokenLabel(
    value: Int,
    rect: Rect,
    idx: Int,
    activeIndexProvider: () -> Int,
    maxAmount: Int?,
    totalAmountProvider: () -> Int,
    style: TextStyle,
    textColor: Color,
    density: Density,
) {
    Box(
        modifier = Modifier
            .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .size(
                width = with(density) { rect.width.toDp() },
                height = with(density) { rect.height.toDp() },
            )
            .zIndex(0.5f)
            .graphicsLayer {
                val active = activeIndexProvider() == idx
                val exceeds = maxAmount != null && totalAmountProvider() + value > maxAmount
                alpha = when {
                    active -> 0f
                    exceeds -> 0.36f
                    else -> 1f
                }
            }
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "+$value",
            style = style,
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun ActiveTokenLabel(
    denominations: List<Int>,
    geometry: RechargeStageGeometry,
    activeIndexProvider: () -> Int,
    draggingProvider: () -> Boolean,
    dragProvider: () -> Offset,
    absorbProvider: () -> Float,
    appearProvider: () -> Float,
    fuseRangePx: Float,
    style: TextStyle,
    textColor: Color,
    density: Density,
) {
    val active = activeIndexProvider()
    if (active !in denominations.indices) return
    val rect = geometry.tokens.getOrNull(active) ?: return
    val value = denominations[active]
    Box(
        modifier = Modifier
            .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .size(
                width = with(density) { rect.width.toDp() },
                height = with(density) { rect.height.toDp() },
            )
            .zIndex(3f)
            .graphicsLayer {
                val k = absorbProvider()
                val d = dragProvider()
                val aCenter = geometry.capsule.center
                val dragged = rect.translate(d)
                val rawNear = if (draggingProvider()) proximityFuse(geometry.capsule, dragged, fuseRangePx) else 0f
                val pull = if (draggingProvider()) rawNear * rawNear * MagneticPullFactor else 0f
                val pulledCenter = dragged.center + (aCenter - dragged.center) * pull
                val center = pulledCenter + (aCenter - pulledCenter) * k

                val appearScale = appearProvider().coerceAtLeast(0.01f)
                val targetSide = geometry.capsule.height * 0.92f
                val bw = (rect.width + (targetSide - rect.width) * k) * appearScale
                val bh = (rect.height + (targetSide - rect.height) * k) * appearScale
                val s = min(bw / rect.width, bh / rect.height).coerceAtLeast(0.01f)

                translationX = center.x - rect.center.x
                translationY = center.y - rect.center.y
                scaleX = s
                scaleY = s
                alpha = (1f - k * 2.4f).coerceIn(0f, 1f)
            }
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "+$value",
            style = style,
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun CapsuleCounterLabel(
    target: RechargeTarget,
    capsule: Rect,
    totalAmountProvider: () -> Int,
    pulseProvider: () -> Float,
    amountStyle: TextStyle,
    contentColor: Color,
    density: Density,
) {
    val totalAmount = totalAmountProvider()
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    capsule.left.roundToInt(),
                    capsule.top.roundToInt(),
                )
            }
            .size(
                width = with(density) { capsule.width.toDp() },
                height = with(density) { capsule.height.toDp() },
            )
            .zIndex(2f)
            .graphicsLayer {
                val p = pulseProvider()
                val s = 1f + p * 0.055f
                scaleX = s
                scaleY = s
            }
            .semantics { contentDescription = "当前组合金额 $totalAmount 元" },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LitIcon(
                name = if (target == RechargeTarget.Card) LitIcons.Card else LitIcons.Power,
                tint = contentColor,
                size = 20.dp,
                filled = true,
            )
            RollingAmountText(
                amount = totalAmount,
                style = amountStyle,
                color = contentColor,
            )
        }
    }
}

/**
 * 零模糊、零离屏 FBO 的等宽数字滚动器。
 *
 * `MochiCounterText` 内部对每位数字开了 `.mochiBlur(continuous = true)`，在 OpenGL 渲染管线上
 * 吸附变数瞬间会连续生成新半径的 `RenderEffect` 触发 Skia 现场编着色器（实测 250ms 冻帧）。
 * 这里改为纯矢量平移 + 淡入淡出弹簧滚动，观感同样利落且零掉帧。
 */
@Composable
private fun RollingAmountText(
    amount: Int,
    style: TextStyle,
    color: Color,
) {
    val lastAmount = remember { mutableIntStateOf(amount) }
    val direction = if (amount >= lastAmount.intValue) 1 else -1
    SideEffect { lastAmount.intValue = amount }

    val tabularStyle = remember(style) { style.copy(fontFeatureSettings = "tnum") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "¥ ",
            style = tabularStyle,
            color = color,
            maxLines = 1,
        )
        AnimatedContent(
            targetState = amount,
            transitionSpec = {
                val enter = slideInVertically(
                    animationSpec = AmountRollSpring,
                    initialOffsetY = { full -> if (direction >= 0) full / 2 else -full / 2 },
                ) + fadeIn(animationSpec = AmountFadeSpring)
                val exit = slideOutVertically(
                    animationSpec = AmountRollSpring,
                    targetOffsetY = { full -> if (direction >= 0) -full / 2 else full / 2 },
                ) + fadeOut(animationSpec = AmountFadeSpring)
                (enter togetherWith exit).using(SizeTransform(clip = false))
            },
            label = "recharge-amount-roll",
        ) { value ->
            Text(
                text = value.toString(),
                style = tabularStyle,
                color = color,
                maxLines = 1,
            )
        }
    }
}

private data class RechargeStageGeometry(
    val capsule: Rect,
    val tokens: List<Rect>,
    val tokenCornerPx: Float,
    val capsuleCornerPx: Float,
)

private fun computeRechargeStageGeometry(
    width: Float,
    height: Float,
    count: Int,
    density: Density,
): RechargeStageGeometry = with(density) {
    val hPad = StageHorizontalPadding.toPx()
    val topPad = StageTopPadding.toPx()
    val colGap = TokenColumnGap.toPx()
    val rowGap = TokenRowGap.toPx()
    val tokenH = TokenHeight.toPx()
    val cols = 3
    val tokenW = ((width - hPad * 2f - colGap * (cols - 1)) / cols).coerceAtLeast(1f)
    val tokenCornerPx = TokenCorner.toPx().coerceAtMost(min(tokenW, tokenH) / 2f)

    val tokens = List(count) { idx ->
        val row = idx / cols
        val col = idx % cols
        val left = hPad + col * (tokenW + colGap)
        val top = topPad + row * (tokenH + rowGap)
        Rect(Offset(left, top), Size(tokenW, tokenH))
    }

    val capsuleW = min(CapsuleMaxWidth.toPx(), (width - hPad * 2f).coerceAtLeast(120.dp.toPx()))
    val capsuleH = CapsuleHeight.toPx()
    val capsuleBottomPad = CapsuleBottomPadding.toPx()
    val capsule = Rect(
        offset = Offset((width - capsuleW) / 2f, (height - capsuleBottomPad - capsuleH).coerceAtLeast(0f)),
        size = Size(capsuleW, capsuleH),
    )
    RechargeStageGeometry(
        capsule = capsule,
        tokens = tokens,
        tokenCornerPx = tokenCornerPx,
        capsuleCornerPx = capsuleH / 2f,
    )
}

private val StageHeight = 264.dp
private val StageHorizontalPadding = 14.dp
private val StageTopPadding = 14.dp
private val TokenColumnGap = 10.dp
private val TokenRowGap = 10.dp
private val TokenHeight = 52.dp
private val TokenCorner = 26.dp
private val CapsuleMaxWidth = 220.dp
private val CapsuleHeight = 56.dp
private val CapsuleBottomPadding = 18.dp
private val FuseRange = 64.dp
private val FuseMax = 36.dp
private const val SnapThreshold = 0.38f
private const val MagneticPullFactor = 0.30f

private val AbsorbTween = tween<Float>(durationMillis = 165, easing = FastOutSlowInEasing)
private val AppearSpring = mochiSpring<Float>(durationMillis = 340, bounce = 0.35, visibilityThreshold = 0.015f)
private val GulpSpring = mochiSpring<Float>(durationMillis = 300, bounce = 0.45, visibilityThreshold = 0.01f)
private val ReturnSpring = mochiSpring<Offset>(340, bounce = 0.26)
private val AmountRollSpring = mochiSpring<IntOffset>(durationMillis = 220, bounce = 0.16)
private val AmountFadeSpring = mochiSpring<Float>(durationMillis = 160, bounce = 0.0)
