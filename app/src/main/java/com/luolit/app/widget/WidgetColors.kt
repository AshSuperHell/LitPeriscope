package com.luolit.app.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.background
import androidx.glance.appwidget.cornerRadius
import androidx.glance.unit.ColorProvider
import com.luolit.app.core.data.pref.PreferenceStore
import com.luolit.app.core.designsystem.theme.CoursePalette
import com.luolit.app.core.designsystem.theme.LitPalette
import com.luolit.app.core.designsystem.theme.toMochiColorScheme
import ui.feice.mochi.theme.MochiColorScheme

/**
 * 桌面小组件的配色。
 *
 * **这里不定义任何颜色值** —— 所有颜色都从 Mochi 的配色方案里取，和界面同一套。
 * 以前小组件有两份手写 XML（`values` / `values-night`），结果是：
 *
 * 1. 它跟着**系统**深色走，而 App 允许独立选浅色 / 深色。系统深色 + App 浅色时，
 *    桌面是黑卡片，点进去是白底 —— 看起来像两个应用。
 * 2. 它是一套独立的色号，跟 Mochi 的主题色没有任何关系。改一次品牌色要改两处。
 *
 * 现在：深浅由**应用自己的外观偏好**决定（[PreferenceStore.themeMode]），
 * 颜色由 [toMochiColorScheme] 从种子色生成 —— 也就是界面用的那同一份。
 *
 * 代价：小组件跑在 `RemoteViews` 上，没有 Compose 运行时，取不到
 * `MochiTheme.colorScheme`，所以这里自己调一次生成函数。生成规则只有唯一一处
 * （`LitPalette.toMochiColorScheme`），界面和小组件不会走散。
 */
internal class WidgetColors private constructor(
    /** 当前是否深色。课程色板也要按它选。 */
    val dark: Boolean,
    private val scheme: MochiColorScheme,
) {

    /**
     * 卡片底色。
     *
     * 用 `surfaceContainerLow` 而不是 `surface`：桌面上卡片本身需要从壁纸上「浮」起来一层，
     * `surface` 在浅色下几乎和壁纸同色，会看不出边界。
     */
    val card: ColorProvider = scheme.surfaceContainerLow.provider()

    /** 课程行底色：卡片内再抬一层。 */
    val row: ColorProvider = scheme.surfaceContainerHighest.provider()

    /** 正在上课的行：主色淡染，一眼能挑出来。 */
    val rowOngoing: ColorProvider = scheme.primaryContainer.provider()

    /** 已下课的行：压回背景，不抢注意力。 */
    val rowEnded: ColorProvider = scheme.surfaceContainer.provider()

    val textPrimary: ColorProvider = scheme.onSurface.provider()
    val textOngoing: ColorProvider = scheme.onPrimaryContainer.provider()
    val textSecondary: ColorProvider = scheme.onSurfaceVariant.provider()
    val textEnded: ColorProvider = scheme.onSurfaceVariant.provider()

    /** 紧凑尺寸里的「N 节」这类强调数字。 */
    val accent: ColorProvider = scheme.primary.provider()

    /**
     * 课程色条。
     *
     * [index] 是 `WidgetRows.Row.toneIndex`（1 起）。色板和课表页是同一个对象，
     * 所以同一门课在桌面和 App 里是同一个颜色。
     */
    fun tone(index: Int): ColorProvider = CoursePalette.tint(index - 1, dark).provider()

    companion object {

        /** 带缓存的构造：一次渲染会取十几个颜色，没必要每次重算整份配色。 */
        fun of(context: Context): WidgetColors {
            val store = PreferenceStore(context)
            val palette = LitPalette(
                dark = resolveDark(context, store),
                dynamicColor = store.dynamicColor,
            )
            return WidgetColors(palette.dark, palette.toMochiColorScheme())
        }

        /**
         * 把 `themeMode` 翻成「此刻深不深」。
         *
         * 和 `AppearanceController.read` 是同一个规则，但这里不能直接用它 ——
         * 那是个 `AppearanceController` 的静态方法，要一个完整的 `Store`。
         * 小组件只需要这一个字段，不该为了它把整个数据层拉起来。
         *
         * 注意**读不到值时的兜底**：偏好没迁移过（空串）时按浅色处理，
         * 和界面的默认值一致（见 `AppearanceController.loadThemeMode`）。
         */
        private fun resolveDark(context: Context, store: PreferenceStore): Boolean =
            when (store.themeMode.trim().lowercase()) {
                "dark" -> true
                "system" -> systemDark(context)
                // 空串 = 还没迁移过；界面此时也会落到浅色
                else -> false
            }

        /** 系统是否深色。只在 `themeMode = System` 时用得上。 */
        private fun systemDark(context: Context): Boolean =
            (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
    }
}

/** Compose 的 `Color` 直接就能做 Glance 的 `ColorProvider`，不用绕到资源 id。 */
private fun Color.provider(): ColorProvider = ColorProvider(this)

/**
 * 小组件卡片的圆角。
 *
 * 和 Mochi 列表卡片的 `sectionCorner`（26dp）同值。以前写死 20dp，
 * 桌面卡片比 App 里的卡片尖一档，摆在一起看得出不是一个东西。
 */
internal val WidgetCorner = 26.dp

/** 套上卡片底色与圆角。 */
internal fun GlanceModifier.widgetCard(color: ColorProvider): GlanceModifier =
    background(color).cornerRadius(WidgetCorner)