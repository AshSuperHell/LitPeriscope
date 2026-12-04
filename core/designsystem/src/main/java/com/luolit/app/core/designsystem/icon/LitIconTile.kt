package com.luolit.app.core.designsystem.icon

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

/**
 * 列表行首的图标块：「设置」App 那种彩色方块，28×28、连续圆角，图标是实心版。
 *
 * 尺寸和圆角取 Mochi 列表行首的槽位（[MochiListDefaults.LeadingSize] / [MochiListDefaults.LeadingCorner]），
 * 所以配 [ui.feice.mochi.list.MochiListLeadingStyle.Tile] 用，位置和文字对齐由列表自己算。
 *
 * 同一个分组用同一个 [container] 色调；没有语义色调的普通行用默认的中性色。
 */
@Composable
fun LitIconTile(
    name: String,
    modifier: Modifier = Modifier,
    container: Color = MochiTheme.colorScheme.surfaceContainerHighest,
    content: Color = MochiTheme.colorScheme.onSurfaceVariant,
    size: Dp = MochiListDefaults.LeadingSize,
) {
    val shape = remember(size) { MochiRoundedRectangle(MochiListDefaults.LeadingCorner) }
    Box(
        modifier = modifier.size(size).background(container, shape),
        contentAlignment = Alignment.Center,
    ) {
        LitIcon(
            name = name,
            tint = content,
            size = size * 0.6f,
            filled = true,
        )
    }
}
