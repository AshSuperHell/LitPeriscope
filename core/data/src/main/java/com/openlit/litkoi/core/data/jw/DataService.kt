package com.openlit.litkoi.core.data.jw

import com.openlit.litkoi.core.model.Exam
import com.openlit.litkoi.core.model.GradeItem
import com.openlit.litkoi.core.model.GradeStat
import com.openlit.litkoi.core.model.GradeStats
import com.openlit.litkoi.core.model.GradeTerm
import com.openlit.litkoi.core.model.Grades
import com.openlit.litkoi.core.model.Lesson
import com.openlit.litkoi.core.model.ScheduleWeeks
import com.openlit.litkoi.core.model.Snapshot
import com.openlit.litkoi.core.model.Span
import com.openlit.litkoi.core.model.Term
import com.openlit.litkoi.core.model.TermCode
import com.openlit.litkoi.core.model.TimetableData
import com.openlit.litkoi.core.model.User
import com.openlit.litkoi.core.model.Week
import com.openlit.litkoi.core.model.WeekDay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonObject
import com.openlit.litkoi.core.data.net.ApiException
import com.openlit.litkoi.core.data.net.LitApi

object DataService {

    private val FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    //教务是老式 JSP 站点，并发太高会被当成异常流量；6 个足够把二十多个学期压到四五轮，又不会让服务端看到一串同时到达的请求。
    private const val EXAM_CONCURRENCY = 6

    fun anchorMonday(today: LocalDate): LocalDate = WeekAnchor.anchorMonday(today)

    data class RefreshResult(val snapshot: Snapshot, val refreshedExamTerms: Set<String>) {
        fun validate() {
            if (snapshot.data.weeks.none { it.lessons.isNotEmpty() }) {
                throw ApiException(false, "教务返回空课表，已保留本地数据")
            }
            validateGrades(snapshot.data.grades, snapshot.user)
        }

        fun withCachedExams(cached: Snapshot?): Snapshot {
            val id = snapshot.user.id
            if (cached == null || id.isBlank() || !id.equals(cached.user.id, ignoreCase = true)) {
                return snapshot
            }
            val previousExams = cached.data.exams.filter { it.term !in refreshedExamTerms }
            if (previousExams.isEmpty()) return snapshot
            val exams = (snapshot.data.exams + previousExams)
                .distinctBy { listOf(it.term, it.date, it.startTime, it.course) }
                .sortedWith(compareBy({ it.date }, { it.startMinute }, { it.course }))
            return snapshot.copy(data = snapshot.data.copy(exams = exams))
        }
    }

    suspend fun build(cookie: String): RefreshResult {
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
                    if (TermCode.isDigits(zc)) {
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

        val (lessons, gradeRows, historyTerms) = coroutineScope {
            val lessonsAsync = async {
                api.calendar(spanStart, spanEnd).mapNotNull { toLesson(it) }.sortedWith(
                    compareBy({ it.date }, { it.startSection }, { it.course })
                )
            }
            val gradesAsync = async { api.grades() }
            val termsAsync = async {
                runCatching { api.terms(24) }
                    .onFailure { if (it.isAuthOrCancel()) throw it }
                    .getOrNull()
                    .orEmpty()
            }
            Triple(lessonsAsync.await(), gradesAsync.await(), termsAsync.await())
        }

        val weeks = buildWeeks(lessons, monday0, weekNo)

        val termCodes = LinkedHashSet<String>().apply {
            add(termCode)
            addAll(historyTerms)
        }
        val examsByTerm = coroutineScope {
            val gate = Semaphore(EXAM_CONCURRENCY)
            termCodes.map { code ->
                async {
                    if (code.isBlank()) return@async null
                    val start = termStart(code) ?: return@async null
                    gate.withPermit {
                        runCatching { api.examEvents(start, start.plusMonths(6)) }
                            .onFailure { if (it.isAuthOrCancel()) throw it }
                            .getOrNull()
                            ?.let { events -> code to events.map { toExam(it, code) } }
                    }
                }
            }.awaitAll().filterNotNull().toMap()
        }

        val data = TimetableData(
            term = Term(termCode, termLabel(termCode)),
            currentWeek = weekNo,
            today = today.toString(),
            span = Span(spanStart.toString(), spanEnd.toString()),
            weeks = weeks,
            grades = buildGrades(gradeRows),
            exams = examsByTerm.values.flatten().distinctBy { listOf(it.date, it.startTime, it.course) }.sortedWith(
                compareBy({ it.date }, { it.startMinute }, { it.course })
            ),
            fetchedAt = LocalDateTime.now().format(FMT),
            source = "app",
        )

        val user = gradeOwner(gradeRows)
        return RefreshResult(Snapshot(data, user), examsByTerm.keys)
    }

    fun gradeOwner(rows: List<JsonObject>): User = rows.firstNotNullOfOrNull { row ->
        val name = LitApi.str(row, "xsxm")
        val id = LitApi.str(row, "xsbh")
        if (name.isNotBlank() && id.isNotBlank()) User(name, id) else null
    } ?: User()

    fun validateGrades(grades: Grades, user: User) {
        if (grades.terms.none { it.items.isNotEmpty() }) {
            throw ApiException(false, "教务返回空成绩，已保留本地数据")
        }
        if (user.name.isBlank() || user.id.isBlank()) {
            throw ApiException(false, "教务未返回学生身份，已保留本地数据")
        }
    }


    private suspend fun guessTerm(api: LitApi, today: LocalDate): String {
        val counts = HashMap<String, Int>()
        var month = today.minusDays(100).withDayOfMonth(1)
        repeat(4) {
            runCatching { api.monthWeekMap(month) }
                .onFailure { if (it.isAuthOrCancel()) throw it }
                .getOrNull()
                ?.values
                ?.forEach { row ->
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
            val table = runCatching { api.monthWeekMap(month) }
                .onFailure { if (it.isAuthOrCancel()) throw it }
                .getOrNull()
                ?: break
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

    private fun termStart(termCode: String): LocalDate? = TermCode.startOf(termCode)

    fun termLabel(code: String): String = TermCode.label(code)

    fun termLabelFromName(name: String): String = TermCode.labelFrom(name)


    internal fun buildWeeks(lessons: List<Lesson>, monday0: LocalDate, weekNo: Int): List<Week> {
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
            //推理保证不崩，以后上面改了过滤条件，这里也不会变成 NPE。
            mondays[week] = counts.maxByOrNull { it.value }?.key ?: monday0
        }

        val anchorEntry = mondays.entries.minByOrNull { it.key }
        val anchorWeek = anchorEntry?.key ?: if (weekNo > 0) weekNo else 1
        val anchorMonday = anchorEntry?.value ?: monday0
        val low = 1
        val high = maxOf(ScheduleWeeks.DEFAULT_COUNT, byWeek.lastKey())
        val out = ArrayList<Week>()
        for (w in low..high) {
            val monday = mondays[w] ?: anchorMonday.plusWeeks((w - anchorWeek).toLong())
            val items = byWeek[w].orEmpty()
                .sortedWith(compareBy({ it.date }, { it.startSection }, { it.course }))
            if (items.isEmpty()) {
                out.add(ScheduleWeeks.buildEmptyWeek(w, monday))
            } else {
                val days = (0 until 7).map { i ->
                    val date = monday.plusDays(i.toLong())
                    WeekDay(date.toString(), i + 1)
                }
                out.add(Week(w, monday.toString(), monday.plusDays(6).toString(), days, items))
            }
        }
        return out
    }

    private fun toExam(row: JsonObject, termCode: String): Exam {
        val date = LitApi.str(row, "qsrq").take(10).ifBlank { LitApi.str(row, "jsrq").take(10) }
        val term = runCatching { LocalDate.parse(date) }.getOrNull()
            ?.let { TermCode.ofDate(it) }
            ?: termCode
        return Exam(
            date = date,
            startTime = shorten(LitApi.str(row, "qssj")),
            endTime = shorten(LitApi.str(row, "jssj")),
            course = LitApi.str(row, "kcmc").ifBlank { "-" },
            place = LitApi.str(row, "jxcdmc").ifBlank { "待定" },
            seat = LitApi.str(row, "zwh").takeIf { it != "0" && it.isNotBlank() }?.let { "座位 $it" }.orEmpty(),
            week = LitApi.str(row, "zc").takeIf { it.isNotBlank() }?.let { "第 $it 周" }.orEmpty(),
            teacher = LitApi.str(row, "teaxms"),
            term = term,
        )
    }

    private fun toLesson(row: JsonObject): Lesson? {
        if (LitApi.str(row, "lx") != "kb") return null
        val rawDay = LitApi.str(row, "qsrq")
        val code = LitApi.str(row, "jcdm")
        if (rawDay.length < 10 || code.isEmpty()) return null
        val day = runCatching { LocalDate.parse(rawDay.substring(0, 10)) }.getOrNull() ?: return null
        val se = parseSections(code)
        if (se[0] !in 1..24 || se[1] !in se[0]..24) return null

        val xq = LitApi.int(row, "xq").takeIf { it in 1..7 } ?: day.dayOfWeek.value
        val course = LitApi.str(row, "kcmc").ifBlank { return null }
        val week = LitApi.int(row, "zc").takeIf { it in 1..60 } ?: return null
        return Lesson(
            date = day.toString(),
            weekday = xq,
            startTime = shorten(LitApi.str(row, "qssj")),
            endTime = shorten(LitApi.str(row, "jssj")),
            startSection = se[0],
            endSection = se[1],
            periods = maxOf(1, se[1] - se[0] + 1),
            course = course,
            teacher = LitApi.str(row, "teaxms"),
            place = placeOf(LitApi.str(row, "jxcdmc"), LitApi.str(row, "xqmc")),
            week = week,
        )
    }

    private fun placeOf(room: String, campus: String): String = when {
        campus.isNotEmpty() && room.isNotEmpty() && !room.contains(campus) -> "$campus $room"
        room.isNotEmpty() -> room
        else -> if (campus.isEmpty()) "地点待定" else campus
    }

    private fun parseSections(code: String): IntArray {
        val digits = TermCode.digits(code)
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


    fun buildGrades(rows: List<JsonObject>): Grades {
        val terms = sortedMapOf<String, MutableList<JsonObject>>(compareByDescending { it })
        for (row in rows) {
            if (LitApi.str(row, "kcmc").isBlank()) continue
            val name = LitApi.str(row, "xnxqmc").ifBlank { "未知学期" }
            terms.getOrPut(name) { mutableListOf() }.add(row)
        }

        val termList = terms.map { (name, list) ->
            val items = list.sortedBy { LitApi.str(it, "kcmc") }.map { r ->
                val score = LitApi.num(r, "zcjfs")?.takeIf { it in 0.0..100.0 }
                GradeItem(
                    course = LitApi.str(r, "kcmc").ifBlank { "-" },
                    credit = round2(LitApi.num(r, "xf")?.takeIf { it in 0.0..100.0 } ?: 0.0),
                    score = score,
                    scoreText = if (score == null) LitApi.str(r, "cjfsmc") else "",
                    gp = LitApi.num(r, "cjjd")?.takeIf { it in 0.0..10.0 },
                )
            }
            GradeTerm(name, termLabelFromName(name), items, statOf(items))
        }

        val all = termList.flatMap { it.items }
        return Grades(termList, statOf(all))
    }

    private fun statOf(items: List<GradeItem>): GradeStat = GradeStats.statOf(items)


    private fun Throwable.isAuthOrCancel(): Boolean =
        this is CancellationException || (this is ApiException && auth)

    fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

    private fun shorten(time: String): String = if (time.length >= 5) time.substring(0, 5) else ""
}
