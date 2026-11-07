package com.luolit.app.data

import kotlinx.serialization.json.JsonObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 把教务接口的原始数据整理成 UI 直接可用的模型。
 *
 * 规则与旧版 DataService.java 保持一致：周次、学期区间、课表分周、成绩统计都沿用同一套算法，
 * 这样新旧两版对同一份教务数据给出的结果不会打架。
 */
object DataService {

    private val FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /** 周一锚点：周六、周日算作下一周。 */
    fun anchorMonday(today: LocalDate): LocalDate {
        val dow = today.dayOfWeek.value
        return if (dow >= 6) today.plusDays((8 - dow).toLong()) else today.minusDays((dow - 1).toLong())
    }

    suspend fun build(cookie: String): Snapshot {
        val api = LitApi(cookie)
        if (!api.alive()) throw ApiException(true, "登录态已失效，请重新登录")

        val today = LocalDate.now()
        val monday0 = anchorMonday(today)

        var weekNo = 0
        var termCode = ""
        val map = api.monthWeekMap(monday0)
        val row = map[monday0.toString()]
        if (row != null) {
            weekNo = LitApi.int(row, "zc")
            termCode = LitApi.str(row, "xnxqdm")
        } else {
            var off = 1
            while (off < 32 && weekNo == 0) {
                for (probe in listOf(monday0.plusDays(off.toLong()), monday0.minusDays(off.toLong()))) {
                    val hit = map[probe.toString()] ?: continue
                    val zc = LitApi.str(hit, "zc")
                    if (isDigits(zc)) {
                        val delta = Math.floorDiv(ChronoUnit.DAYS.between(probe, monday0), 7L).toInt()
                        weekNo = LitApi.int(hit, "zc") + delta
                        termCode = LitApi.str(hit, "xnxqdm")
                        break
                    }
                }
                off++
            }
        }
        if (termCode.isEmpty()) termCode = guessTerm(api, today)

        val span = termSpan(api, termCode, today)
        val spanStart = if (span[0].isBefore(monday0)) span[0] else monday0
        val spanEnd = if (span[1].isAfter(monday0.plusDays(6))) span[1] else monday0.plusDays(6)

        val lessons = api.calendar(spanStart, spanEnd).mapNotNull { toLesson(it) }.sortedWith(
            compareBy({ it.date }, { it.startSection }, { it.course })
        )

        val weeks = buildWeeks(lessons, monday0, weekNo)
        val gradeRows = api.grades()

        // 考试：当前学期 + 历史学期一起拉，支持「考试」页按学期切换。
        // 每个学期用它自己的起止区间调日历接口，筛 lx=ks 事件。
        val examList = ArrayList<Exam>()
        val termCodes = LinkedHashSet<String>().apply {
            add(termCode)
            runCatching { api.terms(24) }.getOrNull()?.let { addAll(it) }
        }
        for (code in termCodes) {
            if (code.isBlank()) continue
            val s = termStart(code) ?: continue
            val e = s.plusMonths(6)
            val rows = runCatching { api.examEvents(s, e) }.getOrNull().orEmpty()
            examList.addAll(rows.map { toExam(it, code) })
        }

        val data = TimetableData(
            term = Term(termCode, termLabel(termCode)),
            currentWeek = weekNo,
            today = today.toString(),
            span = Span(spanStart.toString(), spanEnd.toString()),
            weeks = weeks,
            grades = buildGrades(gradeRows),
            exams = examList.distinctBy { listOf(it.date, it.startTime, it.course) }.sortedWith(
                compareBy({ it.date }, { it.startMinute }, { it.course })
            ),
            fetchedAt = LocalDateTime.now().format(FMT),
            source = "app",
        )

        val first = gradeRows.firstOrNull()
        val user = if (first != null) {
            User(LitApi.str(first, "xsxm"), LitApi.str(first, "xsbh"))
        } else {
            User()
        }
        return Snapshot(data, user)
    }

    // -- 周次 / 学期 ------------------------------------------------------ //

    private suspend fun guessTerm(api: LitApi, today: LocalDate): String {
        val counts = HashMap<String, Int>()
        var month = today.minusDays(100).withDayOfMonth(1)
        repeat(4) {
            runCatching { api.monthWeekMap(month) }.getOrNull()?.values?.forEach { row ->
                val code = LitApi.str(row, "xnxqdm")
                if (code.isNotEmpty()) counts[code] = (counts[code] ?: 0) + 1
            }
            month = month.plusMonths(1)
        }
        return counts.maxByOrNull { it.value }?.key.orEmpty()
    }

    private suspend fun termSpan(api: LitApi, termCode: String, today: LocalDate): Array<LocalDate> {
        var start = termStart(termCode) ?: today.withDayOfMonth(1).minusDays(60)
        val days = ArrayList<LocalDate>()
        var seen = false
        var misses = 0
        var month = start.withDayOfMonth(1)
        for (i in 0 until 10) {
            val table = runCatching { api.monthWeekMap(month) }.getOrNull() ?: break
            val hits = table.entries.mapNotNull { entry ->
                if (LitApi.str(entry.value, "xnxqdm") == termCode) {
                    runCatching { LocalDate.parse(entry.key) }.getOrNull()
                } else {
                    null
                }
            }
            if (hits.isNotEmpty()) {
                seen = true
                misses = 0
                days.addAll(hits)
            } else if (seen) {
                misses++
                if (misses >= 2) break
            }
            month = month.plusMonths(1)
        }
        if (days.isEmpty()) {
            return arrayOf(today.minusDays(120), today.plusDays(120))
        }
        return arrayOf(days.min(), days.max())
    }

    private fun termStart(termCode: String): LocalDate? {
        val digits = digits(termCode)
        if (digits.length < 6) return null
        val year = digits.substring(0, 4).toIntOrNull() ?: return null
        val half = digits.last()
        return runCatching { LocalDate.of(year, if (half == '1') 8 else 2, 1) }.getOrNull()
    }

    fun termLabel(code: String): String {
        val digits = digits(code)
        if (digits.length < 6) return ""
        val year = digits.substring(0, 4).toIntOrNull() ?: return ""
        val half = digits.last()
        return "$year-${year + 1} 学年" + if (half == '1') "第一学期" else "第二学期"
    }

    fun termLabelFromName(name: String): String {
        val parts = name.split("-")
        if (parts.size == 3 && isDigits(parts[2])) {
            return parts[0] + "-" + parts[1] + " 学年" + (if (parts[2] == "1") "第一" else "第二") + "学期"
        }
        return name.ifBlank { "未知学期" }
    }

    // -- 课表 -------------------------------------------------------------- //

    private fun buildWeeks(lessons: List<Lesson>, monday0: LocalDate, weekNo: Int): List<Week> {
        val byWeek = sortedMapOf<Int, MutableList<Lesson>>()
        for (lesson in lessons) {
            if (lesson.weekNumber <= 0) continue
            byWeek.getOrPut(lesson.weekNumber) { mutableListOf() }.add(lesson)
        }
        if (byWeek.isEmpty()) return emptyList()

        val mondays = HashMap<Int, LocalDate>()
        for ((week, list) in byWeek) {
            val counts = HashMap<LocalDate, Int>()
            for (lesson in list) {
                val monday = lesson.dateLocal.minusDays((lesson.dateLocal.dayOfWeek.value - 1).toLong())
                counts[monday] = (counts[monday] ?: 0) + 1
            }
            mondays[week] = counts.maxByOrNull { it.value }!!.key
        }

        val base = if (weekNo > 0) weekNo else 1
        val low = byWeek.firstKey()
        val high = byWeek.lastKey()
        val out = ArrayList<Week>()
        for (w in low..high) {
            val monday = mondays[w] ?: monday0.plusWeeks((w - base).toLong())
            val days = (0 until 7).map { i ->
                val date = monday.plusDays(i.toLong())
                WeekDay(date.toString(), i + 1)
            }
            val items = byWeek[w].orEmpty()
                .sortedWith(compareBy({ it.date }, { it.startSection }, { it.course }))
            out.add(Week(w, monday.toString(), monday.plusDays(6).toString(), days, items))
        }
        return out
    }

    /** 日历 lx=ks 事件 → 考试模型。 */
    private fun toExam(row: JsonObject, termCode: String): Exam {
        val date = LitApi.str(row, "qsrq").take(10).ifBlank { LitApi.str(row, "jsrq").take(10) }
        return Exam(
            date = date,
            startTime = shorten(LitApi.str(row, "qssj")),
            endTime = shorten(LitApi.str(row, "jssj")),
            course = LitApi.str(row, "kcmc").ifBlank { "-" },
            place = LitApi.str(row, "jxcdmc").ifBlank { "待定" },
            seat = LitApi.str(row, "zwh").takeIf { it != "0" && it.isNotBlank() }?.let { "座位 $it" }.orEmpty(),
            week = LitApi.str(row, "zc").takeIf { it.isNotBlank() }?.let { "第 $it 周" }.orEmpty(),
            teacher = LitApi.str(row, "teaxms"),
            term = termCode,
        )
    }

    private fun toLesson(row: JsonObject): Lesson? {
        if (LitApi.str(row, "lx") != "kb") return null
        val rawDay = LitApi.str(row, "qsrq")
        val code = LitApi.str(row, "jcdm")
        if (rawDay.length < 10 || code.isEmpty()) return null
        val day = runCatching { LocalDate.parse(rawDay.substring(0, 10)) }.getOrNull() ?: return null
        val se = parseSections(code)
        if (se[0] == 0) return null

        val xq = LitApi.str(row, "xq")
        return Lesson(
            date = day.toString(),
            weekday = if (isDigits(xq)) xq.toInt() else day.dayOfWeek.value,
            startTime = shorten(LitApi.str(row, "qssj")),
            endTime = shorten(LitApi.str(row, "jssj")),
            startSection = se[0],
            endSection = se[1],
            periods = maxOf(1, se[1] - se[0] + 1),
            course = LitApi.str(row, "kcmc"),
            teacher = LitApi.str(row, "teaxms"),
            place = placeOf(LitApi.str(row, "jxcdmc"), LitApi.str(row, "xqmc")),
            week = LitApi.int(row, "zc"),
        )
    }

    private fun placeOf(room: String, campus: String): String = when {
        campus.isNotEmpty() && room.isNotEmpty() && !room.contains(campus) -> "$campus $room"
        room.isNotEmpty() -> room
        else -> if (campus.isEmpty()) "地点待定" else campus
    }

    private fun parseSections(code: String): IntArray {
        val digits = digits(code)
        return when {
            digits.length >= 4 -> intArrayOf(
                digits.substring(0, 2).toIntOrNull() ?: 0,
                digits.substring(2, 4).toIntOrNull() ?: 0,
            )
            digits.length == 2 -> {
                val n = digits.toIntOrNull() ?: 0
                intArrayOf(n, n)
            }
            else -> intArrayOf(0, 0)
        }
    }

    // -- 成绩 -------------------------------------------------------------- //

    private fun buildGrades(rows: List<JsonObject>): Grades {
        val terms = sortedMapOf<String, MutableList<JsonObject>>(compareByDescending { it })
        for (row in rows) {
            val name = LitApi.str(row, "xnxqmc").ifBlank { "未知学期" }
            terms.getOrPut(name) { mutableListOf() }.add(row)
        }

        val termList = terms.map { (name, list) ->
            val items = list.sortedBy { LitApi.str(it, "kcmc") }.map { r ->
                val score = LitApi.num(r, "zcjfs")
                GradeItem(
                    course = LitApi.str(r, "kcmc").ifBlank { "-" },
                    credit = round2(LitApi.num(r, "xf") ?: 0.0),
                    score = score,
                    scoreText = if (score == null) LitApi.str(r, "cjfsmc") else "",
                    gp = LitApi.num(r, "cjjd"),
                )
            }
            GradeTerm(name, termLabelFromName(name), items, statOf(items))
        }

        val all = termList.flatMap { it.items }
        return Grades(termList, statOf(all))
    }

    /** 学分加权统计：均分只算有百分制成绩的课，GPA 只算有绩点的课。 */
    private fun statOf(items: List<GradeItem>): Stat {
        var credit = 0.0
        var creditNum = 0.0
        var sumScore = 0.0
        var creditGp = 0.0
        var sumGp = 0.0
        for (item in items) {
            credit += item.credit
            item.score?.let {
                creditNum += item.credit
                sumScore += item.credit * it
            }
            item.gp?.let {
                creditGp += item.credit
                sumGp += item.credit * it
            }
        }
        return Stat(
            courses = items.size,
            credit = round2(credit),
            avg = if (creditNum > 0) round2(sumScore / creditNum) else null,
            gpa = if (creditGp > 0) round2(sumGp / creditGp) else null,
        )
    }

    // -- 小工具 ------------------------------------------------------------ //

    fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

    private fun shorten(time: String): String = if (time.length >= 5) time.substring(0, 5) else ""

    private fun digits(s: String): String = s.filter { it in '0'..'9' }

    private fun isDigits(s: String): Boolean = s.isNotEmpty() && s.all { it.isDigit() }
}
