package com.luolit.app.feature.overview

import com.luolit.app.core.data.jw.DataService
import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.TermCode
import com.luolit.app.core.model.Week
import com.luolit.app.core.model.mdLabel
import com.luolit.app.core.model.weekdayLabel
import com.luolit.app.model.NameMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * 概览页的纯逻辑：课时状态、学期进度、文案。
 *
 * 这些函数刻意不碰 Compose，方便在 JVM 单测里直接断言，
 * 界面层只负责把结果画出来。
 */

/** 一节课相对「现在」的位置。 */
enum class LessonPhase { Done, Ongoing, Upcoming }

/** 时间轴上的一条：课程 + 它此刻的状态。 */
data class TimelineEntry(
    val lesson: Lesson,
    val phase: LessonPhase,
)

/** 学期进度：当前第几周、总共几周、已过百分比、首尾日期。 */
data class SemesterProgress(
    /** 当前周在 weeks 里的下标（0 起）。 */
    val index: Int,
    val total: Int,
    /** 0..100 */
    val percent: Int,
    /** 当前周的教务周序号。 */
    val currentNo: Int,
    /** 学期第一周的周一。 */
    val firstDate: String,
    /** 学期最后一周的周日。 */
    val lastDate: String,
) {
    val elapsedWeeks: Int get() = (index + 1).coerceAtMost(total)
}

/** 一周的课量：节数 + 折算出的竖条高度比例（0.18~1）。 */
data class WeekLoad(
    val lessons: Int,
    /** 竖条占满格高度的比例，1 = 整根。 */
    val ratio: Float,
)

/**
 * 每周课量 → 进度条竖条的高度比例。
 *
 * 用**相对刻度**（最满的一周 = 1、最闲的一周 = 0.18）而不是「课量 / 最满」的绝对刻度：
 * 一学期里每周往往只差几节（22~26 是常态），绝对刻度下一根进度条的高度只差几 dp，
 * 眼睛看不出起伏；相对刻度把这点差异铺满整根条，一眼就能看出哪几周最忙。
 * 下限 0.18 留给没课的那周（假期、调课），画成一小截刻度而不是消失。
 * 全学期课量一致时高度不承载信息，退回等高（1.0）的整齐平排。
 */
fun weekLoads(weeks: List<Week>): List<WeekLoad> {
    if (weeks.isEmpty()) return emptyList()
    val counts = weeks.map { it.lessons.size }
    val max = counts.max()
    val min = counts.min()
    if (max == min) return counts.map { WeekLoad(it, 1f) }
    val floor = 0.18f
    val span = (max - min).toFloat()
    return counts.map { WeekLoad(it, floor + (1f - floor) * (it - min) / span) }
}

fun phaseOf(lesson: Lesson, now: Int): LessonPhase = when {
    now > lesson.endMinute -> LessonPhase.Done
    now >= lesson.startMinute -> LessonPhase.Ongoing
    else -> LessonPhase.Upcoming
}

/** 当天课程按开始时间排序后，标上各自状态。 */
fun timelineOf(lessons: List<Lesson>, now: Int): List<TimelineEntry> =
    lessons.sortedBy { it.startMinute }.map { TimelineEntry(it, phaseOf(it, now)) }

/** 正在上的那节课。 */
fun ongoingLesson(lessons: List<Lesson>, now: Int): Lesson? =
    lessons.sortedBy { it.startMinute }.firstOrNull { phaseOf(it, now) == LessonPhase.Ongoing }

/** 下一节还没开始的课。 */
fun nextLesson(lessons: List<Lesson>, now: Int): Lesson? =
    lessons.sortedBy { it.startMinute }.firstOrNull { it.startMinute > now }

/** 「25 分钟后」「2 小时 10 分后」，纯函数版本，便于测试。 */
fun deltaLabel(targetMinute: Int, now: Int): String {
    val diff = targetMinute - now
    if (diff <= 0) return "即将开始"
    if (diff < 60) return "$diff 分钟后"
    val h = diff / 60
    val m = diff % 60
    return if (m > 0) "$h 小时 $m 分后" else "$h 小时后"
}

/**
 * 学期进度。
 *
 * **优先按「今天落在哪一周」定位**——教务的 currentWeek 会在周末提前切到下一周
 * （实测周六凌晨就 +1），导致周末还没过完周次就跳变，不可作为首选依据；
 * 找不到时才退回教务值，再不行取第一周。
 * 空课表返回 null，调用方据此不渲染卡片。
 */
fun semesterProgress(
    weeks: List<Week>,
    currentNo: Int,
    today: LocalDate = LocalDate.now(),
): SemesterProgress? {
    if (weeks.isEmpty()) return null
    val iso = today.toString()
    var index = weeks.indexOfFirst { week -> week.days.any { it.date == iso } }
    if (index < 0) index = weeks.indexOfFirst { it.no == currentNo }
    if (index < 0) index = 0
    val total = weeks.size
    val percent = Math.round((index + 1) * 100f / total)
    return SemesterProgress(
        index = index,
        total = total,
        percent = percent,
        currentNo = weeks[index].no,
        firstDate = weeks.first().monday,
        lastDate = weeks.last().sunday,
    )
}

/**
 * 学期标签简写：「2026-2027 学年第一学期」→「2026-2027-S1」。
 *
 * 完整写法太长，在卡片标题栏里会和「学期进度」挤在一起。
 * S1 = 第一学期，S2 = 第二学期。
 * 识别不出格式时原样返回，不丢信息。
 */
fun shortTermLabel(termLabel: String): String {
    val text = termLabel.trim()
    if (text.isEmpty()) return ""

    // 学年是「起-止」两年，形如 2026-2027 学年。两段都要保留，
    // 只取第一个年份会丢掉结束年，显示成 2026-S1 是没有意义的写法。
    val span = Regex("(\\d{4})\\s*[-–—~至]\\s*(\\d{4})").find(text)
    val schoolYear = when {
        span != null -> "${span.groupValues[1]}-${span.groupValues[2]}"
        else -> Regex("(\\d{4})").find(text)?.groupValues?.get(1) ?: return text
    }

    val half = when {
        text.contains("第一学期") || text.contains("上学期") -> "S1"
        text.contains("第二学期") || text.contains("下学期") -> "S2"
        else -> {
            // 形如 2026-2027-1 的代码式写法：末位学期号
            val tail = Regex("(\\d)\\s*$").find(text)
            when (tail?.groupValues?.get(1)) {
                "1" -> "S1"
                "2" -> "S2"
                else -> return text
            }
        }
    }
    return "$schoolYear-$half"
}

/**
 * 顶部实时状态。
 *
 * 拆成三段而不是两段：`title` 说「在上什么课」，`detail` 说时间地点，`badge` 只放
 * 一个数字化的结论（还剩多久 / 还有多久开始）。
 *
 * 之所以把结论单独拎出来：之前它拼在 detail 末尾（「… · 还有 65 分钟下课」），
 * 一行放不下就被省略号吃掉，最要紧的那个数正好被吃掉；单独放右侧后，
 * 它有自己的位置，被省略的只会是教室名。
 */
data class StatusHeadline(
    val title: String,
    val detail: String,
    /** 右侧的状态徽标；空串不显示。 */
    val badge: String,
    /** 0 = 正常/进行中，1 = 已结束，2 = 没课 */
    val tone: Int,
)

/** 距离下课还有多久：「还剩 65 分」/「还剩 1 小时 5 分」。 */
fun remainingLabel(minutes: Int): String {
    val left = minutes.coerceAtLeast(0)
    if (left <= 0) return "即将下课"
    if (left < 60) return "还剩 $left 分"
    val h = left / 60
    val m = left % 60
    return if (m > 0) "还剩 $h 小时 $m 分" else "还剩 $h 小时"
}

fun headlineOf(lessons: List<Lesson>, now: Int): StatusHeadline {
    val ongoing = ongoingLesson(lessons, now)
    if (ongoing != null) {
        return StatusHeadline(
            title = "正在上课 · ${ongoing.course}",
            detail = "${ongoing.startTime}–${ongoing.endTime} · " +
                (if (ongoing.place.isNotBlank()) ongoing.place else "地点待定"),
            badge = remainingLabel(ongoing.endMinute - now),
            tone = 0,
        )
    }
    val next = nextLesson(lessons, now)
    if (next != null) {
        return StatusHeadline(
            title = "下一节 · ${next.course}",
            detail = "${next.startTime}–${next.endTime} · " +
                (if (next.place.isNotBlank()) next.place else "地点待定"),
            badge = deltaLabel(next.startMinute, now),
            tone = 0,
        )
    }
    if (lessons.isNotEmpty()) {
        val last = lessons.maxByOrNull { it.endMinute }!!
        return StatusHeadline(
            title = "今天的课已上完",
            detail = "共 ${lessons.size} 节 · ${last.endTime} 放学",
            badge = "",
            tone = 1,
        )
    }
    return StatusHeadline(
        title = "今天没有课",
        detail = "没有排课，可以看看本周课表",
        badge = "",
        tone = 2,
    )
}

// ---------------------------------------------------------------------------
// 下次上课：FREE 状态下用户真正想知道的东西
// ---------------------------------------------------------------------------

/**
 * 下次上课的那一天。
 *
 * 只在「今天的课上完 / 今天没课」时用得上，但必须扫全学期课表：
 * 下一节可能在后天，也可能在下周（周五上完课后的「下次」就是下周一）。
 */
data class NextClassDay(
    val date: LocalDate,
    /** 那天的全部课程，按开始时间升序。 */
    val lessons: List<Lesson>,
    /** 距今天几天，0 = 今天（今天还有没开始的课）。 */
    val daysAhead: Int,
) {
    val first: Lesson get() = lessons.first()
}

/**
 * 找「此刻之后最近的上课日」。
 *
 * 判定用的是「还没开始的课」：今天的课全部结束后，今天的候选自然为空，
 * 于是往后找下一个有课的日子。整学期都没课（放假/期末）时返回 null。
 */
fun nextClassDay(
    weeks: List<Week>,
    today: LocalDate = LocalDate.now(),
    now: Int = nowMinuteOf(),
): NextClassDay? {
    if (weeks.isEmpty()) return null
    val todayIso = today.toString()
    val upcoming = weeks.asSequence()
        .flatMap { week -> week.lessons.asSequence() }
        // ISO 日期字符串的字典序即时间序，省一次解析
        .filter { it.date > todayIso || (it.date == todayIso && it.startMinute > now) }
        .toList()
    if (upcoming.isEmpty()) return null
    val date = upcoming.minOf { it.date }
    val picked = LocalDate.parse(date)
    return NextClassDay(
        date = picked,
        lessons = upcoming.filter { it.date == date }.sortedBy { it.startMinute },
        daysAhead = ChronoUnit.DAYS.between(today, picked).toInt(),
    )
}

/**
 * 下次上课的日期标签：「明天 11月11日」。
 *
 * 三天以后不再用「后天」这类相对说法——「5 天后」既不如「下周一」直观，
 * 又容易和「第几周」混在一起，索性直接给周几 + 日期。
 */
fun nextDayLabel(date: LocalDate, today: LocalDate = LocalDate.now()): String {
    val days = ChronoUnit.DAYS.between(today, date).toInt()
    val head = when (days) {
        0 -> "今天"
        1 -> "明天"
        2 -> "后天"
        else -> weekdayLabel(date.dayOfWeek.value - 1)
    }
    return "$head ${date.mdLabel()}"
}

/** 当前时间 HH:mm。 */
fun clockLabel(now: Int): String =
    "%d:%02d".format(now / 60, now % 60)

// ---------------------------------------------------------------------------
// 考试倒计时
// ---------------------------------------------------------------------------

/** 一场还没考完的考试，带着距今天数。 */
data class ExamCountdown(
    val exam: Exam,
    /** 距今天几天，0 = 今天。 */
    val daysAhead: Int,
) {
    /** 这场考试是否已经在进行。 */
    fun running(now: Int): Boolean = daysAhead == 0 && exam.startMinute <= now
}

/**
 * 接下来要考的几场，按日期、开始时刻升序。
 *
 * 只留「还没考完」的：今天已经结束的那场不该继续挂着倒计时，否则考完当天
 * 卡片还赖在那儿说「今天」。日期解析失败的脏记录直接跳过 —— 一条坏数据
 * 不该让整张卡消失。
 *
 * [limit] 限制展示条数：概览只要「最近要考什么」的提示，完整清单在考试页。
 */
fun upcomingExams(
    exams: List<Exam>,
    today: LocalDate = LocalDate.now(),
    now: Int = nowMinuteOf(),
    limit: Int = 3,
): List<ExamCountdown> {
    if (exams.isEmpty() || limit <= 0) return emptyList()
    val todayIso = today.toString()
    return exams.asSequence()
        .mapNotNull { exam ->
            val date = try {
                LocalDate.parse(exam.date)
            } catch (e: DateTimeParseException) {
                null
            } ?: return@mapNotNull null
            if (exam.date < todayIso) return@mapNotNull null
            // 今天这场：结束时刻早于此刻就算考完了
            if (exam.date == todayIso && exam.endMinute <= now) return@mapNotNull null
            ExamCountdown(exam, ChronoUnit.DAYS.between(today, date).toInt())
        }
        // ISO 日期字符串的字典序即时间序，与考试页同一套排序口径
        .sortedWith(compareBy({ it.exam.date }, { it.exam.startMinute }, { it.exam.course }))
        .take(limit)
        .toList()
}

/** 便于测试注入时间。 */
fun nowMinuteOf(time: LocalTime = LocalTime.now()): Int = time.hour * 60 + time.minute

/**
 * 把教室地点拆成「校区 / 教室」两部分。
 *
 * 数据来源：`DataService.placeOf()` 把教务返回的 `xqmc`（校区）与 `jxcdmc`（教室）
 * 用空格拼成一个字段，形如「开元校区 XD415」。
 *
 * 拆分策略（按可靠性从高到低）：
 *  1. 字符串里有空格 → 按**第一个**空格拆：空格前是校区，其余是教室。
 *     校区名本身不会含空格，教室名可能有，所以取第一个空格最稳。
 *  2. 没有空格 → 尝试识别「校区 + 教室」的粘连写法：
 *     找第一个数字的位置，数字前若以「校区/学院/楼/区」等结尾就当校区切开。
 *  3. 都识别不出 → 整串当教室，校区留空，绝不丢信息。
 *
 * 返回的 cam 恒为 1 或 2 行，保证所有卡片的文字块高度一致。
 */
data class PlaceParts(
    val campus: String,
    val room: String,
) {
    /** 用于渲染的行：有校区就两行，没有就一行。 */
    val lines: List<String> get() = when {
        campus.isBlank() -> if (room.isBlank()) emptyList() else listOf(room)
        room.isBlank() -> listOf(campus)
        else -> listOf(campus, room)
    }
}

/** 校区名的结尾特征词，用于识别没有空格的分隔。 */
private val CAMPUS_SUFFIXES = listOf("校区", "校区本部", "学院", "教学区", "本部")

fun placePartsOf(place: String): PlaceParts {
    val text = place.trim()
    if (text.isEmpty()) return PlaceParts("", "")

    // 策略 1：按第一个空格拆
    val space = text.indexOf(' ')
    if (space > 0 && space < text.lastIndex) {
        val campus = text.substring(0, space).trim()
        val room = text.substring(space + 1).trim()
        if (campus.isNotEmpty() && room.isNotEmpty()) return PlaceParts(campus, room)
    }

    // 策略 2：无空格，找「校区/学院」等结尾词后切开
    CAMPUS_SUFFIXES.forEach { suffix ->
        val idx = text.indexOf(suffix)
        if (idx >= 0) {
            val cut = idx + suffix.length
            if (cut < text.length) {
                val campus = text.substring(0, cut).trim()
                val room = text.substring(cut).trim()
                if (campus.isNotEmpty() && room.isNotEmpty()) return PlaceParts(campus, room)
            }
        }
    }

    // 策略 3：整串以校区后缀结尾 → 只有校区，没有教室号
    if (CAMPUS_SUFFIXES.any { text.endsWith(it) }) {
        return PlaceParts(text, "")
    }

    // 策略 4：兜底——整串当教室，校区留空，信息不丢
    return PlaceParts("", text)
}

// ---------------------------------------------------------------------------
// 学期代码规范化
// ---------------------------------------------------------------------------
// 实现在 data/TermCode.kt，这里只保留界面层习惯用的入口名，避免 UI 直接依赖 data 层细节。

/** 学期代码归一化（202601 / 2025-2026-2 → 2026-2027-S1 / 2025-2026-S2）。 */
fun termKey(code: String): String = TermCode.key(code)

/** 学期代码 → 显示用短标签；无法识别则原样返回。 */
fun termDisplay(code: String): String = TermCode.key(code)

/**
 * 学期代码 → 筛选胶囊上的极简标签，如 `25–26 秋`。
 *
 * 顶部筛选条一行要放下 4~6 个学期，`2025-2026-S1` 这种写法会把整行撑爆；
 * 缩成「学年 + 秋/春」既够辨认，又不会挤。
 */
fun termChipLabel(code: String): String {
    val key = TermCode.key(code)
    val match = Regex("""(\d{4})-(\d{4})-S([12])""").matchEntire(key) ?: return key
    val (start, _, half) = match.destructured
    val short = start.takeLast(2)
    val next = (start.toInt() + 1) % 100
    return "$short–%02d %s".format(next, if (half == "1") "秋" else "春")
}

/** 合并考试与成绩两个来源的学期，归一去重后倒序。 */
fun mergeTerms(examCodes: List<String>, gradeCodes: List<String>): List<String> =
    TermCode.merge(examCodes, gradeCodes)

// ---------------------------------------------------------------------------
// 课表纵向缩放：按文字行数自动决定每分钟占多少 dp
// ---------------------------------------------------------------------------

/** 课程卡里一行文字的高度估算（labelSmall 行高约 17dp，留一点余量）。 */
private const val LINE_HEIGHT_DP = 18f

/** 课程卡上下内边距合计。 */
private const val CARD_PADDING_DP = 8f

/**
 * 一节课的卡片最少需要多高。
 *
 * 课程名 1 行 + 地点行数（最多 2 行），保证不把文字挤掉。
 */
fun cardHeightFor(lesson: Lesson): Float {
    val placeLineCount = placePartsOf(lesson.place).lines.size
    val lines = 1f + placeLineCount
    return lines * LINE_HEIGHT_DP + CARD_PADDING_DP
}

/**
 * 按文字行数反推「有效分钟 → dp」的缩放系数。
 *
 * 思路：每节课的纵向高度 = 课程时长 × 缩放系数，这个高度必须装得下它的文字。
 * 于是对每节课算出 `需要的高度 / 时长`，取最大值作为缩放系数——
 * 这样最短的那节课也不会把文字挤掉，长的课自然更宽松。
 *
 * [minScale] 是最紧凑时的基准，[maxScale] 防止课特别短时把整张表拉得过长。
 */
fun autoScale(
    lessons: List<Lesson>,
    minScale: Float = 1.0f,
    maxScale: Float = 1.5f,
): Float {
    var scale = minScale
    lessons.forEach { lesson ->
        val duration = lesson.endMinute - lesson.startMinute
        if (duration <= 0) return@forEach
        val required = cardHeightFor(lesson) / duration
        if (required > scale) scale = required
    }
    return scale.coerceAtMost(maxScale)
}

// ---------------------------------------------------------------------------
// 今日课程导航轴（时间轴）的显示模型
// ---------------------------------------------------------------------------

/**
 * 时间轴上的一个节点。
 *
 * 只有两种节点：课程、此刻。**空档不占节点**——没课就是没课，
 * 不需要画一行东西占住位置。
 */
sealed interface AxisNode {
    data class LessonNode(val entry: TimelineEntry) : AxisNode

    /**
     * 此刻。[free] 表示此刻没课（课间 / 饭点 / 今天课上完了）。
     * FREE 是「此刻空闲」这个状态，永远跟着此刻走，不单独成行。
     */
    data class NowNode(val atMinute: Int, val free: Boolean) : AxisNode
}

/** 此刻是否空闲：不在任何一节课的时间区间内。 */
fun isFreeNow(lessons: List<Lesson>, now: Int): Boolean =
    lessons.none { now >= it.startMinute && now <= it.endMinute }

/**
 * 生成今日课程导航轴。
 *
 * 规则：
 *  1. 课程按开始时间升序排列，每节课一个节点；
 *  2. **正在上课时只有一个「现在」——就是那节课本身**，不再额外插一行：
 *     之前「现在」按时间顺序插进去，会落在这节课之后、下一节之前，读起来像
 *     「这节已经下课了、现在是课间」，把最要紧的事实说反了；
 *  3. 空闲时（课间 / 饭点 / 还没到第一节课）插一行「现在」，位置在下一节课之前；
 *  4. 「现在」是否显示 FREE 由 [isFreeNow] 决定，与空档长度无关。
 */
fun todayAxis(lessons: List<Lesson>, now: Int): List<AxisNode> {
    val entries = timelineOf(lessons, now)
    if (entries.isEmpty()) {
        // 今天没课：也只有一个「此刻」节点，且标记为空闲
        return listOf(AxisNode.NowNode(now, free = true))
    }
    if (entries.any { it.phase == LessonPhase.Ongoing }) {
        // 上课中：这节课自身承载「此刻」，见规则 2
        return entries.map { AxisNode.LessonNode(it) }
    }
    val free = isFreeNow(lessons, now)
    val out = ArrayList<AxisNode>(entries.size + 1)
    var placed = false
    entries.forEach { entry ->
        if (!placed && now < entry.lesson.startMinute) {
            out.add(AxisNode.NowNode(now, free))
            placed = true
        }
        out.add(AxisNode.LessonNode(entry))
    }
    if (!placed) out.add(AxisNode.NowNode(now, free))
    return out
}

/**
 * 概览首行那个称呼。
 *
 * 三种输入都可能缺：没登录（no realName）、昵称没设过（空串）、昵称只有空格。
 * 一律回落到「同学」—— 第一行大字是每天第一眼看到的东西，宁可朴素，
 * 也不能是空白、半个学号或一个「null」。
 */
internal fun overviewName(mode: NameMode, nickname: String, realName: String?): String {
    val real = realName?.trim().orEmpty()
    val nick = nickname.trim()
    return when (mode) {
        NameMode.Real -> real.ifEmpty { "同学" }
        NameMode.Nick -> nick.ifEmpty { "同学" }
    }
}
