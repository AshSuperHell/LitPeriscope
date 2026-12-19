package com.luolit.app.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.theme.LocalMochiContentMaxWidth
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiGlassStyle
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.PaletteStyle
import ui.feice.mochi.theme.ThemeController
import ui.feice.mochi.theme.defaultTextStyles
import ui.feice.mochi.theme.mochiGlassMaterials
import ui.feice.mochi.theme.withSerifDisplay

/**
 * 应用唯一主题入口。
 *
 * 视觉、字阶、形状、动效和组件全部由 Mochi 提供；这里只负责把应用的外观偏好
 * 映射成 Mochi 的配色模式，不再维护第二套 Material3 主题。
 *
 * 映射本身在 [toColorSchemeMode] —— 桌面小组件也要用同一份，不能各写一遍。
 *
 * ## 液态玻璃
 *
 * 栏（标签栏、顶栏）、栏里的控件、菜单、警告框、面板都用 Mochi 的液态玻璃，
 * 由 [mochiGlassMaterials] 一次装配。
 *
 * **有一个总开关 [glass]**，但它不是「主题材质」的第二处判断 —— 它只回答
 * 「用户想不想要」，`MochiGraphics.level` 回答「这台设备画不画得起」，两者是「与」。
 * 加它是因为有实测代价：本机 1440×3200 / 120Hz，滚动时 p50 从 9ms 涨到 14ms
 * （概览页），关掉之后 p99 也从 22ms 降到 12ms（课表页）。开关拨了立刻生效 ——
 * `materials` 以它为 key 重建，不是「拨了不生效」的假开关。
 *
 * 系统能力不足时库自己回落：Android 13 以下没有 AGSL，Android 12 只剩系统模糊 + 面色矩阵，
 * 再低画纯色。所以这里不需要按 `Build.VERSION` 分支。
 *
 * ## 衬线标题
 *
 * display / headline / largeTitle / navTitle 四级换成系统衬线体，正文、列表、按钮保持无衬线。
 * 中文在 Android 上会回退到 Noto Serif CJK（宋体）：大标题、概览主数字、绩点这些
 * 「一眼要认出」的字因此有了书卷气，而小字仍然是清晰的系统无衬线。
 * 只在这一个入口改，页面里不再各自写 `fontFamily`。
 */
@Composable
fun LitTheme(
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    glass: Boolean = true,
    /** 不跟壁纸取色时使用的主题色。 */
    seedColor: androidx.compose.ui.graphics.Color = LitSeedColor,
    content: @Composable () -> Unit,
) {
    val controller = remember(darkTheme, dynamicColor, seedColor) {
        ThemeController(
            colorSchemeMode = LitPalette(dark = darkTheme, dynamicColor = dynamicColor).toColorSchemeMode(),
            keyColor = seedColor,
            paletteStyle = PaletteStyle.Vibrant,
        )
    }
    // 液态玻璃性能优化（基于 mochi-compose 0.3.0 源码分析）：
    //  1. `adaptive = false`：默认 adaptive=true 会让底栏每 50ms、顶栏玻璃每 250ms 调一次
    //     `PixelCopy.request` 回读窗口位图。库只在页面转场时暂停它，列表滚动期间并未暂停，
    //     会高频阻塞 RenderThread 等 GPU 管线 flush；而本应用是统一主题底色，玻璃深浅直接跟随
    //     主题即可，关掉后可彻底消除滚动期的 PixelCopy 卡顿。
    //  2. `scrollEdge = null`：`MochiScrollEdge.Default` 滚动时每帧对整个滚动容器额外跑一遍
    //     全屏 GraphicsLayer 录制 + ClipOp.Difference + 高斯模糊 + 双 pass AGSL 遮罩，且结果
    //     还会被顶栏玻璃按钮再跑一遍 AGSL 金字塔模糊，形成双重离屏渲染。设为 null 后顶栏改用
    //     零离屏层的柔和渐隐，底栏、顶栏控件、下拉菜单和弹窗仍保留完整 AGSL 液态玻璃。
    //  3. `sheet = null`：半屏 / 全屏 MochiSheet（添加/编辑考试、课程详情、余额明细、设置弹层等）
    //     占屏面积达 50%–95%，且表面几乎全部被不透明分组卡片与表单盖住；若保留 sheet 玻璃，
    //     弹层拉起、滑动与收起的每一帧都要在底层白跑整屏 4-pass AGSL 模糊，直接打穿 120Hz 预算
    //     导致掉帧。这里统一关掉大面积 sheet 玻璃，底部导航栏、菜单与确认弹窗仍保持完整液态玻璃。
    val materials = remember(glass) {
        if (glass) {
            mochiGlassMaterials(
                glass = LitRegularGlass,
                menu = LitThickGlass,
                scrollEdge = null,
            ).copy(sheet = null)
        } else {
            MochiMaterials(scrollEdge = null)
        }
    }

    // 2.3.2 使用的 Mochi 0.3.0 在平板上正文铺满可用宽度、导航始终是底部标签栏。
    // 升级到 0.5.10 后默认变成 640dp 居中正文 + 600dp 以上自动切左侧导航栏，
    // 平板整页会缩成中间一条、左侧还多出一条侧栏；这里显式恢复原来的平板布局。
    CompositionLocalProvider(LocalMochiContentMaxWidth provides Dp.Infinity) {
        MochiTheme(
            controller = controller,
            // 返回的是 Mochi 缓存的单例，不必 remember
            textStyles = defaultTextStyles().withSerifDisplay(),
            materials = materials,
            content = content,
        )
    }
}

private val LitRegularGlass = MochiGlass(
    style = MochiGlassStyle.Regular,
    adaptive = false,
)

private val LitThickGlass = MochiGlass(
    style = MochiGlassStyle.Thick,
    adaptive = false,
)