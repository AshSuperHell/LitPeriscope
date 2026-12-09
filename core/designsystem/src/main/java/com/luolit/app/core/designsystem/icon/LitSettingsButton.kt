package com.luolit.app.core.designsystem.icon

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ui.feice.mochi.basic.MochiBarIconButton

/**
 * 标题栏右上角的设置入口。
 *
 * **设置不在底部标签栏**：它是低频页，占一个常驻标签位不划算 —— 每个标签都能更宽、
 * 更好点。但它又必须每个一级页面都够得着，否则用户从课表想改外观得先回概览。
 *
 * 放在 `core:designsystem` 而不是各页面各写一遍，是因为几个一级页面要长得一模一样：
 * 同一个齿轮、同一句读屏文案、同一个 `contentKey`（UI 测试与自动化按它找按钮）。
 * 各写一份迟早会出现「概览是齿轮、课表是三个点」这类不一致。
 */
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