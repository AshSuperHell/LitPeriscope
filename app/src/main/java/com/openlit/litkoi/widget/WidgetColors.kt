package com.openlit.litkoi.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.background
import androidx.glance.appwidget.cornerRadius
import androidx.glance.unit.ColorProvider
import com.openlit.litkoi.core.data.pref.PreferenceStore
import com.openlit.litkoi.core.designsystem.theme.CoursePalette
import com.openlit.litkoi.core.designsystem.theme.LitPalette
import com.openlit.litkoi.core.designsystem.theme.toMochiColorScheme
import ui.feice.mochi.theme.MochiColorScheme

//系统深色 + App 浅色时，桌面是黑卡片，点进去是白底，看起来像两个应用。
internal class WidgetColors private constructor(
    val dark: Boolean,
    private val scheme: MochiColorScheme,
) {

    val card: ColorProvider = scheme.surfaceContainerLow.provider()

    val row: ColorProvider = scheme.surfaceContainerHighest.provider()

    val rowOngoing: ColorProvider = scheme.primaryContainer.provider()

    val rowEnded: ColorProvider = scheme.surfaceContainer.provider()

    val textPrimary: ColorProvider = scheme.onSurface.provider()
    val textOngoing: ColorProvider = scheme.onPrimaryContainer.provider()
    val textSecondary: ColorProvider = scheme.onSurfaceVariant.provider()
    val textEnded: ColorProvider = scheme.onSurfaceVariant.provider()

    val accent: ColorProvider = scheme.primary.provider()

    fun tone(index: Int): ColorProvider = CoursePalette.tint(index - 1, dark).provider()

    companion object {

        fun of(context: Context): WidgetColors {
            val store = PreferenceStore(context)
            val palette = LitPalette(
                dark = store.resolvedDarkOrNull ?: fallbackDark(store, context),
                dynamicColor = store.dynamicColor,
                seed = store.themeSeed,
            )
            return WidgetColors(palette.dark, palette.toMochiColorScheme())
        }

        //无界面进程也可能渲染小组件，WidgetColors 必须能自己给颜色，否则卡片停在加载占位。
        fun fallback(): WidgetColors =
            WidgetColors(dark = false, scheme = LitPalette(dark = false, dynamicColor = false).toMochiColorScheme())

        //后台渲染进程读 uiMode 不可靠，回落值即使用错，用户打开 App 后也会被纠正。
        private fun fallbackDark(store: PreferenceStore, context: Context): Boolean {
            if (store.themeMode.trim().equals("dark", ignoreCase = true)) return true
            val nightMask = context.applicationContext.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK
            return nightMask == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
    }
}

private fun Color.provider(): ColorProvider = ColorProvider(this)

internal val WidgetCorner = 26.dp

internal fun GlanceModifier.widgetCard(color: ColorProvider): GlanceModifier =
    background(color).cornerRadius(WidgetCorner)