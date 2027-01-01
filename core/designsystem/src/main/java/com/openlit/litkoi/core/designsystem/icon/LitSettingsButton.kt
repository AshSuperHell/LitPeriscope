package com.openlit.litkoi.core.designsystem.icon

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ui.feice.mochi.basic.MochiBarIconButton

@Composable
fun LitSettingsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MochiBarIconButton(
        onClick = onClick,
        modifier = modifier,
        contentKey = "open-settings",
        navId = "settings",
    ) {
        LitIcon(name = LitIcons.Settings, contentDescription = "设置")
    }
}