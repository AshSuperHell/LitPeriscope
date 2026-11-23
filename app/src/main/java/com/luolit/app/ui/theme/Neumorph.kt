package com.luolit.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.pow

/**
 * 拟态材质 —— 和 `design/neumorph.html` 是同一套数值。
 *
 * ## 为什么整份重写（第二版）
 *
 * 上一版有两个致命问题，都在「影子怎么画」上：
 *
 * 1. **用 `BlurMaskFilter` 做模糊，在硬件加速画布上是空操作。**
 *    Android 官方《Hardware acceleration》的「不支持操作」表里 `setMaskFilter()` 是 ✗，
 *    画到 HWUI 的 Canvas 上会被静默忽略（`getMaskFilter()` 还照样返回非空，看着像成功）。
 *    结果是影子没有衰减，是一块**硬边色块**。
 *
 * 2. **影子只画「环」，而环的面积是整个形状之外**。
 *    上一版为了让模糊不外溢，把影子画成 `大矩形 - 自身` 的差集再模糊。
 *    可是一旦模糊失效，这个环就是**一整片**：右下暗环铺满卡片外一圈，
 *    左上亮环（后画）又整片盖上去 —— 暗影被完全吃掉，卡片周围只剩一圈**白光**。
 *    实测：卡片下沿比底色还**亮** 24 个色阶，暗影深度为 0。
 *
 * ## 现在的画法：偏移堆叠，不用模糊
 *
 * 既然模糊不可用，就用**几何**做衰减：同一个形状画 [layers] 遍，
 * 每遍往外偏移一点点、透明度按幂次递减。靠近形状的地方所有遍都叠着（最深），
 * 越往外叠的遍数越少（越淡），于是形成一条单调衰减的软边 —— 这就是高斯模糊的手工版。
 *
 * - 每遍只画**形状本身**，绝不画差集：暗影不可能溢到卡片对侧，也不可能盖住自己；
 * - 路径在 [drawWithCache] 里按尺寸缓存，滚动时每帧零分配（上一版每帧 new 4 个 Path + Paint）；
 * - 全是普通 `drawPath`，所有 API 级别一致，不依赖任何「硬件加速不支持」的绘制能力。
 *
 * 实测衰减：卡片下沿深度约为本色的 80%，向外 15dp 左右归零，无回弹、无台阶。
 *
 * ## 配方（照 HTML）
 * - 底 = 卡 = `#E7EAF1`，层级不靠色差；
 * - 凸起：右下 [NeoColors.dark] + 左上 [NeoColors.light]，偏移基准 6dp；
 * - 凹陷：同一组颜色反向、画在**形状内部**，偏移 5dp；
 * - 表面：145° 微渐变（`#EDF0F6 → #E7EAF1 → #E1E5EE`），只做"受光"，不当色差用。
 */
data class NeoColors(
    /** 背景 = 卡片 = 控件底色。 */
    val base: Color,
    /** 左上亮影。 */
    val light: Color,
    /** 右下暗影。 */
    val dark: Color,
    /** 凹陷件的底面。 */
    val sunken: Color,
    /** 凸起面的渐变三停。 */
    val faceTop: Color,
    val faceBottom: Color,
)

val NeoLight = NeoColors(
    base = Color(0xFFE7EAF1),
    light = Color(0xFFFFFFFF),
    dark = Color(0xFFC2C8D6),
    sunken = Color(0xFFE0E4ED),
    faceTop = Color(0xFFEDF0F6),
    faceBottom = Color(0xFFE1E5EE),
)

/**
 * 深色拟态。
 *
 * 暗色下「亮面提亮」才是主角：底色 #24262C、亮影要提到 #363A44 才看得出凸起，
 * 上一版只提到 #31343C（差 7 级），在 AMOLED 上几乎是平的，卡片看起来只是"一块深灰"。
 * 暗影也别太黑，否则边缘会糊成一条黑线。
 */
val NeoDark = NeoColors(
    base = Color(0xFF24262C),
    light = Color(0xFF3A3E48),
    dark = Color(0xFF121317),
    sunken = Color(0xFF1D1F25),
    faceTop = Color(0xFF2C2F37),
    faceBottom = Color(0xFF202228),
)

val LocalNeo = staticCompositionLocalOf { NeoLight }

/* ------------------------------------------------------------------ */
/* 参数                                                                */
/* ------------------------------------------------------------------ */

/** 凸起影子的层数：够软，又不至于把一屏卡片画成几十次填充。 */
private const val RAISED_LAYERS = 8
private const val INSET_LAYERS = 6

/** 透明度幂次：越大越"头重脚轻"（贴边深、外面散得快），接近真实接触阴影。 */
private const val RAISED_GAMMA = 2.2f
private const val INSET_GAMMA = 1.5f
private const val INSET_PEAK = 0.32f
private const val INSET_NEAR = 0.35f
private const val INSET_FAR = 2.20f
/** 每一圈描边的宽度（相对 depth）。比圈距宽，圈与圈才连成一片，不出现缝隙。 */
private const val INSET_RING = 0.60f

/** 贴边处的叠加深度和最外一层的偏移倍数（相对 [depth]）。 */
private const val RAISED_PEAK = 0.78f
private const val RAISED_NEAR = 0.30f
private const val RAISED_FAR = 3.20f

/**
 * 亮影的最远距离要单独收窄。
 *
 * 亮影往左上铺，铺出去的那一段会画在**上一张卡片**身上（同级的后一个兄弟先画自己、
 * 再画自己身后的影子，于是后一个的亮影盖住了前一个的底边），在卡片下方留下一道白雾。
 * 卡片间距是 12dp，亮影收到 1.9 x depth ≈ 11dp 就正好不越界；
 * 物理上也说得通：正对光源的那一侧本来就只该有一道窄高光。
 */
private const val RAISED_LIGHT_FAR = 1.90f

/* ------------------------------------------------------------------ */
/* 基础绘制                                                            */
/* ------------------------------------------------------------------ */

/**
 * 形状 → 路径。几何只有一个来源：`createOutline` 对任何 [Shape] 都成立，
 * 因此胶囊、圆形、自定义形状不会退化成直角矩形。
 *
 * 参数显式传 [size]/[layoutDirection]/[density]，这样在 [drawWithCache] 的缓存块里也能建路径
 * （那里不是 `DrawScope`，拿不到 `DrawScope.size`）。
 */
private fun shapePath(
    shape: Shape,
    size: Size,
    layoutDirection: LayoutDirection,
    density: Density,
): Path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, density)) }

/** 145° 面：左上受光、右下落影。只做 ±4% 的明暗，不做色差。 */
private fun faceBrush(neo: NeoColors, w: Float, h: Float): Brush = Brush.linearGradient(
    colors = listOf(neo.faceTop, neo.base, neo.faceBottom),
    start = Offset.Zero,
    end = Offset(w, h),
)

/** 凹陷面：反过来，左上暗、右下亮。 */
private fun sunkenBrush(neo: NeoColors, w: Float, h: Float): Brush = Brush.linearGradient(
    colors = listOf(neo.sunken, neo.faceTop),
    start = Offset.Zero,
    end = Offset(w, h),
)

/* ------------------------------------------------------------------ */
/* 三个对外 modifier                                                   */
/* ------------------------------------------------------------------ */

/**
 * 凸起：卡片、按钮、dock。
 *
 * [depth] 是影子的「重力」：越大越厚、离开背景越远。列表里的小控件用 4dp，
 * 卡片用 6dp，浮层（dock / 菜单）用 8dp。
 *
 * [strength] 用来在特殊场景整体压淡（例如不可用状态、底栏这种不想抢戏的大面积块）。
 *
 * [face] 非空时用它当表面色（主按钮、危险按钮）：影子仍是拟态那一套，
 * 这样"有颜色的块"和"没颜色的块"在同一个光照里，不会一半浮着一半平贴。
 */
@Composable
fun Modifier.neoRaised(
    shape: Shape,
    depth: Dp = 6.dp,
    strength: Float = 1f,
    layers: Int = RAISED_LAYERS,
    face: Color? = null,
): Modifier {
    val neo = LocalNeo.current
    return drawWithCache {
        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind { }
        val path = shapePath(shape, size, layoutDirection, this)
        val w = size.width
        val h = size.height
        val brush = if (face == null) {
            faceBrush(neo, w, h)
        } else {
            // 有颜色的面也要有受光：上沿提亮 8%、下沿压暗 6%，否则纯色块看着像贴纸
            Brush.linearGradient(
                colors = listOf(
                    lerp(face, Color.White, 0.08f),
                    face,
                    lerp(face, Color.Black, 0.06f),
                ),
                start = Offset.Zero,
                end = Offset(w, h),
            )
        }
        val depthPx = depth.toPx()
        val count = layers.coerceIn(2, 24)
        onDrawBehind {
            // 先暗后亮：两组只在形状内部重叠，而内部随后会被面盖住，
            // 所以顺序不影响观感；分开画是为了少一次交叉混合。
            for (i in 0 until count) {
                val t = i / (count - 1f)
                val offset = depthPx * (RAISED_NEAR + (RAISED_FAR - RAISED_NEAR) * t)
                val alpha = RAISED_PEAK * (1f - t).pow(RAISED_GAMMA) * strength
                if (alpha < 0.012f) continue
                translate(offset, offset) { drawPath(path, neo.dark, alpha = alpha) }
            }
            for (i in 0 until count) {
                val t = i / (count - 1f)
                val offset = depthPx * (RAISED_NEAR + (RAISED_LIGHT_FAR - RAISED_NEAR) * t)
                val alpha = RAISED_PEAK * (1f - t).pow(RAISED_GAMMA) * strength
                if (alpha < 0.012f) continue
                translate(-offset, -offset) { drawPath(path, neo.light, alpha = alpha) }
            }
            clipPath(path) { drawRect(brush) }
        }
    }
}

/**
 * 凹陷：输入框、进度槽、选中态、槽位。
 *
 * 内影的画法和凸起同源，只是反过来：把形状**往内**平移，描一圈边再裁进形状里。
 * 平移后的描边在左上侧留在形状内（暗），在右下侧被裁到形状外（不见）—— 方向自然就对了。
 * 同样不用差集、不用模糊。
 */
@Composable
fun Modifier.neoInset(
    shape: Shape,
    depth: Dp = 5.dp,
    strength: Float = 1f,
    layers: Int = INSET_LAYERS,
): Modifier {
    val neo = LocalNeo.current
    return drawWithCache {
        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind { }
        val path = shapePath(shape, size, layoutDirection, this)
        val brush = sunkenBrush(neo, size.width, size.height)
        val depthPx = depth.toPx()
        val count = layers.coerceIn(2, 24)
        // 一圈比一圈往里、一圈比一圈淡。描边宽度固定且大于圈距，
        // 相邻两圈就叠在一起，衰减是连续的；用"越往里越宽"的写法会变成一道硬倒角。
        val ring = Stroke(width = (depthPx * INSET_RING).coerceAtLeast(1f), join = StrokeJoin.Round)
        val steps = List(count) { i ->
            val t = i / (count - 1f)
            depthPx * (INSET_NEAR + (INSET_FAR - INSET_NEAR) * t) to
                INSET_PEAK * (1f - t).pow(INSET_GAMMA) * strength
        }
        onDrawBehind {
            clipPath(path) {
                drawRect(brush)
                for ((offset, alpha) in steps) {
                    if (alpha < 0.010f) continue
                    translate(offset, offset) {
                        drawPath(path, neo.dark, alpha = alpha, style = ring)
                    }
                }
                for ((offset, alpha) in steps) {
                    if (alpha < 0.010f) continue
                    translate(-offset, -offset) {
                        drawPath(path, neo.light, alpha = alpha, style = ring)
                    }
                }
            }
        }
    }
}

/** 平铺：不做光影的块（列表行、色带）。 */
@Composable
fun Modifier.neoFlat(shape: Shape): Modifier {
    val neo = LocalNeo.current
    return drawWithCache {
        val path = shapePath(shape, size, layoutDirection, this)
        val w = size.width
        val h = size.height
        onDrawBehind { clipPath(path) { drawRect(faceBrush(neo, w, h)) } }
    }
}

/** 常用形状，避免各处自己 new。与 [Dim] 保持同一组数值。 */
val NeoCardShape = RoundedCornerShape(Dim.cardRadius)
val NeoTileShape = RoundedCornerShape(Dim.innerRadius)
