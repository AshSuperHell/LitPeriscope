package com.luolit.app.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.MochiIcon

/** 用 Mochi 的图标槽位渲染 Material 图标，保证尺寸与颜色跟随所在容器。 */
@Composable
fun LitIcon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    MochiIcon(
        key = imageVector.name,
        modifier = modifier,
        tint = tint,
        contentDescription = contentDescription,
        fallback = { fallbackModifier ->
            Image(
                painter = rememberVectorPainter(imageVector),
                contentDescription = contentDescription,
                modifier = fallbackModifier,
                colorFilter = ColorFilter.tint(tint),
            )
        },
    )
}
