package com.luolit.app.feature.overview

import com.luolit.app.core.model.CourseColor
import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.TermCode
import com.luolit.app.core.model.Week
import com.luolit.app.model.RefreshMark
import com.luolit.app.core.model.mdLabel
import com.luolit.app.core.model.weekdayLabelOfIso
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * 六条数据流 + 卡片排布 + 此刻 → 概览页 UI 状态。
 *
 * 只算「这一页要显示什么」，不碰网络、不碰磁盘、不碰 Android。
 * 时间全部从参数进来（[today] / [nowMinute] / [nowMillis]），否则「正在上课」「还剩多久」
 * 「上次读到几点」这三类东西在单测里根本断言不了。
 *
 * ## 为什么把「有没有内容」算在 mapper 里
 *
 * 卡片排布（[OverviewLayout]）只说「用户想不想要这张卡」，不说「这张卡现在有没有东西可显示」。
 * 两个条件都满足才渲染：用户开着「校园卡」但没绑卡时，首页不该摆一张写着「绑定后可见」的空壳
 * —— 绑定入口在设置里，首页摆空壳只会让人以为加载失败。
 *
 * 唯一的例外是课程状态卡：只要**有快照**它就永远有话可说（哪怕「今天没有课」），
 * 所以有快照时它总是渲染。没有快照时整页都很空，交给页面的空态去说明原因 ——
 * 把「还没读到数据」画成「今天没有课」会让人真的以为今天没课。
 */
fun overviewUiStateOf(
    snapshot: Snapshot?,
    layout: OverviewLayout,
    nameMode: com.luolit.app.model.NameMode,
    nickname: String,
    card: com.luolit.app.model.CardUiState,
    power: com.luolit.app.model.PowerUiState,
    bath: com.luolit.app.model.BathUiState,
    checkin: com.luolit.app.model.CheckinUiState,
    manualExams: List<Exam>,
    isLoading: Boolean = false,
    isRefreshing: Boolean = false,
    readOnly: Boolean = false,
    expired: Boolean = false,
    refreshMark: RefreshMark = RefreshMark.None,
    refreshReason: String? = null,
    today: LocalDate = LocalDate.now(),
    nowMinute: Int = nowMinuteOf(),
    nowMillis: Long = System.currentTimeMillis(),
): OverviewUiState {
    val data = snapshot?.data
    val weeks = data?.weeks.orEmpty()
    val todayIso = today.toString()
    // 今天在哪一周：优先按「今天落在哪一周」，教务的 currentWeek 周末会提前跳变
    val week = weeks.firstOrNull { w -> w.days.any { it.date == todayIso } }
        ?: weeks.firstOrNull { it.no == data?.currentWeek }
        ?: weeks.firstOrNull()
    val lessons = week?.lessonsOn(todayIso).orEmpty()

    val built = buildCards(
        weeks = weeks,
        lessons = lessons,
        week = week,
        snapshot = snapshot,
        card = card,
        power = power,
        bath = bath,
        checkin = checkin,
        manualExams = manualExams,
        today = today,
        nowMinute = nowMinute,
        nowMillis = nowMillis,
    )

    // 按用户排布逐格取：排布里有、且这一格确实有内容的才画。
    // 用 mapNotNull 而不是先过滤再排序 —— 排布里的隐藏项已经不在 visible 里了，
    // 这里只负责把「没数据」那一格丢掉，位置关系仍由 layout.visible 决定。
    val bySection = built.associateBy { it.section }
    val cards = layout.visible.mapNotNull { bySection[it] }

    return OverviewUiState(
        greeting = "${greetingOf(nowMinute / 60)}，${overviewName(nameMode, nickname, snapshot?.user?.name)}",
        dateLabel = dateLabelOf(today),
        cards = cards,
        isLoading = isLoading,
        isRefreshing = isRefreshing,
        readOnly = readOnly,
        expired = expired,
        refreshNotice = refreshNoticeOf(refreshMark, refreshReason),
        hasSnapshot = snapshot != null,
    )
}

/**
 * [RefreshMark] + 原因 → 概览页那条提示。
 *
 * `None` 不显示任何东西（首屏进来就是这个状态，不该有横幅）；`Ok` 也只给一句短的，
 * 因为它紧跟着下拉动作出现，用户已经知道自己在刷新。
 *
 * 原因由 `EduController.refresh` 算好（见 `refreshReasonLabel`），这里不重复判断
 * 「为什么失败」—— 那需要知道 jw / card 各自的授权结果，mapper 拿不到那些细节。
 */
private fun refreshNoticeOf(mark: RefreshMark, reason: String?): RefreshNotice? {
    val text = reason?.trim().orEmpty().ifBlank { null }
    return when (mark) {
        RefreshMark.None -> null
        // 成功时标题已经说完，第二行留空
        RefreshMark.Ok -> RefreshNotice("已更新", null, RefreshNotice.Tone.Ok)
        RefreshMark.Notice -> RefreshNotice(
            "没有更新",
            text ?: "没有可用账户",
            RefreshNotice.Tone.Notice,
        )
        // 一半成功：标题不能写「刷新失败」（课表确实是新的），也不能写「已更新」
        // （余额还停在旧数字上）。标题只说「更新了一部分」，哪个账户没成由副标题交代。
        RefreshMark.Partial -> RefreshNotice(
            "更新了一部分",
            text ?: "部分账户未更新",
            RefreshNotice.Tone.Notice,
        )
        RefreshMark.Warn -> RefreshNotice(
            "刷新失败",
            text ?: "请检查网络后重试",
            RefreshNotice.Tone.Warn,
        )
    }
}

/**
 * 生成全部**有内容**的卡片，顺序按枚举（真正的顺序由调用方按排布重排）。
 *
 * 拆出来是为了让「哪些卡有内容」这一条规则集中在一处：八种卡各自的进入条件
 * 都在这里，看一遍就知道首页会长什么样。
 */
private fun buildCards(
    weeks: List<Week>,
    lessons: List<Lesson>,
    week: Week?,
    snapshot: Snapshot?,
    card: com.luolit.app.model.CardUiState,
    power: com.luolit.app.model.PowerUiState,
    bath: com.luolit.app.model.BathUiState,
    checkin: com.luolit.app.model.CheckinUiState,
    manualExams: List<Exam>,
    today: LocalDate,
    nowMinute: Int,
    nowMillis: Long,
): List<OverviewCardUi> {
    val out = ArrayList<OverviewCardUi>(OverviewSection.entries.size)

    // 课程状态：**有快照才画**。
    //
    // 这里曾经无条件画，于是全新安装（没有快照）时首页写着「今天没有课 ·
    // 本学期没有更晚的课了」—— 把「没读到数据」说成了「没有课」，是这个页面
    // 最容易骗到人的一句话。没有快照时留白更诚实，由页面给空态。
    if (snapshot != null) {
        out += buildTimeline(lessons = lessons, weeks = weeks, today = today, nowMinute = nowMinute)
    }

    // 校园卡：绑过卡、或者曾经读到过余额。两者都没有 = 没数据，不摆空壳
    if (card.bound || card.hasBalance) {
        out += buildBalance(card = card, nowMillis = nowMillis)
    }

    // 电费：读到过读数才画
    if (power.hasData) {
        out += buildPower(power = power, nowMillis = nowMillis)
    }

    // 澡堂：只有「手上有一个待用订单」才值得占首页一格。
    // 没订单时这张卡只能说「去预约」，那是澡堂页的事
    bath.activeOrder?.let { order ->
        out += buildBath(bath = bath, nowMinute = nowMinute)
    }

    // 查寝：绑过且读到过状态才画
    if (checkin.bound && checkin.loaded) {
        out += buildCheckin(checkin)
    }

    // 考试倒计时：「还没考完」的最近几场，一场都没有时整块不出现
    val exams = upcomingExams(
        exams = com.luolit.app.core.data.jw.ManualExam.merge(snapshot?.data?.exams.orEmpty(), manualExams),
        today = today,
        now = nowMinute,
    )
    if (exams.isNotEmpty()) {
        out += buildExams(exams = exams, today = today, nowMinute = nowMinute)
    }

    // 学期进度：没有周次数据时整块不出现
    semesterProgress(weeks, snapshot?.data?.currentWeek ?: 0, today)?.let { progress ->
        out += OverviewCardUi.Semester(
            progress = progress,
            shortTerm = shortTermLabel(snapshot?.data?.term?.label.orEmpty()),
            loads = weekLoads(weeks),
        )
    }

    // 这一周：没有当前周就不画（开学前、放假后都可能没有）
    if (week != null) {
        out += buildThisWeek(week = week, today = today)
    }

    return out
}

// ---------------------------------------------------------------------------
// 课程状态卡
// ---------------------------------------------------------------------------

private fun buildTimeline(
    lessons: List<Lesson>,
    weeks: List<Week>,
    today: LocalDate,
    nowMinute: Int,
): OverviewCardUi.Timeline {
    val headline = headlineOf(lessons, nowMinute)
    // tone 1 = 今天的课上完了，2 = 今天没课。两种都是「此刻彻底空闲」
    val free = headline.tone != 0
    val nextDay = if (free) nextClassDay(weeks, today, nowMinute) else null
    val entries = timelineOf(lessons, nowMinute)
    val hasOngoing = entries.any { it.phase == LessonPhase.Ongoing }

    // 折叠态的强调色：正在上/下一节那门课的颜色；空闲时没有颜色可用
    val colorIndex = if (free) {
        -1
    } else {
        entries.firstOrNull { it.phase != LessonPhase.Done }
            ?.let { CourseColor.indexOf(it.lesson.course) } ?: -1
    }

    // 空闲时展开看的是「下次上课」，有课时看今天的时间轴。
    // 两支共用同一套行模型，行高与胶囊位置天然一致
    val panelTitle: String
    val panelMeta: String
    val nodes: List<TimelineNodeUi>
    var moreHint = ""
    if (free) {
        panelTitle = "下次上课"
        if (nextDay == null) {
            panelMeta = "本学期没有更晚的课"
            nodes = emptyList()
        } else {
            panelMeta = "${nextDayLabel(nextDay.date, today)} · 共 ${nextDay.lessons.size} 节"
            // 最多铺 5 节：再多就把概览撑得很长，剩下的去课表页看
            val shown = nextDay.lessons.take(NEXT_DAY_LIMIT)
            nodes = shown.mapIndexed { i, lesson ->
                lesson.toNode(
                    phase = LessonPhase.Upcoming,
                    pill = null,
                    footer = null,
                )
            }
            if (nextDay.lessons.size > NEXT_DAY_LIMIT) {
                moreHint = "…还有 ${nextDay.lessons.size - NEXT_DAY_LIMIT} 节，去课表看"
            }
        }
    } else {
        panelTitle = "今天"
        panelMeta = if (lessons.isEmpty()) "没有排课" else "${lessons.size} 节"
        nodes = todayAxis(lessons, nowMinute).map { node ->
            when (node) {
                is AxisNode.LessonNode -> {
                    val entry = node.entry
                    val lesson = entry.lesson
                    val pill = when (entry.phase) {
                        LessonPhase.Ongoing -> "上课中"
                        LessonPhase.Done -> "已结束"
                        LessonPhase.Upcoming -> deltaLabel(lesson.startMinute, nowMinute)
                    }
                    lesson.toNode(
                        phase = entry.phase,
                        pill = pill,
                        // 上课中那一行就是「现在」：剩余时间已经在标题徽标里，
                        // 这里只标时刻，避免同一件事写两遍
                        footer = if (entry.phase == LessonPhase.Ongoing) "现在 ${clockLabel(nowMinute)}" else null,
                    )
                }

                is AxisNode.NowNode -> TimelineNodeUi.Now(
                    clock = clockLabel(node.atMinute),
                    free = node.free,
                )
            }
        }
    }

    return OverviewCardUi.Timeline(
        headline = headline,
        hint = if (free) nextHint(nextDay, today) else headline.detail,
        colorIndex = colorIndex,
        hasOngoing = hasOngoing,
        panelTitle = panelTitle,
        panelMeta = panelMeta,
        nodes = nodes,
        moreHint = moreHint,
    )
}

/** 展开区最多铺几节课。 */
private const val NEXT_DAY_LIMIT = 5

private fun Lesson.toNode(
    phase: LessonPhase,
    pill: String?,
    footer: String?,
): TimelineNodeUi.Lesson = TimelineNodeUi.Lesson(
    startTime = startTime,
    endTime = endTime,
    course = course,
    sectionLabel = sectionLabel,
    place = place,
    phase = phase,
    colorIndex = CourseColor.indexOf(course),
    pill = pill.orEmpty(),
    footer = footer,
)

// ---------------------------------------------------------------------------
// 校园卡
// ---------------------------------------------------------------------------

private fun buildBalance(
    card: com.luolit.app.model.CardUiState,
    nowMillis: Long,
): OverviewCardUi.Balance {
    // 卡号与部门各取有值的那一段，用 · 连起来；都空就留空串
    val detail = listOf(card.cardNo, card.department)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
    return OverviewCardUi.Balance(
        balance = card.balance,
        holder = card.name,
        detail = detail,
        staleLabel = card.at.takeIf { it > 0L }?.let { staleOf(it, nowMillis) }.orEmpty(),
        busy = card.busy,
        // 有数字 + 有错误 = 「过期但有用」，数字压暗显示；没数字时的空态由卡片自己说
        failed = card.error != null && card.hasBalance,
        // 会话失效时不显示充值按钮：点了也只会弹「请重新登录」，
        // 那等于在错误的地方放一个假按钮
        canRecharge = card.canRecharge && card.error == null,
        recharging = card.recharging,
    )
}

// ---------------------------------------------------------------------------
// 电费
// ---------------------------------------------------------------------------

private fun buildPower(
    power: com.luolit.app.model.PowerUiState,
    nowMillis: Long,
): OverviewCardUi.Power {
    val room = listOf(power.building, power.room)
        .filter { it.isNotBlank() }
        .joinToString(" ")
    val forecast = when {
        power.forecastText.isNotBlank() -> power.forecastText
        power.daysLeft != null -> "预计还能用 ${power.daysLeft} 天"
        else -> "样本还不够，多用几天就能预估"
    }
    return OverviewCardUi.Power(
        room = room,
        kwh = power.kwh,
        money = power.money,
        forecast = forecast,
        staleLabel = power.at.takeIf { it > 0L }?.let { staleOf(it, nowMillis) }.orEmpty(),
        busy = power.busy,
        // 与余额卡同理：会话失效时不给按钮，否则点下去必然失败
        canRecharge = power.canRecharge && power.error == null,
        recharging = power.recharging,
    )
}

// ---------------------------------------------------------------------------
// 澡堂
// ---------------------------------------------------------------------------

private fun buildBath(
    bath: com.luolit.app.model.BathUiState,
    nowMinute: Int,
): OverviewCardUi.Bath {
    val order = bath.activeOrder
    // 时段是「14:00-14:30」这种写法，展示时换成 en dash；拆不开就原样给
    val range = order?.let { "${it.beginTime}–${it.endTime}" }.orEmpty()
    val remaining = order?.let { leftMinutesOf(it.beginTime, it.endTime, nowMinute) }?.let { left ->
        if (left > 0) "还剩 $left 分钟" else ""
    }.orEmpty()
    val place = listOf(order?.bathroomName.orEmpty(), order?.bathroomCode.orEmpty())
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" · ")
    return OverviewCardUi.Bath(
        code = order?.verificationCode.orEmpty(),
        place = place,
        timeRange = range,
        remaining = remaining,
        freeTerminals = bath.freeTerminals,
    )
}

/**
 * 订单还剩多少分钟。
 *
 * 用「结束时刻 - 现在」而不是「开始时刻 + 时长」：教务给的时段就是绝对的钟点，
 * 而且手机跨过零点、订单跨到第二天时，绝对钟点仍然算得对。
 * 解析失败返回 null（脏数据不该让整张卡消失）。
 */
private fun leftMinutesOf(begin: String, end: String, nowMinute: Int): Int? {
    val to = Lesson.minutesOf(end)
    val from = Lesson.minutesOf(begin)
    if (to <= 0 || from <= 0) return null
    // 跨零点：结束时刻比开始小时说明过了一天
    val endAbs = if (to < from) to + 24 * 60 else to
    return (endAbs - nowMinute).coerceAtLeast(0)
}

// ---------------------------------------------------------------------------
// 查寝
// ---------------------------------------------------------------------------

private fun buildCheckin(checkin: com.luolit.app.model.CheckinUiState): OverviewCardUi.Checkin {
    val distance = checkin.distanceMeters?.let { meters ->
        val name = checkin.nearestName.ifBlank { "签到点" }
        "距 $name $meters 米"
    }.orEmpty()
    return OverviewCardUi.Checkin(
        statusText = checkin.statusText.ifBlank { if (checkin.hasQd) "已签到" else "今天还没签到" },
        signed = checkin.hasQd,
        signedAt = checkin.qdsj,
        distance = distance,
    )
}

// ---------------------------------------------------------------------------
// 考试倒计时
// ---------------------------------------------------------------------------

private fun buildExams(
    exams: List<ExamCountdown>,
    today: LocalDate,
    nowMinute: Int,
): OverviewCardUi.Exams {
    val first = exams.first()
    return OverviewCardUi.Exams(
        next = first.toExamUi(today, nowMinute),
        rest = exams.drop(1).map { it.toExamUi(today, nowMinute) },
    )
}

private fun ExamCountdown.toExamUi(today: LocalDate, nowMinute: Int): ExamCountdownUi {
    val exam = this.exam
    val running = running(nowMinute)
    // 大数字：进行中说「进行中」，今天就考说「今天」，其余给天数
    val big = when {
        running -> "进行中"
        daysAhead == 0 -> "今天"
        else -> daysAhead.toString()
    }
    val unit = if (!running && daysAhead > 0) "天后" else ""
    val shortLabel = when {
        running -> "进行中"
        daysAhead == 0 -> "今天"
        daysAhead == 1 -> "明天"
        else -> "$daysAhead 天后"
    }
    return ExamCountdownUi(
        course = exam.course,
        schedule = examScheduleOf(exam),
        place = examPlaceOf(exam),
        note = exam.note,
        big = big,
        unit = unit,
        shortLabel = shortLabel,
        running = running,
    )
}

/** 「11月17日 周二 · 09:00–11:00」：用周几而不是相对说法，考期跨周时才看得准。 */
private fun examScheduleOf(exam: Exam): String {
    val date = try {
        LocalDate.parse(exam.date)
    } catch (e: DateTimeParseException) {
        null
    }
    val day = if (date == null) {
        exam.date.ifBlank { "日期未定" }
    } else {
        "${date.mdLabel()} ${weekdayLabelOfIso(date.dayOfWeek.value)}"
    }
    val span = if (exam.endTime.isBlank()) exam.startTime else "${exam.startTime}–${exam.endTime}"
    return if (span.isBlank()) day else "$day · $span"
}

/** 考场行：有座位号就带上，没有就只说地点，都没有说「待定」。 */
private fun examPlaceOf(exam: Exam): String =
    listOf(exam.place, exam.seat).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "考场待定" }

// ---------------------------------------------------------------------------
// 这一周
// ---------------------------------------------------------------------------

/**
 * 4 个大节的划分。
 *
 * 按**节次区间**而不是时间：午休边界因校区而异（有的 11:40 下课、有的 12:10），
 * 但「第 1-2 节是上午前段」在所有课表里都一样。
 * 最后一格 `7..12` 收得宽，因为晚课可能排到第 11、12 节。
 */
private val SLOT_RANGES = listOf(1..2, 3..4, 5..6, 7..12)

private fun buildThisWeek(week: Week, today: LocalDate): OverviewCardUi.ThisWeek {
    val todayIso = today.toString()
    val from = runCatching { LocalDate.parse(week.monday).mdLabel() }.getOrDefault(week.monday)
    val to = runCatching { LocalDate.parse(week.sunday).mdLabel() }.getOrDefault(week.sunday)
    val days = (0..6).map { offset ->
        // 用 week.monday 推算日期，而不是依赖 week.days 一定给满 7 天：
        // 教务偶尔少给一天，网格就塌成 6 列
        val date = runCatching { LocalDate.parse(week.monday).plusDays(offset.toLong()) }.getOrNull()
        val iso = date?.toString().orEmpty()
        val dayLessons = week.lessonsOn(iso)
        WeekDayUi(
            weekdayChar = weekdayCharOf(offset),
            isToday = iso == todayIso,
            slots = SLOT_RANGES.map { range ->
                val hits = dayLessons.filter { it.startSection in range }
                WeekSlotUi(
                    count = hits.size,
                    colorIndex = hits.firstOrNull()?.let { CourseColor.indexOf(it.course) } ?: 0,
                    // 一格只放一个色块时色块本身就说明「有课」，再叠字会糊；
                    // 一格挤了两门以上才需要首字来区分
                    initial = if (hits.size > 1) hits.first().course.take(1) else "",
                )
            },
        )
    }
    return OverviewCardUi.ThisWeek(range = "$from – $to", days = days)
}

/** 网格表头的单字：「一」…「日」。 */
private fun weekdayCharOf(index: Int): String = WEEKDAY_CHARS.getOrElse(index) { "" }

private val WEEKDAY_CHARS = listOf("一", "二", "三", "四", "五", "六", "日")

// ---------------------------------------------------------------------------
// 时刻
// ---------------------------------------------------------------------------

/**
 * 时间戳 → 「上次读到…」里的那个时刻。
 *
 * 只给钟点会产生歧义：缓存是昨天凌晨写的，今天下午看到「上次读到 3:15」，
 * 读者没法判断是今天凌晨还是昨天 —— 而这行字存在的意义正是说明数据有多旧。
 * 所以跨天就带日期，只在同一天里才只给钟点。
 */
private fun staleOf(millis: Long, nowMillis: Long): String {
    val time = try {
        LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
    } catch (e: Exception) {
        return ""
    }
    val now = try {
        LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault())
    } catch (e: Exception) {
        return "上次读到 ${"%d:%02d".format(time.hour, time.minute)}"
    }
    val clock = "%d:%02d".format(time.hour, time.minute)
    val sameDay = time.toLocalDate() == now.toLocalDate()
    return if (sameDay) "上次读到 $clock" else "上次读到 ${time.monthValue}月${time.dayOfMonth}日 $clock"
}