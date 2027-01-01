package com.openlit.litkoi.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

@Composable
fun LitStatusPill(
    text: String,
    color: Color = MochiTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
    container: Color? = null,
) {
    val scheme = MochiTheme.colorScheme
    val alpha = if (scheme.isDark) 0.22f else 0.13f
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(container ?: color.copy(alpha = alpha))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
fun LitCardTitle(text: String, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(scheme.surfaceContainerHigh)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}