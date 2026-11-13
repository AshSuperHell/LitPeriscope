package com.luolit.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * 尺寸令牌：整个 App 只用这一套间距与圆角。
 *
 * 之前每个页面各写各的数——卡片圆角 16/18、内边距 14/16、列表间距 10/12、
 * 成绩页还在外壳的 16dp 之外又加了一层 16dp，于是同样的「一张卡片」在五个页面上
 * 看起来宽度、圆角、疏密都不同。这里把值收敛成：
 *
 *  - **圆角**：外层卡片 18 / 内嵌块 12 / 胶囊 20 / 对话框 22。层级越高、越大的面圆角越大；
 *  - **间距**：只用 [hair] [xs] [sm] [md] [gap] [section] [xl] 这七档，一格一格的
 *    语义写在每个值上（见下）。相邻元素用 [md]，块与块用 [gap]，分组用 [section]；
 *  - **留白**：页面左右 16（宽屏 22），卡片内 16，内嵌块内 12；控件（按钮 / 输入框 /
 *    下拉框）统一 [controlPadH] × [controlPadV]，所以并排放的时候高度天然对齐。
 *
 * 之前间距是「随手写个数」：0/2/3/5/6/9/10/11/14/18/20 全在用，同一个
 * 「块与块」在课表是 8、考试是 10、概览是 12、设置是 16，五页放在一起看就是
 * 疏密不一。现在改成查表：写间距时先想「这是哪一档」，不再想「写几」。
 *
 * 令牌是普通常量，不进 CompositionLocal：主题只决定颜色与字号，几何尺寸不随主题变。
 */
object Dim {

    /* ---- 间距刻度（七档，逐档变大） ---- */

    /** 两行文字之间的紧贴缝：标题↔副行，不是「间距」。 */
    val hair = 2.dp

    /** 元素紧贴：图标↔文字、数值↔单位、胶囊内边。 */
    val xs = 4.dp

    /** 标签↔控件：字段名与它下面那个框。 */
    val sm = 6.dp

    /** 同一块内相邻元素：卡片里标题↔内容、并排的两个按钮。 */
    val md = 8.dp

    /** 块与块之间：同页两张卡片、表单里两个字段。 */
    val gap = 12.dp

    /** 分组之间：设置页每个分组、页面级大段落之间。 */
    val section = 16.dp

    /** 页面级留白：登录页、错误页这类「整屏只有一个块」的地方。 */
    val xl = 24.dp

    /* ---- 留白 ---- */

    /** 页面左右留白：竖屏 16dp，宽屏（≥620dp 或横屏）22dp。 */
    fun pagePad(wide: Boolean) = if (wide) 22.dp else 16.dp

    /**
     * 设置页这类「一列表单」的最大内容宽度。
     *
     * 平板横屏有 1200dp 可用宽度，输入框和菜单行铺满整屏时：一行字横跨半米、
     * 右侧按钮离文字一米远，读起来要摆头。Material 的建议是表单类内容 ≤ 840dp，
     * 这里取 860dp，容纳「左边说明 + 右边开关」之后仍然透气。
     */
    val contentMax = 860.dp

    /** 列表末尾的留白（不含底部 dock 占位）。 */
    val listBottom = 16.dp

    /** 顶部大标题与内容之间的间距。 */
    fun titleGap(wide: Boolean) = if (wide) 12.dp else 8.dp

    /* ---- 控件 ---- */

    /** 控件（按钮 / 输入框 / 下拉框）的统一内边距：横向 14、纵向 9。 */
    val controlPadH = 14.dp
    val controlPadV = 9.dp

    /** 按钮的最小高度：够手指点，又不至于把一行文字撑成一块砖。 */
    val controlMinHeight = 36.dp

    /**
     * 输入类控件的标准高度（M3 OutlinedTextField 的默认值）。
     *
     * 表单里除了真正的输入框，还有「点开弹窗选日期」这种假框：它得跟真框一样高，
     * 否则一列里高矮参差，看着像没对齐。
     */
    val fieldHeight = 56.dp

    /** 浮层与锚点之间的缝：菜单是「浮起来的」，不该跟按钮长在一起。 */
    val popoverGap = sm

    /**
     * 弹窗内容的统一内边距。
     *
     * 取 [xl]：跟 M3 AlertDialog 的默认横向留白一致。App 里两种弹窗混用——确认类用
     * AlertDialog、表单类自己搭——两边留白不同，在同一页里连着弹出时会明显「跳」一下。
     */
    val dialogPad = xl

    /* ---- 圆角 ---- */

    val cardRadius = 18.dp
    val innerRadius = 12.dp
    val pillRadius = 20.dp
    val dialogRadius = 22.dp

    val cardPad = 16.dp
    val innerPad = 12.dp

    /** 标题栏上的圆形动作按钮（刷新 / 新增）。 */
    val actionSize = 40.dp

    val cardShape = RoundedCornerShape(cardRadius)
    val innerShape = RoundedCornerShape(innerRadius)
    val pillShape = RoundedCornerShape(pillRadius)
    val dialogShape = RoundedCornerShape(dialogRadius)
}
