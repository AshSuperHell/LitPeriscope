package com.luolit.app.core.designsystem.theme

import android.os.Build
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 全应用共享的间距阶梯，页面不得再出现魔法数字。 */
data class Spacing(
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 20.dp,
    val xxl: Dp = 24.dp,
    val xxxl: Dp = 32.dp,
)

val LocalSpacing = staticCompositionLocalOf { Spacing() }

object LitTheme {
    val spacing: Spacing
        @Composable get() = LocalSpacing.current
}

/**
 * 新原生界面的唯一主题入口。
 *
 * - Android 12+ 默认跟随壁纸取色；
 * - 低版本回退到品牌色板；
 * - 动效固定使用 M3 Expressive 的 MotionScheme，各页面不再自行定义 spring 曲线。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LitTheme(
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> LitColorSchemes.Dark
        else -> LitColorSchemes.Light
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        shapes = LitShapes,
        typography = LitTypography,
    ) {
        CompositionLocalProvider(LocalSpacing provides Spacing(), content = content)
    }
}
