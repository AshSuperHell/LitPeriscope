package com.luolit.app.ui

import androidx.compose.ui.unit.dp
import com.luolit.app.ui.theme.Dim
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 间距刻度的单元测试。
 *
 * 这一套数字本身没有算法，但改起来最容易出事：某天想把某页的间距从 12 调到 10，
 * 顺手改的就是这里，于是「块与块」又变成各页不一样 —— 那正是这一轮收拾掉的问题。
 * 所以把刻度钉住：档数、取值、单调性，以及几条语义绑定（弹层缝、弹窗留白）。
 */
class DimTest {

    /** 七档刻度，由紧到松。 */
    private val scale = listOf(Dim.hair, Dim.xs, Dim.sm, Dim.md, Dim.gap, Dim.section, Dim.xl)

    @Test
    fun `间距刻度就是这七档`() {
        assertEquals(listOf(2, 4, 6, 8, 12, 16, 24), scale.map { it.value.toInt() })
    }

    @Test
    fun `刻度严格递增`() {
        scale.zipWithNext().forEach { (a, b) ->
            assertTrue("${a.value} 应小于 ${b.value}", a < b)
        }
    }

    @Test
    fun `弹层与锚点的缝等于标签档`() {
        // 缝太大就要用眼睛找「刚点开的是哪个框」，太小又像输入框被拉长成两截
        assertEquals(Dim.sm, Dim.popoverGap)
        assertTrue(Dim.popoverGap > 0.dp)
    }

    @Test
    fun `弹窗留白与页面级留白同档`() {
        // 表单类弹窗自己搭、确认类弹窗走 M3 AlertDialog；两边留白不同，连着弹出会「跳」一下
        assertEquals(Dim.xl, Dim.dialogPad)
    }

    @Test
    fun `控件内边距不超过块间距`() {
        // 盒子内部比盒子之间还松，块的分组关系就读不出来了。
        // 横向内边距是给文字的呼吸位（14），只跟更高一档的分组间距（16）比。
        assertTrue(Dim.controlPadV < Dim.gap)
        assertTrue(Dim.controlPadH < Dim.section)
        assertTrue(Dim.controlMinHeight < Dim.fieldHeight)
    }

    @Test
    fun `卡片圆角随层级递减`() {
        assertTrue(Dim.dialogRadius > Dim.cardRadius)
        assertTrue(Dim.cardRadius > Dim.innerRadius)
        assertTrue(Dim.pillRadius > Dim.innerRadius)
    }
}
