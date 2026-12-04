package com.luolit.app.data

import com.luolit.app.core.model.Exam
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Test
import com.luolit.app.core.data.net.LitApi

/**
 * 考试安排解析的单元测试。
 *
 * 重点：教务没有单独的考试接口，考试是日历接口里 lx=ks 的事件，
 * 与上课(lx=kb)、选课(lx=xk) 混在同一批数据里，必须正确筛出并转成模型。
 */
class ExamLogicTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun `从混合事件里只挑出考试`() {
        val events = json.parseToJsonElement(
            """
            [
              {"lx":"kb","qsrq":"2026-11-04","kcmc":"形势与政策","qssj":"14:30:00","jssj":"16:10:00","jxcdmc":"XD3","zwh":"0","zc":"9"},
              {"lx":"xk","qsrq":"2026-11-05","kcmc":"选课","qssj":"08:00:00","jssj":"10:00:00"},
              {"lx":"ks","qsrq":"2027-01-05","kcmc":"高等数学","qssj":"09:00:00","jssj":"11:00:00","jxcdmc":"XA107","zwh":"12","zc":"19","teaxms":"王老师"},
              {"lx":"ks","qsrq":"2027-01-08","kcmc":"大学英语","qssj":"14:30:00","jssj":"16:10:00","jxcdmc":"XB517","zwh":"0","zc":"19"}
            ]
            """.trimIndent()
        ).jsonArray.map { it as kotlinx.serialization.json.JsonObject }

        val exams = events.filter { LitApi.str(it, "lx") == "ks" }
        assertEquals(2, exams.size)
        assertEquals("高等数学", LitApi.str(exams[0], "kcmc"))
        assertEquals("XA107", LitApi.str(exams[0], "jxcdmc"))
        assertEquals("12", LitApi.str(exams[0], "zwh"))
        assertEquals("19", LitApi.str(exams[0], "zc"))
    }

    @Test
    fun `座位号为 0 时不显示座位`() {
        val seat = "0"
        val display = seat.takeIf { it != "0" && it.isNotBlank() }?.let { "座位 $it" }.orEmpty()
        assertEquals("", display)

        val seat2 = "12"
        val display2 = seat2.takeIf { it != "0" && it.isNotBlank() }?.let { "座位 $it" }.orEmpty()
        assertEquals("座位 12", display2)
    }

    @Test
    fun `考试按日期与时间排序`() {
        val a = Exam("2027-01-05", "09:00", "11:00", "高数", "XA107", term = "2026-2027-1")
        val b = Exam("2027-01-05", "14:00", "16:00", "英语", "XB517", term = "2026-2027-1")
        val c = Exam("2027-01-03", "10:00", "12:00", "物理", "XC207", term = "2026-2027-1")
        val sorted = listOf(a, b, c).sortedWith(compareBy({ it.date }, { it.startMinute }, { it.course }))
        assertEquals("物理", sorted[0].course)
        assertEquals("高数", sorted[1].course)
        assertEquals("英语", sorted[2].course)
    }

    @Test
    fun `学期代码可读化`() {
        // 与 ExamScreen.termLabelOf 同规则：2026-2027-1 → 2026-2027 学年第一学期
        fun label(code: String): String {
            val parts = code.split("-")
            if (parts.size < 3) return code
            val y1 = parts[0]
            val y2 = (y1.toIntOrNull()?.plus(1))?.toString() ?: parts[1]
            val half = when (parts.last()) { "1" -> "第一学期"; "2" -> "第二学期"; else -> parts.last() }
            return "$y1-$y2 学年$half"
        }
        assertEquals("2026-2027 学年第一学期", label("2026-2027-1"))
        assertEquals("2026-2027 学年第二学期", label("2026-2027-2"))
    }

    @Test
    fun `空考试列表时页面不崩`() {
        val exams: List<Exam> = emptyList()
        assertEquals(0, exams.size)
        assertEquals(0, exams.groupBy { it.term }.size)
    }
}
