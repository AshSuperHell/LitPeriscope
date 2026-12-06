package com.luolit.app.feature.overview

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import ui.feice.mochi.anim.MochiMotions
import ui.feice.mochi.anim.mochiSpring
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiCounterText
import ui.feice.mochi.effect.glow.MochiGlowDefaults
import ui.feice.mochi.effect.glow.rememberMochiGlowState
import ui.feice.mochi.effect.metaball.MochiBlob
import ui.feice.mochi.effect.metaball.MochiMetaballColors
import ui.feice.mochi.effect.metaball.MochiMetaballFrame
import ui.feice.mochi.effect.metaball.drawMochiMetaball
import ui.feice.mochi.effect.metaball.proximityFuse
import ui.feice.mochi.effect.metaball.rememberMochiMetaballRenderer
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.utils.MochiHapticProfile
import ui.feice.mochi.utils.rememberMochiHaptics

/**
 * 融球拖动金额组合舞台：仿照 `mochi-compose` 官方「融球连接」实现。
 *
 * - 上方两行三列摆放 `1 / 5 / 10 / 20 / 50 / 100` 六枚面额块，下方是当前累计金额胶囊；
 * - 按住任意面额块拖向金额胶囊时，该面额块交给 `drawMochiMetaball` 与目标胶囊共用一套 AGSL 融球着色器，
 *   带上按压高光（[rememberMochiGlowState]）、浮起阴影与靠近时的黏连液桥（[proximityFuse]）；
 * - 越过吸附阈值轻震提示，松手后按 [AbsorbSpring] 吸入胶囊、触发确认震动并让 [MochiCounterText] 滚轮递增，
 *   随后原槽位按 [AppearSpring] 弹性弹出新面额块，可连续组合任意金额；
 * - 轻点面额块也会触发同一套飞入融球吸入动画，兼顾单手快速连点；
 * - 拖动与动画进度仅在 `drawBehind` 与 `graphicsLayer` 阶段读取，全程零重组。
 */
@Composable
internal fun LitRechargeMetaballStage(
    target: RechargeTarget,
    denominations: List<Int>,
    totalAmount: Int,
    maxAmount: Int?,
    enabled: Boolean,
    onAdd: (Int) -> Unit,
    onExceedLimit: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val shadows = MochiTheme.shadows
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptics = rememberMochiHaptics(MochiHapticProfile.IosLike)
    val renderer = rememberMochiMetaballRenderer()

    val currentTotal by rememberUpdatedState(totalAmount)
    val currentMax by rememberUpdatedState(maxAmount)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnAdd by rememberUpdatedState(onAdd)
    val currentOnExceedLimit by rememberUpdatedState(onExceedLimit)

    val pointerState = remember { mutableStateOf(Offset.Zero) }
    val glow = rememberMochiGlowState(pointer = { pointerState.value })
    val activeIndex = remember { mutableIntStateOf(-1) }
    val dragging = remember { mutableStateOf(false) }
    val dragTarget = remember { mutableStateOf(Offset.Zero) }
    val dragAnim = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val absorb = remember { Animatable(0f) }
    val appear = remember { Animatable(1f) }
    val settleJobRef = remember { arrayOfNulls<Job>(1) }

    DisposableEffect(Unit) {
        onDispose { settleJobRef[0]?.cancel() }
    }

    val colors = remember(cs.secondaryContainer, cs.tertiaryContainer, cs.shadow) {
        MochiMetaballColors(a = cs.secondaryContainer, b = cs.tertiaryContainer, shadow = cs.shadow)
    }
    val shadow = remember(shadows, density, cs.isDark) { shadows.floating.resolve(density, cs.isDark) }
    val fuseRangePx = with(density) { FuseRange.toPx() }
    val fuseMaxPx = with(density) { FuseMax.toPx() }
    val slotStrokePx = with(density) { 1.dp.toPx() }
    val tokenStyle = remember(ts.titleMedium) { emph(ts.titleMedium, FontWeight.SemiBold) }
    val amountStyle = remember(ts.titleLarge) { emph(ts.titleLarge, FontWeight.SemiBold) }
    val amountFormat = remember { { v: Long -> "¥ $v" } }
    val ghostFill = cs.surfaceContainerHighest.copy(alpha = if (cs.isDark) 0.35f else 0.48f)
    val ghostStroke = cs.outlineVariant.copy(alpha = if (cs.isDark) 0.42f else 0.55f)
    val restingFill = cs.tertiaryContainer
    val restingStroke = cs.outlineVariant.copy(alpha = if (cs.isDark) 0.24f else 0.16f)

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

        // 底层：静止面额块的底板 + 当前拖起槽位的虚影底槽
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
                                color = restingFill,
                                topLeft = rect.topLeft,
                                size = rect.size,
                                cornerRadius = tokenRadius,
                            )
                            drawRoundRect(
                                color = restingStroke,
                                topLeft = rect.topLeft,
                                size = rect.size,
                                cornerRadius = tokenRadius,
                                style = Stroke(width = slotStrokePx),
                            )
                        }
                    }
                },
        )

        // 中层：手势捕获 + 官方 AGSL 融球渲染器（浮在静止面额块与文字之上，拖过时自然遮挡并投下浮起阴影）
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

                        // 正在播上一枚的回弹/弹出尾声时，允许无缝打断直接抓起下一枚，连点或连拖更跟手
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
                        pointerState.value = down.position
                        scope.launch {
                            dragAnim.stop()
                            dragAnim.snapTo(Offset.Zero)
                            absorb.snapTo(0f)
                            appear.snapTo(1f)
                            glow.press(
                                radius = MochiGlowDefaults.radius(b0.size, this@pointerInput),
                                intensity = MochiGlowDefaults.SurfaceIntensity,
                            )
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
                            pointerState.value = change.position
                            change.consume()

                            val totalTravel = change.position - down.position
                            val distSq = totalTravel.x * totalTravel.x + totalTravel.y * totalTravel.y
                            if (distSq > maxTravelSq) maxTravelSq = distSq

                            val nearNow = proximityFuse(geometry.capsule, b0.translate(dragTarget.value), fuseRangePx)
                            if (nearNow > 0.5f && !crossedThreshold) {
                                haptics.tick()
                                crossedThreshold = true
                            } else if (nearNow < 0.35f) {
                                crossedThreshold = false
                            }
                        }

                        val finalDrag = dragTarget.value
                        val touchSlop = viewConfiguration.touchSlop
                        val isTap = maxTravelSq <= touchSlop * touchSlop
                        val near = proximityFuse(geometry.capsule, b0.translate(finalDrag), fuseRangePx)
                        val denomination = denominations[hitIndex]
                        val limit = currentMax
                        val wouldExceed = limit != null && currentTotal + denomination > limit

                        val job = scope.launch {
                            glow.release()
                            dragAnim.snapTo(finalDrag)
                            dragging.value = false
                            val shouldAbsorb = (isTap || near > 0.5f) && !wouldExceed
                            if (shouldAbsorb) {
                                absorb.animateTo(1f, AbsorbSpring)
                                haptics.confirm()
                                currentOnAdd(denomination)
                                dragAnim.snapTo(Offset.Zero)
                                dragTarget.value = Offset.Zero
                                appear.snapTo(0f)
                                absorb.snapTo(0f)
                                appear.animateTo(1f, AppearSpring)
                            } else {
                                if ((isTap || near > 0.5f) && wouldExceed) {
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
                    val a = geometry.capsule
                    val capsuleBlob = MochiBlob(a, geometry.capsuleCornerPx)
                    val frame = if (active in geometry.tokens.indices) {
                        val b0 = geometry.tokens[active]
                        val k = absorb.value
                        val appearScale = appear.value.coerceAtLeast(0.01f)
                        val dragged = b0.translate(currentDrag())
                        val center = dragged.center + (a.center - dragged.center) * k
                        val targetSide = min(b0.height, a.height) * 0.72f
                        val bw = (b0.width + (targetSide - b0.width) * k) * appearScale
                        val bh = (b0.height + (targetSide - b0.height) * k) * appearScale
                        val b = Rect(
                            left = center.x - bw / 2f,
                            top = center.y - bh / 2f,
                            right = center.x + bw / 2f,
                            bottom = center.y + bh / 2f,
                        )
                        val maxCorner = min(bw, bh) / 2f
                        val corner = (geometry.tokenCornerPx + (maxCorner - geometry.tokenCornerPx) * k)
                            .coerceAtMost(maxCorner)
                        val near = proximityFuse(a, b, fuseRangePx)
                        val fuseFactor = if (near > 0f) maxOf(near, k) else 0f
                        MochiMetaballFrame(
                            a = capsuleBlob,
                            b = MochiBlob(b, corner),
                            fuse = fuseMaxPx * fuseFactor,
                        )
                    } else {
                        MochiMetaballFrame(
                            a = capsuleBlob,
                            b = capsuleBlob,
                            fuse = 0f,
                        )
                    }
                    drawMochiMetaball(renderer, frame, colors, shadow, smoothing = 1f, glow = glow)
                },
        )

        // 顶层：底部目标金额胶囊文字（图标 + 官方滚轮计数器）
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        geometry.capsule.left.roundToInt(),
                        geometry.capsule.top.roundToInt(),
                    )
                }
                .size(
                    width = with(density) { geometry.capsule.width.toDp() },
                    height = with(density) { geometry.capsule.height.toDp() },
                )
                .zIndex(2f)
                .semantics { contentDescription = "当前组合金额 $totalAmount 元" },
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LitIcon(
                    name = if (target == RechargeTarget.Card) LitIcons.Card else LitIcons.Power,
                    tint = cs.onSecondaryContainer,
                    size = 20.dp,
                    filled = true,
                )
                MochiCounterText(
                    value = totalAmount.toLong(),
                    style = amountStyle,
                    color = cs.onSecondaryContainer,
                    format = amountFormat,
                )
            }
        }

        // 六枚面额块文字层：静止面额在融球层之下（0.5f），活动面额在融球层之上（3f）并跟随位移动画
        denominations.forEachIndexed { idx, value ->
            val rect = geometry.tokens.getOrNull(idx) ?: return@forEachIndexed
            val exceeds = maxAmount != null && totalAmount + value > maxAmount
            val isActive = activeIndex.intValue == idx
            val labelColor = cs.onTertiaryContainer.copy(alpha = if (exceeds) 0.38f else 1f)
            Box(
                modifier = Modifier
                    .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                    .size(
                        width = with(density) { rect.width.toDp() },
                        height = with(density) { rect.height.toDp() },
                    )
                    .zIndex(if (isActive) 3f else 0.5f)
                    .graphicsLayer {
                        if (activeIndex.intValue == idx) {
                            val k = absorb.value
                            val d = currentDrag()
                            val aCenter = geometry.capsule.center
                            val appearScale = appear.value.coerceAtLeast(0.01f)
                            val targetSide = min(rect.height, geometry.capsule.height) * 0.72f
                            val bw = (rect.width + (targetSide - rect.width) * k) * appearScale
                            val bh = (rect.height + (targetSide - rect.height) * k) * appearScale
                            val s = min(bw / rect.width, bh / rect.height).coerceAtLeast(0.01f)
                            translationX = d.x * (1f - k) + (aCenter.x - rect.center.x) * k
                            translationY = d.y * (1f - k) + (aCenter.y - rect.center.y) * k
                            scaleX = s
                            scaleY = s
                            alpha = (1f - k * 2.5f).coerceIn(0f, 1f)
                        } else {
                            translationX = 0f
                            translationY = 0f
                            scaleX = 1f
                            scaleY = 1f
                            alpha = 1f
                        }
                    }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "+$value",
                    style = tokenStyle,
                    color = labelColor,
                    maxLines = 1,
                )
            }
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

private val StageHeight = 284.dp
private val StageHorizontalPadding = 14.dp
private val StageTopPadding = 16.dp
private val TokenColumnGap = 10.dp
private val TokenRowGap = 10.dp
private val TokenHeight = 54.dp
private val TokenCorner = 18.dp
private val CapsuleMaxWidth = 224.dp
private val CapsuleHeight = 58.dp
private val CapsuleBottomPadding = 18.dp
private val FuseRange = 52.dp
private val FuseMax = 28.dp

private val AbsorbSpring = MochiMotions.responseSpring(0.32f, 1f)
private val AppearSpring = MochiMotions.responseSpring(0.4f, 0.62f)
private val ReturnSpring = mochiSpring<Offset>(400, bounce = 0.25)
