package com.luolit.app.feature.overview

import com.luolit.app.model.NameMode
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 概览首行称呼。
 *
 * 这几条守的是同一件事：**第一行大字不能难看**。没登录、没设昵称、昵称只有空格，
 * 都必须在界面上落成「同学」，而不是空白、`null` 或半个学号。
 */
class OverviewNameTest {

    @Test
    fun `真实姓名模式用教务里的名字`() {
        assertEquals("李小明", overviewName(NameMode.Real, "阿明", "李小明"))
    }

    @Test
    fun `昵称模式用自己写的昵称`() {
        assertEquals("阿明", overviewName(NameMode.Nick, "阿明", "李小明"))
    }

    @Test
    fun `没登录时真实姓名回落到同学`() {
        assertEquals("同学", overviewName(NameMode.Real, "阿明", null))
        assertEquals("同学", overviewName(NameMode.Real, "阿明", "   "))
    }

    @Test
    fun `昵称留空时回落到同学 而非真实姓名`() {
        // 用户明确选了昵称却没填 —— 这时偷偷换成真名，等于把「我不想显示真名」的选择吞掉
        assertEquals("同学", overviewName(NameMode.Nick, "", "李小明"))
        assertEquals("同学", overviewName(NameMode.Nick, "  ", "李小明"))
    }

    @Test
    fun `昵称首尾空格不显示`() {
        assertEquals("阿明", overviewName(NameMode.Nick, " 阿明 ", "李小明"))
    }
}
