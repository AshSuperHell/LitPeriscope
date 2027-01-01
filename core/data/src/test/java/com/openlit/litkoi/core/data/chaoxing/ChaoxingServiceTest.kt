package com.openlit.litkoi.core.data.chaoxing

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
        assertEquals("实验四：动态规划", list[0].name)
        assertEquals(ChaoxingStatus.Pending, list[0].status)
        assertEquals("《算法设计》", list[0].course)
        assertTrue(list[0].isUrgent)
        assertEquals("剩 5 小时", list[0].pillText)

        assertEquals("实验二：SQL & 索引优化", list[1].name)
        assertFalse(list[1].isUrgent)
        assertEquals("剩 3 天", list[1].pillText)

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
                <a href="/mooc-ans/work/doHomeWorkNew?workId=9&courseId=9">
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
        assertEquals("2", list[0].courseId)
        assertTrue(list[0].hasDeadline)
        assertFalse(list[0].isPastOrNoDeadline)

        val noDeadline = list.first { it.name == "无期限作业" }
        assertEquals(
            "https://mooc1-api.chaoxing.com/mooc-ans/work/doHomeWorkNew?workId=9&courseId=9",
            noDeadline.url,
        )
        assertEquals("9", noDeadline.courseId)
        assertTrue(noDeadline.isNoDeadline)
        assertTrue(noDeadline.isActivePending)
        assertEquals("未设期限", noDeadline.pillText)

        val expired = list.first { it.name == "已截止作业" }
        assertTrue(expired.isExpired)
        assertFalse(expired.isActivePending)
        assertEquals("已截止", expired.pillText)
    }

    @Test
    fun `解析待互评与已互评作业不再静默丢弃`() {
        val html = """
            <ul>
              <li data="https://mooc1-api.chaoxing.com/mooc-ans/android/mtaskmsgspecial?taskrefId=1&amp;courseId=204200025">
                <p>第10章课后作业</p>
                <span>待互评</span>
                <span>《软件项目管理...》</span>
              </li>
              <li data="https://mooc1-api.chaoxing.com/mooc-ans/android/mtaskmsgspecial?taskrefId=2&amp;courseId=204200025">
                <p>第11章课后作业</p>
                <span>已互评</span>
                <span>《软件项目管理...》</span>
              </li>
            </ul>
        """.trimIndent()
        val list = ChaoxingService.parse(html)
        assertEquals(2, list.size)
        val pendingPeer = list.first { it.name == "第10章课后作业" }
        val reviewed = list.first { it.name == "第11章课后作业" }
        assertEquals(ChaoxingStatus.PeerPending, pendingPeer.status)
        assertEquals(ChaoxingStatus.PeerReviewed, reviewed.status)
        assertEquals("待互评", pendingPeer.pillText)
        assertEquals("已互评", reviewed.pillText)
        assertTrue(pendingPeer.status.isHandedIn)
        assertTrue(reviewed.status.isHandedIn)
        assertEquals("204200025", pendingPeer.courseId)
    }

    @Test
    fun `解析我的课程并回填完整课程名而保持作业 id 不变`() {
        val payload = """
            {
              "result": 1,
              "channelList": [
                {"content": {"course": {"data": [{"id": 204554061, "name": "Hadoop大数据技术"}]}}},
                {"content": {"course": {"data": [{"id": 266954919, "name": "Python核心编程"}]}}}
              ]
            }
        """.trimIndent()
        val names = ChaoxingService.parseCourseNames(payload)
        assertEquals(mapOf("204554061" to "Hadoop大数据技术", "266954919" to "Python核心编程"), names)

        val items = listOf(
            ChaoxingHomework("h", "第一章作业", "《Hadoop...》", ChaoxingStatus.Finished, "", "https://chaoxing.com/1", "204554061"),
            ChaoxingHomework("p", "实验一", "《Python...》", ChaoxingStatus.Pending, "剩余1天", "https://chaoxing.com/2", "266954919"),
            ChaoxingHomework("x", "旧作业", "《旧课程》", ChaoxingStatus.Finished, "", "https://chaoxing.com/3", "999"),
        )
        val resolved = ChaoxingService.applyCourseNames(items, names)
        assertEquals("《Hadoop大数据技术》", resolved[0].course)
        assertEquals("《Python核心编程》", resolved[1].course)
        assertEquals("《旧课程》", resolved[2].course)
        assertEquals(items[0].id, resolved[0].id)
    }

    @Test
    fun `无截止时间的未提交作业保留在末尾且明确已截止的被过滤`() {
        val html = """
            <ul>
              <li>
                <p>实验四 Python综合应用</p>
                <span>未提交</span>
                <span>《Python核心编程》</span>
              </li>
              <li>
                <p>实验一 数列求和</p>
                <span>未提交</span>
                <span>《Python核心编程》</span>
                <span>剩余215小时10分钟</span>
              </li>
              <li>
                <p>往期作业</p>
                <span>未提交</span>
                <span>《Python核心编程》</span>
                <span>已截止</span>
              </li>
            </ul>
        """.trimIndent()
        val active = ChaoxingService.activePendingHomeworks(
            ChaoxingService.parse(html),
            listOf("Python核心编程"),
        )
        assertEquals(2, active.size)
        assertEquals("实验一 数列求和", active[0].name)
        assertEquals("剩 8 天", active[0].pillText)
        assertEquals("实验四 Python综合应用", active[1].name)
        assertEquals("未设期限", active[1].pillText)
        assertFalse(active[1].hasDeadline)
    }

    @Test
    fun `空页面或全无状态条目返回空列表`() {
        assertTrue(ChaoxingService.parse("<html><body><ul><li><p>首页</p></li></ul></body></html>").isEmpty())
    }
}
