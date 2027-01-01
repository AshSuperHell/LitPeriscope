package com.openlit.litkoi.core.designsystem.icon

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
