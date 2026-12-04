package com.luolit.app.widget

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * 小组件的数据整形层：把 `snapshot.json` 变成一屏能直接渲染的行。
 *
 * 这一层刻意不碰 Glance：全部是纯函数 + 一个读盘入口，所以能在 JVM 上直接单测
 * （见 `WidgetRowsTest`），改文案和排序规则不需要起模拟器。
 *
 * 相比旧版只列课名/时间/地点，这一版补齐：
 * 1. 每节课的实时状态（进行中 / 待上 / 已结束），并在今日视图下把未结束课程置顶；
 * 2. 与 Web 端 format.js 完全同源的 courseTone 6 色哈希，保持 App 与桌面课程颜色一致；
 * 3. 周次与当日剩余节数统计（[DaySummary]），支撑头部上下文与空态明日预告。
 */
object WidgetRows {

    /** 0 = 今天，1 = 明天。 */
    const val TODAY = 0
    const val TOMORROW = 1

    /** 今天没课时往后找下次课程，最多看两周：再远的课桌面上也没意义。 */
    const val SCAN_DAYS = 15

    enum class LessonState {
        ONGOING,
        UPCOMING,
        ENDED,
    }

    data class Row(
        val title: String,
        val time: String,
        val startTime: String,
        val endTime: String,
        val place: String,
        val sectionLabel: String,
        val toneIndex: Int,
        val state: LessonState,
        val isNext: Boolean,
    )

    data class DaySummary(
        val weekNo: Int,
        val totalCount: Int,
        val remainingCount: Int,
        val tomorrowCount: Int,
        val tomorrowFirstStart: String,
    )

    private val CAMPUS_SUFFIXES = listOf("校区本部", "校区", "教学区", "本部")
    private val WEEK_CHARS = "一二三四五六日"

    // -----------------------------------------------------------------------
    // 文案
    // -----------------------------------------------------------------------

    /** 头部第一行：今天的「12/4 周五」，其他日子带相对说法（明天 / 后天 / 下周一）。 */
    fun headline(day: LocalDate): String =
        if (LocalDate.now() == day) {
            "${dateLabel(day)}  ${weekLabel(day)}"
        } else {
            upcomingHeadline(day)
        }

    /** 头部第二行：今天的剩余/总课量。 */
    fun subtitleLabel(summary: DaySummary): String {
        val prefix = if (summary.weekNo > 0) "第${summary.weekNo}周 · " else ""
        return when {
            summary.totalCount == 0 -> prefix + "今日无课"
            summary.remainingCount == 0 -> prefix + "今日 ${summary.totalCount} 节已结束"
            summary.remainingCount < summary.totalCount ->
                prefix + "剩 ${summary.remainingCount} 节 / 共 ${summary.totalCount} 节"
            else -> prefix + "共 ${summary.totalCount} 节"
        }
    }

    /** 半宽列用的精简版。 */
    fun dualSubtitleLabel(summary: DaySummary): String {
        val prefix = if (summary.weekNo > 0) "第${summary.weekNo}周 · " else ""
        return when {
            summary.totalCount == 0 -> prefix + "今日无课"
            summary.remainingCount == 0 -> prefix + "今日 ${summary.totalCount} 节已结束"
            summary.remainingCount < summary.totalCount ->
                prefix + "剩 ${summary.remainingCount}/${summary.totalCount} 节"
            else -> prefix + "共 ${summary.totalCount} 节"
        }
    }

    /** 两周内一节课都没有时的文案。 */
    fun emptyLabel(): String = "接下来两周都没有课"

    fun emptySubLabel(): String = "课表同步后会自动出现"

    /** 去掉地点里的校区前缀（如「开元校区 XD415」→「XD415」）；仅校区无教室时保留原串。 */
    fun stripCampus(place: String?): String {
        if (place == null) return ""
        val trimmed = place.trim()
        if (trimmed.isEmpty()) return ""
        for (suffix in CAMPUS_SUFFIXES) {
            val idx = trimmed.indexOf(suffix)
            if (idx < 0) continue
            val rest = trimmed.substring(idx + suffix.length)
            val clean = rest.trimStart(' ', '\t', '-', '·', '—', '/', ':', '：').trim()
            return clean.ifEmpty { trimmed }
        }
        return trimmed
    }

    fun compactMeta(row: Row): String = when {
        row.time.isEmpty() -> row.place
        row.place.isEmpty() -> row.time
        else -> "${row.time} · ${row.place}"
    }

    fun wideMeta(row: Row): String = when {
        row.place.isEmpty() -> row.sectionLabel
        row.sectionLabel.isEmpty() -> row.place
        else -> "${row.place} · ${row.sectionLabel}"
    }

    /** 今天 / 明天 / 后天 / 本周三 / 下周一；两周以外返回空串。 */
    fun relativeLabel(day: LocalDate): String {
        val today = LocalDate.now()
        val diff = ChronoUnit.DAYS.between(today, day)
        return when {
            diff < 0 -> ""
            diff == 0L -> "今天"
            diff == 1L -> "明天"
            diff == 2L -> "后天"
            sameWeek(today, day) -> "本周" + weekChar(day)
            sameWeek(today.plusWeeks(1), day) -> "下周" + weekChar(day)
            else -> ""
        }
    }

    /**
     * 前滚到别的日子时的标题：相对日 + 日期（+ 星期）。
     *
     * 「下周一」本身已经带星期，再拼一个「周一」就重复了，所以按情况省掉。
     */
    fun upcomingHeadline(day: LocalDate): String {
        val rel = relativeLabel(day)
        val date = dateLabel(day)
        return when {
            rel.isEmpty() -> "$date ${weekLabel(day)}"
            rel.startsWith("本周") || rel.startsWith("下周") -> "$rel $date"
            else -> "$rel $date ${weekLabel(day)}"
        }
    }

    /** 前滚时的副标题：第 N 周 · 共 M 节（星期已经在标题里）。 */
    fun upcomingSubtitle(summary: DaySummary): String {
        val prefix = if (summary.weekNo > 0) "第${summary.weekNo}周 · " else ""
        return prefix + "共 ${summary.totalCount} 节"
    }

    /** 「周五」里的那个字。 */
    fun weekChar(day: LocalDate): String = WEEK_CHARS[day.dayOfWeek.value - 1].toString()

    /** 11/13 */
    fun dateLabel(day: LocalDate): String = "${day.monthValue}/${day.dayOfMonth}"

    /** 周五 */
    fun weekLabel(day: LocalDate): String = "周" + WEEK_CHARS[day.dayOfWeek.value - 1]

    /** 与 web/src/lib/format.js#courseTone 完全同源的 6 色哈希。 */
    fun courseTone(name: String?): Int {
        if (name.isNullOrEmpty()) return 1
        var hash = 0
        var i = 0
        while (i < name.length) {
            val cp = name.codePointAt(i)
            hash = (hash * 31 + cp) % 1000
            i += Character.charCount(cp)
        }
        return (hash % 6) + 1
    }

    // -----------------------------------------------------------------------
    // 查询
    // -----------------------------------------------------------------------

    fun build(context: Context, offset: Int): List<Row> = build(context, offset, LocalTime.now())

    /** 指定时刻构建列表，方便单测固定时间验证进行中/已结束/置顶排序。 */
    fun build(context: Context, offset: Int, now: LocalTime?): List<Row> =
        buildRowsFromLessons(lessonsOn(context, dayAt(offset)), offset == TODAY, now)

    fun summarize(context: Context, offset: Int): DaySummary =
        summarize(context, offset, LocalTime.now())

    fun summarize(context: Context, offset: Int, now: LocalTime?): DaySummary {
        val isToday = offset == TODAY
        val targetDay = dayAt(offset)
        val data = readData(context)

        val weekNo = findWeekNo(data, targetDay)
        val rows = buildRowsFromLessons(lessonsFromData(data, targetDay), isToday, now)
        val remaining = rows.count { it.state != LessonState.ENDED }

        var tomorrowCount = 0
        var tomorrowFirst = ""
        if (isToday) {
            val tomorrowLessons = lessonsFromData(data, dayAt(TOMORROW))
            tomorrowCount = tomorrowLessons.size
            if (tomorrowLessons.isNotEmpty()) {
                tomorrowFirst = tomorrowLessons[0].optString("startTime", "")
            }
        }

        return DaySummary(weekNo, rows.size, remaining, tomorrowCount, tomorrowFirst)
    }

    fun hasLesson(context: Context, offset: Int): Boolean =
        lessonsOn(context, dayAt(offset)).isNotEmpty()

    // -----------------------------------------------------------------------
    // 任意偏移：今天没课时要往后滚到「下次课程」，所以查询不能再夹在 0/1 两天里
    // -----------------------------------------------------------------------

    /** 一次读盘，后面所有查询都基于它；否则一次渲染要解析四五遍快照。 */
    fun load(context: Context): JSONObject = readData(context)

    /** 偏移 → 日期，**不夹取**。 */
    fun dayAt(offset: Int): LocalDate = LocalDate.now().plusDays(maxOf(0, offset).toLong())

    fun rowsAt(data: JSONObject?, offset: Int): List<Row> = rowsAt(data, offset, LocalTime.now())

    /** 指定偏移的课程行；只有 offset 0 才做进行中 / 已结束判定。 */
    fun rowsAt(data: JSONObject?, offset: Int, now: LocalTime?): List<Row> =
        buildRowsFromLessons(lessonsFromData(data, dayAt(offset)), offset == TODAY, now)

    fun summaryAt(data: JSONObject?, offset: Int): DaySummary =
        summaryAt(data, offset, LocalTime.now())

    fun summaryAt(data: JSONObject?, offset: Int, now: LocalTime?): DaySummary {
        val rows = rowsAt(data, offset, now)
        val remaining = rows.count { it.state != LessonState.ENDED }
        var tomorrowCount = 0
        var tomorrowFirst = ""
        if (offset == TODAY) {
            val next = lessonsFromData(data, dayAt(TOMORROW))
            tomorrowCount = next.size
            if (next.isNotEmpty()) tomorrowFirst = next[0].optString("startTime", "")
        }
        return DaySummary(
            weekNo = findWeekNo(data, dayAt(offset)),
            totalCount = rows.size,
            remainingCount = remaining,
            tomorrowCount = tomorrowCount,
            tomorrowFirstStart = tomorrowFirst,
        )
    }

    /**
     * 从 [fromOffset]（含）往后所有有课的日子，按时间升序，最多 [limit] 个。
     *
     * 只认快照里真的存在的课程：教务放假、课表为空时不能凭空编一个日子出来。
     */
    fun upcomingLessonOffsets(data: JSONObject?, fromOffset: Int, limit: Int): List<Int> {
        if (data == null) return emptyList()
        val out = ArrayList<Int>()
        var i = maxOf(0, fromOffset)
        while (i < SCAN_DAYS && out.size < limit) {
            if (lessonsFromData(data, dayAt(i)).isNotEmpty()) out.add(i)
            i++
        }
        return out
    }

    // -----------------------------------------------------------------------
    // 内部
    // -----------------------------------------------------------------------

    private fun sameWeek(a: LocalDate, b: LocalDate): Boolean =
        a.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) ==
            b.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    private fun buildRowsFromLessons(
        lessons: List<JSONObject>,
        isToday: Boolean,
        now: LocalTime?,
    ): List<Row> {
        val active = ArrayList<Row>(lessons.size)
        val ended = ArrayList<Row>()
        var nextAssigned = false

        for (lesson in lessons) {
            val course = lesson.optString("course", "课程")
            val start = lesson.optString("startTime", "")
            val end = lesson.optString("endTime", "")
            val place = stripCampus(lesson.optString("place", ""))
            val sectionLabel = buildSectionLabel(lesson)
            val tone = courseTone(course)

            val time = when {
                start.isEmpty() && end.isEmpty() -> ""
                end.isEmpty() -> start
                else -> "$start–$end"
            }

            val state = resolveState(start, end, isToday, now)
            val isNext = isToday && state == LessonState.UPCOMING && !nextAssigned
            if (isNext) nextAssigned = true

            val row = Row(course, time, start, end, place, sectionLabel, tone, state, isNext)
            if (isToday && state == LessonState.ENDED) ended.add(row) else active.add(row)
        }

        return active + ended
    }

    private fun resolveState(
        startStr: String,
        endStr: String,
        isToday: Boolean,
        now: LocalTime?,
    ): LessonState {
        if (!isToday || now == null) return LessonState.UPCOMING
        val start = parseTime(startStr)
        val end = parseTime(endStr)
        if (start != null && end != null) {
            return when {
                !now.isBefore(start) && now.isBefore(end) -> LessonState.ONGOING
                now.isBefore(start) -> LessonState.UPCOMING
                else -> LessonState.ENDED
            }
        }
        if (start != null) {
            return if (now.isBefore(start)) LessonState.UPCOMING else LessonState.ENDED
        }
        return LessonState.UPCOMING
    }

    private fun parseTime(hhmm: String?): LocalTime? {
        if (hhmm.isNullOrEmpty()) return null
        return runCatching {
            val parts = hhmm.split(":")
            if (parts.size < 2) return null
            LocalTime.of(parts[0].trim().toInt(), parts[1].trim().toInt())
        }.getOrNull()
    }

    private fun buildSectionLabel(lesson: JSONObject): String {
        val startSec = lesson.optInt("startSection", 0)
        val endSec = lesson.optInt("endSection", 0)
        if (startSec <= 0) return ""
        return if (endSec > startSec) {
            "${pad2(startSec)}-${pad2(endSec)}节"
        } else {
            "${pad2(startSec)}节"
        }
    }

    private fun pad2(value: Int): String = if (value < 10) "0$value" else value.toString()

    /** 直接读 Store 写下的 snapshot.json，只取 data 段；文件坏了就当没数据。 */
    private fun readData(context: Context): JSONObject = runCatching {
        val file = File(context.filesDir, "snapshot.json")
        JSONObject(file.readText()).getJSONObject("data")
    }.getOrElse { JSONObject() }

    private fun findWeekNo(data: JSONObject?, day: LocalDate): Int {
        if (data == null) return 0
        val target = day.toString()
        val weeks = data.optJSONArray("weeks")
        if (weeks != null) {
            for (i in 0 until weeks.length()) {
                val week = weeks.optJSONObject(i) ?: continue
                val no = week.optInt("no", 0)
                if (hasDate(week.optJSONArray("days"), target)) return no
                if (hasDate(week.optJSONArray("lessons"), target)) return no
            }
        }
        return data.optInt("currentWeek", 0)
    }

    private fun hasDate(array: JSONArray?, target: String): Boolean {
        if (array == null) return false
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (target == item.optString("date")) return true
        }
        return false
    }

    private fun lessonsOn(context: Context, day: LocalDate): List<JSONObject> =
        lessonsFromData(readData(context), day)

    /**
     * 某天的全部课程，按开始时间排序。
     * 遍历所有周而不是只查当前周：周五/周日晚上看「明天」可能已经落在下一周。
     */
    private fun lessonsFromData(data: JSONObject?, day: LocalDate): List<JSONObject> {
        if (data == null) return emptyList()
        val out = ArrayList<JSONObject>()
        val target = day.toString()
        runCatching {
            val weeks = data.optJSONArray("weeks") ?: return out
            for (i in 0 until weeks.length()) {
                val lessons = weeks.optJSONObject(i)?.optJSONArray("lessons") ?: continue
                for (j in 0 until lessons.length()) {
                    val lesson = lessons.optJSONObject(j) ?: continue
                    if (target == lesson.optString("date")) out.add(lesson)
                }
            }
        }
        // 文件异常时按无课处理，保证小组件不崩；排序放在 try 外面，坏数据也能出结果
        out.sortWith(
            compareBy({ it.optString("startTime") }, { it.optInt("startSection", 0) }),
        )
        return out
    }
}
