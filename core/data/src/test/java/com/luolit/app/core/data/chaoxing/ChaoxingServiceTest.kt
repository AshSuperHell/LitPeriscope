package com.luolit.app.core.data.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaoxingServiceTest {

    @Test
    fun `解析作业 HTML 并按剩余时间由近到远排序且无截止时间排最后`() {
        val html = """
            <ul class="nav"><li>菜单</li></ul>
            <ul>
              <li>
                <p>实验二：SQL &amp; 索引优化</p>
                <span>未提交</span>
                <span>《数据库原理》</span>
                <span>剩余3天2小时</span>
              </li>
              <li>
                <p>读书笔记</p>
                <span>未提交</span>
                <span>《马克思主义基本原理》</span>
              </li>
              <li>
                <p>课堂小测 1</p>
                <span>已完成</span>
                <span>《操作系统》</span>
              </li>
              <li>
                <p>实验四：动态规划</p>
                <span>未提交</span>
                <span>《算法设计》</span>
                <span>剩余5小时18分钟</span>
              </li>
              <li>
                <p>实验三：进程调度</p>
                <span>待批阅</span>
                <span>《操作系统》</span>
              </li>
              <li>
                <p>没有状态的脏节点</p>
                <span>《某课程》</span>
              </li>
            </ul>
        """.trimIndent()

        val list = ChaoxingService.parse(html)
        assertEquals(5, list.size)
        // 最紧急的 5 小时排第一
        assertEquals("实验四：动态规划", list[0].name)
        assertEquals(ChaoxingStatus.Pending, list[0].status)
        assertEquals("《算法设计》", list[0].course)
        assertTrue(list[0].isUrgent)
        assertEquals("剩 5 小时", list[0].pillText)

        // 3 天 2 小时排第二
        assertEquals("实验二：SQL & 索引优化", list[1].name)
        assertFalse(list[1].isUrgent)
        assertEquals("剩 3 天", list[1].pillText)

        // 无截止时间的按标题排在最后，但仍属于可继续完成的待完成作业
        assertTrue(list.drop(2).all { it.remainMinutes == Int.MAX_VALUE })
        val note = list.first { it.name == "读书笔记" }
        assertTrue(note.isNoDeadline)
        assertTrue(note.isActivePending)
        assertEquals("未设期限", note.pillText)
    }

    @Test
    fun `提取 li data 或 href 中的详情链接并区分无期限与已截止`() {
        val html = """
            <ul>
              <li data="https://mooc1-api.chaoxing.com/mooc-ans/moocWork/stuWork?workId=1&amp;courseId=2">
                <p>实验四：动态规划</p>
                <span>未提交</span>
                <span>《算法设计》</span>
                <span>剩余5小时18分钟</span>
              </li>
              <li>
                <a href="/mooc-ans/work/doHomeWorkNew?workId=9">
                  <p>无期限作业</p>
                  <span>未提交</span>
                  <span>《旧课程》</span>
                </a>
              </li>
              <li>
                <p>已截止作业</p>
                <span>未提交</span>
                <span>《旧课程》</span>
                <span>已截止</span>
              </li>
            </ul>
        """.trimIndent()
        val list = ChaoxingService.parse(html)
        assertEquals(3, list.size)
        assertEquals(
            "https://mooc1-api.chaoxing.com/mooc-ans/moocWork/stuWork?workId=1&courseId=2",
            list[0].url,
        )
        assertTrue(list[0].hasDeadline)
        assertFalse(list[0].isPastOrNoDeadline)

        val noDeadline = list.first { it.name == "无期限作业" }
        assertEquals(
            "https://mooc1-api.chaoxing.com/mooc-ans/work/doHomeWorkNew?workId=9",
            noDeadline.url,
        )
        assertTrue(noDeadline.isNoDeadline)
        assertTrue(noDeadline.isActivePending)
        assertEquals("未设期限", noDeadline.pillText)

        val expired = list.first { it.name == "已截止作业" }
        assertTrue(expired.isExpired)
        assertFalse(expired.isActivePending)
        assertEquals("已截止", expired.pillText)
    }

    @Test
    fun `空页面或全无状态条目返回空列表`() {
        assertTrue(ChaoxingService.parse("<html><body><ul><li><p>首页</p></li></ul></body></html>").isEmpty())
    }
}
