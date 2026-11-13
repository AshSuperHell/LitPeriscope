package com.luolit.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors
import kotlinx.coroutines.delay

/**
 * 刷新按钮：**灵动岛式向左伸展**。
 *
 * | 状态 | 形态 | 能不能点 |
 * |---|---|---|
 * | Idle | ⟳ 旋转箭头（40x40 圆） | ✅ 点了**先转圈** |
 * | Busy | 转圈（40x40 圆） | ❌ 防连点 |
 * | Ok | ✓ 对号（40x40 圆） | ✅ 点了再转圈 |
 * | Warn | ⚠ 黄三角 + **向左伸展**出原因 | 展开中：❌；收起后：✅ |
 *
 * **向左伸展**像 iOS 灵动岛：按钮右边缘锚定，宽度从 40dp 向左长到「图标 + 文字」的宽度，
 * 内容（原因文案）从图标左边自然生长。`animateContentSize` 的 spring 缓动让它有重量感。
 *
 * 「展开中不能点」防止误触；「收起后能点」符合「点一下就是刷新」的直觉。
 */
sealed interface RefreshState {
    data object Idle : RefreshState
    data object Busy : RefreshState
    data object Ok : RefreshState
    data class Warn(val reason: String) : RefreshState
}

@Composable
fun RefreshAction(
    state: RefreshState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        when (state) {
            is RefreshState.Warn -> {
                expanded = true
                delay(3000)
                expanded = false
                delay(5000)
            }
            is RefreshState.Ok -> {
                expanded = false
                delay(2000)
            }
            else -> expanded = false
        }
    }

    val busy = state is RefreshState.Busy
    val clickable = !busy && !(state is RefreshState.Warn && expanded)
    val (bg, fg) = when {
        state is RefreshState.Ok -> LocalExtraColors.current.cardAlt to LocalExtraColors.current.success
        state is RefreshState.Warn -> WarnColor.copy(alpha = 0.18f) to WarnColor
        else -> LocalExtraColors.current.cardAlt to MaterialTheme.colorScheme.onSurfaceVariant
    }

    // 警告收起后缓慢摆动
    var wobble by remember { mutableStateOf(0f) }
    LaunchedEffect(state, expanded) {
        wobble = if (state is RefreshState.Warn && !expanded) 6f else 0f
    }

    // **Row 里文字在左、图标在右** —— 这样「向左伸展」就是文字从图标左边长出来。
    Row(
        modifier = modifier
            .height(Dim.actionSize)
            .clip(Dim.pillShape)
            .background(bg)
            .hapticClickable(enabled = clickable, onClick = onClick)
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 文字内容：展开时淡入，宽度随内容由 animateContentSize 平滑过渡
        AnimatedContent(
            targetState = expanded && state is RefreshState.Warn,
            transitionSpec = {
                fadeIn(tween(180)) togetherWith fadeOut(tween(90)) using
                    SizeTransform(clip = true)
            },
            label = "refreshReason",
        ) { shown ->
            if (shown) {
                Text(
                    (state as? RefreshState.Warn)?.reason ?: "",
                    style = MaterialTheme.typography.labelMedium,
                    color = fg,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = Dim.md),
                )
            } else {
                // 不展开时给 0 宽度占位，按钮看起来就是 40x40 的圆
                Box(Modifier.width(0.dp))
            }
        }
        // 图标固定 40x40 的圆心
        Box(Modifier.size(Dim.actionSize), contentAlignment = Alignment.Center) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                when {
                    busy -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    state is RefreshState.Ok -> CheckMark(tint = fg, modifier = Modifier.size(20.dp))
                    state is RefreshState.Warn -> WarningTriangle(tint = fg, modifier = Modifier.size(20.dp).rotate(wobble))
                    else -> RefreshIcon(tint = fg, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

private val WarnColor = Color(0xFFE0A11B)

@Composable
fun WarningTriangle(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(w / 2f, h * 0.08f)
            lineTo(w * 0.96f, h * 0.92f)
            lineTo(w * 0.04f, h * 0.92f)
            close()
        }
        drawPath(path, tint, style = Stroke(width = h * 0.14f, join = StrokeJoin.Round))
        drawLine(tint, androidx.compose.ui.geometry.Offset(w / 2f, h * 0.42f), androidx.compose.ui.geometry.Offset(w / 2f, h * 0.68f), strokeWidth = h * 0.12f, cap = StrokeCap.Round)
        drawCircle(tint, radius = h * 0.075f, center = androidx.compose.ui.geometry.Offset(w / 2f, h * 0.80f))
    }
}

@Composable
fun CheckMark(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = androidx.compose.ui.graphics.Path().apply {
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
 * 270° 弧 + 箭头三角贴在弧末端（210°）。**弧与三角都在 20x20 画布里居中绘制**，
 * 视觉上对称、不偏不倚。
 */
@Composable
fun RefreshIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val r = (minOf(w, h) * 0.36f)
        val cx = w / 2f
        val cy = h / 2f
        drawArc(
            color = tint,
            startAngle = -60f,
            sweepAngle = 270f,
            useCenter = false,
            style = Stroke(width = h * 0.13f, cap = StrokeCap.Round),
            topLeft = androidx.compose.ui.geometry.Offset(cx - r, cy - r),
            size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
        )
        val angle = 210.0
        val ax = cx + r * Math.cos(Math.toRadians(angle)).toFloat()
        val ay = cy + r * Math.sin(Math.toRadians(angle)).toFloat()
        val arrowW = w * 0.16f
        val arrowH = h * 0.18f
        val arrow = androidx.compose.ui.graphics.Path().apply {
            moveTo(ax, ay - arrowH)
            lineTo(ax + arrowW, ay + arrowH * 0.6f)
            lineTo(ax - arrowW, ay + arrowH * 0.6f)
            close()
        }
        drawPath(arrow, tint)
    }
}
