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
import com.luolit.app.core.designsystem.theme.LitSeedColor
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
 * 现在：深浅由**应用自己的外观偏好**决定，颜色由 [toMochiColorScheme] 从种子色生成
 * —— 也就是界面用的那同一份。
 *
 * 深浅读的是 [PreferenceStore.resolvedDark]（界面已经算好的结果），**不是**小组件自己
 * 去判断系统深不深。这一句原来踩过坑：小组件的后台渲染路径上
 * `applicationContext.resources.configuration.uiMode` 不可靠，「跟随系统 + 系统深色」
 * 会读出浅色，桌面卡片一直是白的；显式选「深色」又正常。差别只在「谁来判系统深浅」。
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

        /** 读偏好决定深浅，再按同一套规则生成配色。一次渲染只调一次。 */
        fun of(context: Context): WidgetColors {
            val store = PreferenceStore(context)
            val palette = LitPalette(
                dark = store.resolvedDarkOrNull ?: fallbackDark(store, context),
                dynamicColor = store.dynamicColor,
                // 小组件一直用固定种子色（拿不到壁纸色），所以这里必须读用户选的主题色，
                // 否则界面换了色、桌面还是洛理蓝
                seed = store.themeSeed.takeIf { it != 0L }?.let { Color(it.toInt()) } ?: LitSeedColor,
            )
            return WidgetColors(palette.dark, palette.toMochiColorScheme())
        }

        /**
         * 连偏好都读不出来时的兜底：浅色、不跟壁纸取色。
         *
         * 存在的理由不是「怕 SharedPreferences 抛异常」，而是**渲染路径上不能没有颜色** ——
         * 没有 `WidgetColors` 就没法 `provideContent`，整张卡片会停在加载占位上，
         * 用户看到的就是一块空白。宁可配色不对，也要有内容。
         */
        fun fallback(): WidgetColors =
            WidgetColors(dark = false, scheme = LitPalette(dark = false, dynamicColor = false).toMochiColorScheme())

        /**
         * 界面还没写过 `resolvedDark` 时的兜底：只有这种情况才自己判断系统深浅。
         *
         * 正常路径不会走到这里 —— [com.luolit.app.data.settings.AppearanceController]
         * 构造时就会写一次。会走到的情况是「进程只为渲染卡片被拉起」，那时没有
         * 界面帮忙判断，只能自己读资源配置；就算这里读得不准，用户一打开 App
         * 就会被纠正过来。
         */
        private fun fallbackDark(store: PreferenceStore, context: Context): Boolean {
            if (store.themeMode.trim().equals("dark", ignoreCase = true)) return true
            val nightMask = context.applicationContext.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK
            return nightMask == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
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