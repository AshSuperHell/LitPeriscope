package com.luolit.app.feature.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiPopoverButton
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme
import kotlin.math.roundToInt

@Composable
internal fun TaskSpectrumField(color: Color, onColorChange: (Color) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val scheme = MochiTheme.colorScheme
    MochiPopoverButton(
        expanded = open,
        onExpandedChange = { open = it },
        popover = { TaskSpectrum(color, onColorChange) },
        modifier = Modifier.semantics { contentDescription = "选择任务颜色" },
        behavior = MochiDropdownDefaults.behavior(align = MochiAlign.End),
        width = 260.dp,
        buttonMinHeight = 38.dp,
        buttonPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Box(Modifier.size(23.dp).clip(CircleShape).background(color).border(1.dp, scheme.outlineVariant, CircleShape))
    }
}

@Composable
private fun TaskSpectrum(color: Color, onPick: (Color) -> Unit) {
    val initial = remember { FloatArray(3).also { ColorUtils.colorToHSL(color.toArgb(), it) } }
    var hue by remember { mutableFloatStateOf(initial[0]) }
    var saturation by remember { mutableFloatStateOf(initial[1]) }
    var lightness by remember { mutableFloatStateOf(initial[2]) }
    val apply by rememberUpdatedState(onPick)
    val currentColor = { Color.hsl(hue, saturation, lightness) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(12.dp))
                .semantics { contentDescription = "HSL 色谱，横向调色相，纵向调亮度" }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        fun choose(position: Offset) {
                            hue = (position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) * 359.999f
                            lightness = 1f - (position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        }
                        down.consume()
                        choose(down.position)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            choose(change.position)
                            change.consume()
                            if (!change.pressed) {
                                apply(currentColor())
                                break
                            }
                        }
                    }
                }
                .drawWithCache {
                    val horizontal = Brush.horizontalGradient((0..6).map { Color.hsl((it % 6) * 60f, saturation, .5f) })
                    val vertical = Brush.verticalGradient(
                        0f to Color.White, .5f to Color.Transparent, 1f to Color.Black,
                    )
                    val radius = 6.dp.toPx()
                    onDrawBehind {
                        drawRect(horizontal)
                        drawRect(vertical)
                        val point = Offset(
                            (size.width * hue / 360f).coerceIn(radius, maxOf(radius, size.width - radius)),
                            (size.height * (1 - lightness)).coerceIn(radius, maxOf(radius, size.height - radius)),
                        )
                        drawCircle(Color.Black, radius, point, style = Stroke(3.dp.toPx()))
                        drawCircle(Color.White, radius, point, style = Stroke(1.5.dp.toPx()))
                    }
                },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("饱和度", style = MochiTheme.textStyles.labelSmall)
            Text("${(saturation * 100).roundToInt()}%", style = MochiTheme.textStyles.labelSmall)
        }
        MochiSlider(
            value = saturation,
            onValueChange = { saturation = it },
            onValueChangeFinished = { apply(currentColor()) },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "饱和度" },
        )
    }
}
