package com.luolit.app.core.data.jw

import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.TermCode
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID

/**
 * 手动添加的期末考试。
 *
 * 教务系统只发布**公共课（统考）**的考试安排：考场、座位号都由教务处统一排。
 * 专业课的期末考试时间由任课老师在课上或群里通知，教务里永远查不到 ——
 * 于是「考试」页靠教务数据永远显示不全，只能让用户自己补。
 *
 * 这些记录存在独立文件里（见 [Store.readManualExams]），不写进快照：
 * 快照每次刷新都被整体覆盖，混在里面必然被冲掉。
 *
 * 这里只放不碰 Android 的纯逻辑：格式校验、时间归一、与教务考次合并去重。
 */
object ManualExam {

    /** 时间输入的容错格式说明，界面上的占位提示也用它。 */
    const val TIME_HINT = "09:00"

    /** 日期输入的格式说明。 */
    const val DATE_HINT = "2026-01-05"

    /**
     * 校验一份待保存的考试。
     *
     * 返回 null 表示可以保存，否则是直接展示给用户的原因 —— 文案要能告诉他
     * 「改哪里」，而不是「格式错误」四个字。
     */
    fun validate(
        course: String,
        date: String,
        startTime: String,
        endTime: String,
        term: String = "",
    ): String? {
        if (course.isBlank()) return "课程名不能为空"
        if (parseDate(date) == null) return "日期格式应为 $DATE_HINT"
        // 开始 / 结束都可以「待定」：留空即可，只有两边都填时才比较先后
        val start = startTime.trim().takeIf { it.isNotEmpty() }?.let {
            normalizeTime(it) ?: return "开始时间格式应为 $TIME_HINT"
        }
        val end = endTime.trim().takeIf { it.isNotEmpty() }?.let {
            normalizeTime(it) ?: return "结束时间格式应为 $TIME_HINT"
        }
        if (start != null && end != null && Lesson.minutesOf(end) <= Lesson.minutesOf(start)) {
            return "结束时间要晚于开始时间"
        }
        // 学期为空也能用（会落到「本学期」分组），所以只在传了非法值时提示
        if (term.isNotBlank() && term.length > 32) return "学期名称过长"
        return null
    }

    fun parseDate(text: String): LocalDate? = try {
        LocalDate.parse(text.trim())
    } catch (e: DateTimeParseException) {
        null
    }

    /**
     * 时间归一：`09:00` / `9:00` / `0900` / `900` / 全角冒号，统统收成 `HH:mm`。
     *
     * 手机键盘上打冒号要切一次符号页，很多人会直接连打四个数字，这里替他补。
     */
    fun normalizeTime(text: String): String? {
        val raw = text.trim().replace('：', ':').replace(" ", "")
        if (raw.isEmpty()) return null
        val hour: Int
        val minute: Int
        if (raw.contains(':')) {
            val parts = raw.split(':')
            if (parts.size != 2) return null
            hour = parts[0].toIntOrNull() ?: return null
            minute = parts[1].toIntOrNull() ?: return null
        } else {
            if (!raw.all { it.isDigit() }) return null
            when (raw.length) {
                3 -> {
                    hour = raw.substring(0, 1).toInt()
                    minute = raw.substring(1).toInt()
                }
                4 -> {
                    hour = raw.substring(0, 2).toInt()
                    minute = raw.substring(2).toInt()
                }
                else -> return null
            }
        }
        if (hour !in 0..23 || minute !in 0..59) return null
        return "%02d:%02d".format(hour, minute)
    }

    /** 新记录的标识。前缀让手写数据一眼能认出来，长度够用又不会把日志撑长。 */
    fun newId(): String = "m" + UUID.randomUUID().toString().replace("-", "").take(10)

    /** 草稿 → 存储模型：顺手把时间、日期、座位号都归一化。 */
    fun toExam(
        course: String,
        date: String,
        startTime: String,
        endTime: String,
        place: String = "",
        seat: String = "",
        term: String = "",
        id: String = "",
        note: String = "",
    ): Exam {
        val seatText = seat.trim().removePrefix("座位").trim()
        return Exam(
            date = parseDate(date)?.toString().orEmpty(),
            startTime = normalizeTime(startTime).orEmpty(),
            endTime = normalizeTime(endTime).orEmpty(),
            course = course.trim(),
            place = place.trim().ifBlank { "待定" },
            seat = if (seatText.isBlank()) "" else "座位 $seatText",
            // 学期统一存归一后的短键（`202601` 与 `2025-2026-S2` 两种写法在教务里并存），
            // 否则同一学期的手动记录会因为写法不同而分到两组
            term = TermCode.key(term.trim()),
            manual = true,
            id = id.ifBlank { newId() },
            note = note.trim().take(8),
        )
    }

    /**
     * 是否同一场考试：同一天、同一开始时刻、同一门课。
     *
     * 只看这三项，不比考场与座位 —— 手写时用户常常还不知道考场，
     * 等教务发布了也要覆盖掉自己那条，而不是并排显示两条。
     */
    fun sameSlot(a: Exam, b: Exam): Boolean =
        a.date == b.date &&
            a.startTime == b.startTime &&
            a.course.trim() == b.course.trim()

    /**
     * 合并教务考次与手动记录，按日期 / 开始时刻 / 课程名排序。
     *
     * 两条规则不一样，别混：
     *  - **手动 vs 教务**：同一场以教务为准。手写时用户常常还不知道考场，
     *    教务一发布就该覆盖自己那条，而不是并排显示两条。
     *  - **手动 vs 手动**：互不吞掉。一门课本来就可能有多场考试（期中与期末、
     *    正考与补考、理论与实验），各自有独立 id，谁也不是谁的重复。
     *    早先只在「已合并结果」里查重，第二条手写记录会被第一条吞掉：
     *    文件里明明存了两条，页面上只显示一条。
     */
    fun merge(fetched: List<Exam>, manual: List<Exam>): List<Exam> {
        val out = ArrayList<Exam>(fetched.size + manual.size)
        out.addAll(fetched)
        manual.forEach { entry ->
            if (fetched.none { sameSlot(it, entry) }) out.add(entry)
        }
        return out.sortedWith(compareBy({ it.date }, { it.startMinute }, { it.course }, { it.note }))
    }
}
