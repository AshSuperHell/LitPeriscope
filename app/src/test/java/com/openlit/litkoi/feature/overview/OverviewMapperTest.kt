package com.openlit.litkoi.feature.overview

import com.openlit.litkoi.core.data.campus.BathService
import com.openlit.litkoi.core.model.Exam
import com.openlit.litkoi.core.model.Lesson
import com.openlit.litkoi.core.model.Snapshot
import com.openlit.litkoi.core.model.Term
import com.openlit.litkoi.core.model.TimetableData
import com.openlit.litkoi.core.model.User
import com.openlit.litkoi.core.model.Week
import com.openlit.litkoi.core.model.WeekDay
import com.openlit.litkoi.model.BathUiState
import com.openlit.litkoi.model.CardUiState
import com.openlit.litkoi.model.AttendanceTaskUiState
import com.openlit.litkoi.model.AttendanceUiState
import com.openlit.litkoi.model.CheckinUiState
import com.openlit.litkoi.model.NameMode
import com.openlit.litkoi.model.PowerUiState
import com.openlit.litkoi.model.RefreshMark
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

//排布怎么应用，用户的顺序与显隐必须原样生效，没数据的格子要跳过而不是留空。
class OverviewMapperTest {


    //固定它，避免测试跟着当天日期漂。
    private val today = LocalDate.of(2026, 11, 6)

    private fun lesson(
        start: String,
        end: String,
        course: String = "高等数学",
        place: String = "教学楼 A101",
        startSection: Int = 1,
        endSection: Int = 2,
        date: String = today.toString(),
    ) = Lesson(
        date = date,
        weekday = LocalDate.parse(date).dayOfWeek.value,
        startTime = start,
        endTime = end,
        startSection = startSection,
        endSection = endSection,
        periods = endSection - startSection + 1,
        course = course,
        teacher = "张老师",
        place = place,
        week = 10,
    )

    private fun minute(hh: Int, mm: Int) = hh * 60 + mm

    private fun week(
        no: Int = 10,
        monday: String = "2026-11-02",
        lessons: List<Lesson> = emptyList(),
    ): Week {
        val start = LocalDate.parse(monday)
        val days = (0..6).map { offset ->
            val d = start.plusDays(offset.toLong())
            WeekDay(date = d.toString(), weekday = d.dayOfWeek.value)
        }
        return Week(
            no = no,
            monday = monday,
            sunday = days.last().date,
            days = days,
            lessons = lessons,
        )
    }

    private fun snapshot(
        weeks: List<Week> = emptyList(),
        currentWeek: Int = 10,
        termLabel: String = "2026-2027 学年第一学期",
        exams: List<Exam> = emptyList(),
        userName: String = "张三",
    ) = Snapshot(
        data = TimetableData(
            term = Term(code = "2026-2027-1", label = termLabel),
            currentWeek = currentWeek,
            today = today.toString(),
            weeks = weeks,
            exams = exams,
        ),
        user = User(name = userName),
    )

    private fun state(
        snapshot: Snapshot? = null,
        layout: OverviewLayout = OverviewLayout.Default,
        card: CardUiState = CardUiState(),
        power: PowerUiState = PowerUiState(),
        bath: BathUiState = BathUiState(),
        checkin: CheckinUiState = CheckinUiState(),
        attendance: AttendanceUiState = AttendanceUiState(),
        manualExams: List<Exam> = emptyList(),
        nowMinute: Int = minute(8, 0),
        readOnly: Boolean = false,
        expired: Boolean = false,
        refreshMark: RefreshMark = RefreshMark.None,
        refreshReason: String? = null,
        isLoading: Boolean = false,
        isRefreshing: Boolean = false,
    ) = overviewUiStateOf(
        snapshot = snapshot,
        layout = layout,
        nameMode = NameMode.Real,
        nickname = "",
        card = card,
        power = power,
        bath = bath,
        checkin = checkin,
        attendance = attendance,
        manualExams = manualExams,
        isLoading = isLoading,
        isRefreshing = isRefreshing,
        readOnly = readOnly,
        expired = expired,
        refreshMark = refreshMark,
        refreshReason = refreshReason,
        today = today,
        nowMinute = nowMinute,
        nowMillis = 0L,
    )

    private fun stateAt(nowMillis: Long, card: CardUiState = CardUiState()) = overviewUiStateOf(
        snapshot = snapshot(),
        layout = OverviewLayout.Default,
        nameMode = NameMode.Real,
        nickname = "",
        card = card,
        power = PowerUiState(),
        bath = BathUiState(),
        checkin = CheckinUiState(),
        manualExams = emptyList(),
        today = today,
        nowMinute = minute(8, 0),
        nowMillis = nowMillis,
    )

    private fun OverviewUiState.sections() = cards.map { it.section }

    private fun OverviewUiState.timeline() = cards.filterIsInstance<OverviewCardUi.Timeline>().single()

    private fun activeOrder(
        begin: String = "14:00",
        end: String = "14:30",
        code: String = "482913",
        name: String = "1 号楼",
        bathroomCode: String = "B01",
    ) = BathService.ActiveOrder(
        orderNo = "N1",
        bathroomCode = bathroomCode,
        bathroomName = name,
        orderDate = today.toString(),
        beginTime = begin,
        endTime = end,
        verificationCode = code,
        verificationType = "qr",
    )


    @Test
    fun `问候语按钟点分段`() {
        //姓名来自快照，没快照时会回落成「同学」，所以这里必须给 snapshot
        fun greet(at: Int) = state(snapshot = snapshot(), nowMinute = at).greeting
        assertEquals("早上好，张三", greet(minute(5, 0)))
        assertEquals("早上好，张三", greet(minute(8, 59)))
        assertEquals("上午好，张三", greet(minute(9, 0)))
        assertEquals("中午好，张三", greet(minute(12, 30)))
        assertEquals("下午好，张三", greet(minute(14, 0)))
        assertEquals("晚上好，张三", greet(minute(18, 0)))
        assertEquals("夜深了，张三", greet(minute(2, 0)))
    }

    @Test
    fun `凌晨也归到夜深了`() {
        assertEquals("夜深了，张三", state(snapshot = snapshot(), nowMinute = 0).greeting)
        assertEquals("夜深了，张三", state(snapshot = snapshot(), nowMinute = minute(4, 59)).greeting)
    }

    @Test
    fun `日期是月日加周几`() {
        assertEquals("11月6日 周五", state().dateLabel)
    }

    @Test
    fun `没有姓名时回落成同学`() {
        val s = state(snapshot = snapshot(userName = ""))
        assertEquals("早上好，同学", s.greeting)
    }


    @Test
    fun `没有快照时不画课程状态卡`() {
        //「没读到数据」和「今天没课」必须分开：后者会让人真的不去上课。
        val s = state(snapshot = null)
        assertTrue(s.cards.isEmpty())
        assertTrue(s.isEmpty)
        assertFalse(s.hasSnapshot)
    }

    @Test
    fun `有快照但今天没课时课程状态卡说没课`() {
        val s = state(snapshot = snapshot())
        assertTrue(s.hasSnapshot)
        val card = s.timeline()
        assertEquals("今天没有课", card.headline.title)
        assertEquals("下次上课", card.panelTitle)
        assertEquals("本学期没有更晚的安排", card.panelMeta)
        assertTrue(card.nodes.isEmpty())
    }

    @Test
    fun `有课且正在上课时展开今天的时间轴`() {
        val lesson = lesson("08:00", "09:40")
        val s = state(
            snapshot = snapshot(weeks = listOf(week(lessons = listOf(lesson)))),
            nowMinute = minute(8, 30),
        )
        val card = s.timeline()
        assertEquals(0, card.headline.tone)
        assertTrue(card.hasOngoing)
        assertEquals("今天", card.panelTitle)
        assertEquals("1 节", card.panelMeta)
        val row = card.nodes.filterIsInstance<TimelineNodeUi.Lesson>().single()
        assertEquals(LessonPhase.Ongoing, row.phase)
        assertEquals("上课中", row.pill)
        assertEquals("现在 8:30", row.footer)
    }

    @Test
    fun `下一节课给的是相对时间`() {
        val lesson = lesson("14:30", "16:10")
        val s = state(
            snapshot = snapshot(weeks = listOf(week(lessons = listOf(lesson)))),
            nowMinute = minute(8, 0),
        )
        val card = s.timeline()
        val row = card.nodes.filterIsInstance<TimelineNodeUi.Lesson>().single()
        assertEquals(LessonPhase.Upcoming, row.phase)
        assertEquals("6 小时 30 分后", row.pill)
        assertNull(row.footer)
    }

    @Test
    fun `今天课上完了转看下次上课`() {
        val done = lesson("08:00", "09:40")
        val tomorrow = lesson(
            start = "10:00",
            end = "11:40",
            course = "线性代数",
            date = "2026-11-07",
        )
        val s = state(
            snapshot = snapshot(weeks = listOf(week(lessons = listOf(done, tomorrow)))),
            nowMinute = minute(20, 0),
        )
        val card = s.timeline()
        assertEquals(1, card.headline.tone)
        assertEquals("下次上课", card.panelTitle)
        assertTrue(card.panelMeta.startsWith("明天 11月7日"))
        val row = card.nodes.filterIsInstance<TimelineNodeUi.Lesson>().single()
        assertEquals("线性代数", row.course)
        assertEquals(LessonPhase.Upcoming, row.phase)
        assertEquals("", row.pill)
    }

    @Test
    fun `下次上课最多铺五节并给出剩余提示`() {
        val tomorrow = (1..7).map { i ->
            lesson(
                start = "%02d:00".format(8 + i),
                end = "%02d:40".format(8 + i),
                course = "课$i",
                startSection = i,
                endSection = i,
                date = "2026-11-07",
            )
        }
        val s = state(
            snapshot = snapshot(weeks = listOf(week(lessons = tomorrow))),
            nowMinute = minute(8, 0),
        )
        val card = s.timeline()
        assertEquals(6, card.nodes.size)
        assertEquals("…还有 1 项，去课表看", card.moreHint)
    }

    @Test
    fun `明天只有考试时也进时间轴`() {
        val exam = Exam(
            date = today.plusDays(1).toString(),
            startTime = "09:00",
            endTime = "11:00",
            course = "高等数学",
            place = "A101",
        )
        val s = state(snapshot = snapshot(), manualExams = listOf(exam))
        val card = s.timeline()
        assertEquals("下次考试", card.panelTitle)
        val node = card.nodes.filterIsInstance<TimelineNodeUi.Lesson>().single()
        assertTrue(node.isExam)
        assertEquals("考试 · 高等数学", node.course)
        assertTrue("折叠态要提到这场考试：${card.hint}", card.hint.contains("高等数学"))
    }

    @Test
    fun `今天已结束的考试不再提示今天还有并切回下次安排`() {
        val doneExam = Exam(
            date = today.toString(),
            startTime = "08:00",
            endTime = "09:40",
            course = "java web",
            place = "待定",
        )
        val doneLesson = lesson("14:30", "16:10")
        val after = state(
            snapshot = snapshot(weeks = listOf(week(lessons = listOf(doneLesson)))),
            manualExams = listOf(doneExam),
            nowMinute = minute(21, 53),
        ).timeline()
        assertFalse("已结束的考试不应再提示今天还有：${after.hint}", after.hint.contains("今天还有"))
        assertEquals("下次上课", after.panelTitle)

        val during = state(
            snapshot = snapshot(),
            manualExams = listOf(doneExam),
            nowMinute = minute(8, 30),
        ).timeline()
        assertEquals("今天还有 1 场考试", during.hint)
        assertEquals("今天", during.panelTitle)
    }

    @Test
    fun `今天考完的考试不再进时间轴计数和节点`() {
        val doneExam = Exam(
            date = today.toString(),
            startTime = "08:00",
            endTime = "09:40",
            course = "java web",
            place = "待定",
        )
        //下午还有课：不能因为 free=false 就把已结束的考试继续算进「今天」
        val laterLesson = lesson("14:30", "16:10")
        val card = state(
            snapshot = snapshot(weeks = listOf(week(lessons = listOf(laterLesson)))),
            manualExams = listOf(doneExam),
            nowMinute = minute(10, 0),
        ).timeline()
        assertEquals("今天", card.panelTitle)
        assertEquals("1 节", card.panelMeta)
        assertFalse("考完的考试不该再出现在提示里：${card.hint}", card.hint.contains("考试"))
        assertTrue(
            "考完的考试不该还挂在今天的轴上",
            card.nodes.filterIsInstance<TimelineNodeUi.Lesson>().none { it.isExam },
        )
    }

    @Test
    fun `空闲时没有强调色`() {
        val s = state(snapshot = snapshot())
        assertEquals(-1, s.timeline().colorIndex)
    }


    @Test
    fun `校园卡没绑也没余额时不画`() {
        val s = state(card = CardUiState(bound = false, balance = ""))
        assertFalse(s.sections().contains(OverviewSection.Card))
    }

    @Test
    fun `校园卡绑过就画即使还没读到余额`() {
        val s = state(card = CardUiState(bound = true))
        assertTrue(s.sections().contains(OverviewSection.Card))
    }

    @Test
    fun `校园卡有余额就画即使没绑`() {
        val s = state(card = CardUiState(bound = false, balance = "120.50"))
        val card = s.cards.filterIsInstance<OverviewCardUi.Balance>().single()
        assertEquals("120.50", card.balance)
    }

    @Test
    fun `校园卡刷新时间始终带日期`() {
        val at = java.time.LocalDateTime.of(2026, 11, 6, 8, 30)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val now = java.time.LocalDateTime.of(2026, 11, 6, 19, 5)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val s = stateAt(
            nowMillis = now,
            card = CardUiState(bound = true, balance = "1", at = at),
        )
        val card = s.cards.filterIsInstance<OverviewCardUi.Balance>().single()
        assertEquals("上次读到 11月6日 8:30", card.staleLabel)
    }

    @Test
    fun `校园卡跨天同样带日期`() {
        val at = java.time.LocalDateTime.of(2026, 12, 4, 3, 15)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val now = java.time.LocalDateTime.of(2026, 12, 4, 19, 5)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val s = stateAt(
            nowMillis = now,
            card = CardUiState(bound = true, balance = "1", at = at),
        )
        assertEquals(
            "上次读到 12月4日 3:15",
            s.cards.filterIsInstance<OverviewCardUi.Balance>().single().staleLabel,
        )

        val nextDay = java.time.LocalDateTime.of(2026, 12, 5, 9, 0)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val s2 = stateAt(
            nowMillis = nextDay,
            card = CardUiState(bound = true, balance = "1", at = at),
        )
        assertEquals(
            "上次读到 12月4日 3:15",
            s2.cards.filterIsInstance<OverviewCardUi.Balance>().single().staleLabel,
        )
    }

    @Test
    fun `校园卡保留姓名与学号，不带院系`() {
        val s = state(
            card = CardUiState(
                bound = true,
                balance = "1",
                name = "陈国豪",
                cardNo = "2026270011",
                department = "计算机学院",
            ),
        )
        val card = s.cards.filterIsInstance<OverviewCardUi.Balance>().single()
        assertEquals("2026270011", card.detail)
        assertEquals("陈国豪", card.holder)
    }

    @Test
    fun `校园卡仅在登录态丢失并出错时标为登录已失效`() {
        val transientErr = state(
            card = CardUiState(
                bound = true,
                balance = "12.62",
                error = "自动重登冷却中，请稍后再试",
                canRecharge = true,
            ),
        ).cards.filterIsInstance<OverviewCardUi.Balance>().single()
        assertFalse(transientErr.failed)
        assertTrue(transientErr.canRecharge)

        val authErr = state(
            card = CardUiState(
                bound = false,
                balance = "12.62",
                error = "校园卡登录已失效，请重新绑定",
                canRecharge = false,
            ),
        ).cards.filterIsInstance<OverviewCardUi.Balance>().single()
        assertTrue(authErr.failed)
        assertFalse(authErr.canRecharge)
    }

    @Test
    fun `校园卡状态忙碌位原样透传`() {
        val card = state(
            card = CardUiState(
                bound = true,
                balance = "11.28",
                cardStatus = "正常",
                statusBusy = true,
                statusError = null,
            ),
        ).cards.filterIsInstance<OverviewCardUi.Balance>().single()
        assertEquals("正常", card.cardStatus)
        assertTrue(card.statusBusy)
    }

    @Test
    fun `电费读到读数才画`() {
        assertFalse(state(power = PowerUiState()).sections().contains(OverviewSection.Power))
        assertTrue(
            state(power = PowerUiState(kwh = "18.6"))
                .sections().contains(OverviewSection.Power),
        )
    }

    @Test
    fun `电费预估优先用后端文案`() {
        val s = state(
            power = PowerUiState(kwh = "1", forecastText = "按最近用量还能撑 4 天", daysLeft = 9),
        )
        val card = s.cards.filterIsInstance<OverviewCardUi.Power>().single()
        assertEquals("按最近用量还能撑 4 天", card.forecast)
    }

    @Test
    fun `电费没有文案时用剩余天数`() {
        val s = state(power = PowerUiState(kwh = "1", daysLeft = 9))
        assertEquals(
            "预计还能用 9 天",
            s.cards.filterIsInstance<OverviewCardUi.Power>().single().forecast,
        )
    }

    @Test
    fun `电费没有预测时不写占位废话`() {
        val s = state(power = PowerUiState(kwh = "1"))
        assertEquals(
            "",
            s.cards.filterIsInstance<OverviewCardUi.Power>().single().forecast,
        )
    }

    @Test
    fun `澡堂没订单时不画`() {
        assertFalse(state(bath = BathUiState(bound = true)).sections().contains(OverviewSection.Bath))
    }

    @Test
    fun `澡堂有订单时画用水码`() {
        val s = state(
            bath = BathUiState(bound = true, activeOrder = activeOrder(), freeTerminals = 3),
            nowMinute = minute(14, 10),
        )
        val card = s.cards.filterIsInstance<OverviewCardUi.Bath>().single()
        assertEquals("482913", card.code)
        assertEquals("14:00–14:30", card.timeRange)
        assertEquals("还剩 20 分钟", card.remaining)
        assertEquals("1 号楼 · B01", card.place)
        assertEquals(3, card.freeTerminals)
    }

    @Test
    fun `澡堂订单已过期就不说还剩多久`() {
        val s = state(
            bath = BathUiState(bound = true, activeOrder = activeOrder()),
            nowMinute = minute(15, 0),
        )
        val card = s.cards.filterIsInstance<OverviewCardUi.Bath>().single()
        assertEquals("", card.remaining)
    }

    @Test
    fun `澡堂订单跨零点也算得对`() {
        val s = state(
            bath = BathUiState(bound = true, activeOrder = activeOrder("23:40", "00:10")),
            nowMinute = minute(23, 50),
        )
        assertEquals(
            "还剩 20 分钟",
            s.cards.filterIsInstance<OverviewCardUi.Bath>().single().remaining,
        )
    }

    @Test
    fun `澡堂时段写坏时不崩也不说谎`() {
        val s = state(
            bath = BathUiState(bound = true, activeOrder = activeOrder("坏掉", "数据")),
            nowMinute = minute(14, 0),
        )
        val card = s.cards.filterIsInstance<OverviewCardUi.Bath>().single()
        assertEquals("", card.remaining)
        assertEquals("坏掉–数据", card.timeRange)
    }

    @Test
    fun `澡堂全天零点开场正常计算剩余时间且跨天单标明日期`() {
        val allDay = state(
            bath = BathUiState(bound = true, activeOrder = activeOrder("00:00", "23:59")),
            nowMinute = minute(20, 0),
        ).cards.filterIsInstance<OverviewCardUi.Bath>().single()
        assertEquals("还剩 3 小时 59 分", allDay.remaining)

        val crossDay = state(
            bath = BathUiState(
                bound = true,
                activeOrder = activeOrder("00:00", "23:59").copy(orderDate = "${today.minusDays(1)} 18:00:00"),
            ),
            nowMinute = minute(20, 0),
        ).cards.filterIsInstance<OverviewCardUi.Bath>().single()
        assertEquals("", crossDay.remaining)
        assertEquals("昨天 · 00:00–23:59", crossDay.timeRange)
    }

    @Test
    fun `查寝没绑定或没加载时不画`() {
        assertFalse(state(checkin = CheckinUiState()).sections().contains(OverviewSection.Checkin))
        assertFalse(
            state(checkin = CheckinUiState(bound = true, loaded = false))
                .sections().contains(OverviewSection.Checkin),
        )
        assertFalse(
            state(checkin = CheckinUiState(bound = false, loaded = true))
                .sections().contains(OverviewSection.Checkin),
        )
    }

    @Test
    fun `查寝绑定并加载后画`() {
        val s = state(
            checkin = CheckinUiState(
                bound = true,
                loaded = true,
                hasQd = true,
                qdsj = "22:31",
                distanceMeters = 12,
                nearestName = "北门",
            ),
        )
        val card = s.cards.filterIsInstance<OverviewCardUi.Checkin>().single()
        assertTrue(card.signed)
        assertEquals("22:31", card.signedAt)
        assertEquals("距 北门 12 米", card.distance)
    }

    @Test
    fun `查寝没签到时的兜底文案`() {
        val s = state(checkin = CheckinUiState(bound = true, loaded = true))
        val card = s.cards.filterIsInstance<OverviewCardUi.Checkin>().single()
        assertFalse(card.signed)
        assertEquals("今天还没签到", card.statusText)
    }

    @Test
    fun `查寝正常归宿在概览卡也显示为已签态`() {
        val s = state(checkin = CheckinUiState(bound = true, loaded = true, isZcgs = true))
        val card = s.cards.filterIsInstance<OverviewCardUi.Checkin>().single()
        assertTrue(card.signed)
        assertEquals("已签到", card.statusText)
    }

    @Test
    fun `只有签到数据时也画合并卡并显示签到状态`() {
        val attendance = AttendanceUiState(
            bound = true,
            loaded = true,
            tasks = listOf(
                AttendanceTaskUiState(
                    rwbh = "R1",
                    title = "元旦打卡",
                    todayNeeded = true,
                    inWindow = true,
                ),
            ),
        )
        val s = state(attendance = attendance)
        val card = s.cards.filterIsInstance<OverviewCardUi.Checkin>().single()
        assertEquals("", card.statusText)
        assertEquals("待签到", card.attendanceStatusText)
        assertFalse(card.signed)
    }

    @Test
    fun `查寝与签到同时存在时合并卡两块都有`() {
        val attendance = AttendanceUiState(
            bound = true,
            loaded = true,
            tasks = listOf(
                AttendanceTaskUiState(
                    rwbh = "R1",
                    title = "元旦打卡",
                    todayNeeded = true,
                    inWindow = true,
                    signed = true,
                    signedAt = "17:48:20",
                ),
            ),
        )
        val s = state(
            checkin = CheckinUiState(bound = true, loaded = true, hasQd = true, qdsj = "21:03"),
            attendance = attendance,
        )
        val card = s.cards.filterIsInstance<OverviewCardUi.Checkin>().single()
        assertEquals("已签到", card.statusText)
        assertEquals("已签到", card.attendanceStatusText)
        assertTrue(card.attendanceSigned)
        assertEquals("17:48:20", card.attendanceAt)
    }

    @Test
    fun `没有未来的考试就不画`() {
        val past = Exam(
            date = "2026-10-01",
            startTime = "09:00",
            endTime = "11:00",
            course = "已经考完",
            place = "A101",
        )
        val s = state(snapshot = snapshot(exams = listOf(past)))
        assertFalse(s.sections().contains(OverviewSection.Exams))
    }

    @Test
    fun `考试倒计时取最近的一场`() {
        val near = Exam(
            date = "2026-11-07",
            startTime = "09:00",
            endTime = "11:00",
            course = "线性代数",
            place = "A101",
            seat = "22",
        )
        val far = Exam(
            date = "2026-11-20",
            startTime = "14:00",
            endTime = "16:00",
            course = "大学物理",
            place = "B202",
        )
        val s = state(snapshot = snapshot(exams = listOf(far, near)))
        val card = s.cards.filterIsInstance<OverviewCardUi.Exams>().single()
        assertEquals("线性代数", card.next.course)
        assertEquals("1", card.next.big)
        assertEquals("天后", card.next.unit)
        assertEquals("明天", card.next.shortLabel)
        assertEquals("11月7日 周六 · 09:00–11:00", card.next.schedule)
        assertEquals("A101 · 22", card.next.place)
        assertEquals(listOf("大学物理"), card.rest.map { it.course })
    }

    @Test
    fun `今天开考说今天而不是零天后`() {
        val exam = Exam(
            date = today.toString(),
            startTime = "14:00",
            endTime = "16:00",
            course = "高等数学",
            place = "A101",
        )
        val s = state(snapshot = snapshot(exams = listOf(exam)), nowMinute = minute(9, 0))
        val card = s.cards.filterIsInstance<OverviewCardUi.Exams>().single()
        assertEquals("今天", card.next.big)
        assertEquals("", card.next.unit)
        assertEquals("今天", card.next.shortLabel)
    }

    @Test
    fun `正在考时说进行中`() {
        val exam = Exam(
            date = today.toString(),
            startTime = "14:00",
            endTime = "16:00",
            course = "高等数学",
            place = "A101",
        )
        val s = state(snapshot = snapshot(exams = listOf(exam)), nowMinute = minute(15, 0))
        val card = s.cards.filterIsInstance<OverviewCardUi.Exams>().single()
        assertEquals("进行中", card.next.big)
        assertEquals("", card.next.unit)
        assertTrue(card.next.running)
    }

    @Test
    fun `手动考试也会进倒计时`() {
        val manual = Exam(
            date = "2026-11-09",
            startTime = "09:00",
            endTime = "11:00",
            course = "专业课期末",
            place = "C303",
            manual = true,
            id = "m1",
            note = "期末",
        )
        val s = state(snapshot = snapshot(), manualExams = listOf(manual))
        val card = s.cards.filterIsInstance<OverviewCardUi.Exams>().single()
        assertEquals("专业课期末", card.next.course)
        assertEquals("期末", card.next.note)
        assertEquals("3", card.next.big)
    }

    @Test
    fun `考场与座位都没有时写待定`() {
        val exam = Exam(
            date = "2026-11-09",
            startTime = "09:00",
            endTime = "11:00",
            course = "高等数学",
            place = "",
        )
        val s = state(snapshot = snapshot(exams = listOf(exam)))
        assertEquals(
            "考场待定",
            s.cards.filterIsInstance<OverviewCardUi.Exams>().single().next.place,
        )
    }

    @Test
    fun `没有周次数据时没有学期进度`() {
        assertFalse(state(snapshot = snapshot(weeks = emptyList())).sections().contains(OverviewSection.Semester))
    }

    @Test
    fun `有周次数据时给出学期进度`() {
        val weeks = (1..16).map { no ->
            week(no = no, monday = LocalDate.of(2026, 9, 7).plusWeeks((no - 1).toLong()).toString())
        }
        val s = state(snapshot = snapshot(weeks = weeks, currentWeek = 9))
        val card = s.cards.filterIsInstance<OverviewCardUi.Semester>().single()
        assertEquals(19, card.progress.total)
        assertEquals(9, card.progress.currentNo)
        assertEquals(19, card.loads.size)
        assertEquals("2026-2027-S1", card.shortTerm)
    }

    @Test
    fun `第 17 周在 16 周原始数据下仍能正确定位学期进度`() {
        val weeks = (1..16).map { no ->
            week(no = no, monday = LocalDate.of(2026, 9, 7).plusWeeks((no - 1).toLong()).toString())
        }
        val dayInWeek17 = LocalDate.of(2026, 9, 7).plusWeeks(16).plusDays(1)
        val s = overviewUiStateOf(
            snapshot = snapshot(weeks = weeks, currentWeek = 16),
            layout = OverviewLayout.Default,
            nameMode = NameMode.Real,
            nickname = "",
            card = CardUiState(),
            power = PowerUiState(),
            bath = BathUiState(),
            checkin = CheckinUiState(),
            manualExams = emptyList(),
            today = dayInWeek17,
            nowMinute = minute(8, 0),
            nowMillis = 0L,
        )
        val card = s.cards.filterIsInstance<OverviewCardUi.Semester>().single()
        assertEquals(19, card.progress.total)
        assertEquals(17, card.progress.currentNo)
        assertEquals(19, card.loads.size)
    }

    @Test
    fun `这一周只在有当前周时出现`() {
        assertFalse(state(snapshot = snapshot()).sections().contains(OverviewSection.ThisWeek))
        assertTrue(
            state(snapshot = snapshot(weeks = listOf(week())))
                .sections().contains(OverviewSection.ThisWeek),
        )
    }

    @Test
    fun `这一周是七列四行`() {
        val s = state(snapshot = snapshot(weeks = listOf(week())))
        val card = s.cards.filterIsInstance<OverviewCardUi.ThisWeek>().single()
        assertEquals(7, card.days.size)
        assertEquals(listOf("一", "二", "三", "四", "五", "六", "日"), card.days.map { it.weekdayChar })
        assertTrue(card.days.all { it.slots.size == 4 })
        assertEquals("11月2日 – 11月8日", card.range)
    }

    @Test
    fun `这一周标出今天`() {
        val s = state(snapshot = snapshot(weeks = listOf(week())))
        val card = s.cards.filterIsInstance<OverviewCardUi.ThisWeek>().single()
        assertEquals(4, card.days.indexOfFirst { it.isToday })
    }

    @Test
    fun `这一周按节次分区而不是按时间`() {
        val lessons = listOf(
            lesson("08:00", "08:45", startSection = 1, endSection = 1, course = "甲"),
            lesson("13:30", "14:15", startSection = 5, endSection = 5, course = "乙"),
            lesson("19:00", "19:45", startSection = 9, endSection = 9, course = "丙"),
        )
        val s = state(snapshot = snapshot(weeks = listOf(week(lessons = lessons))))
        val card = s.cards.filterIsInstance<OverviewCardUi.ThisWeek>().single()
        val friday = card.days[4]
        assertEquals(1, friday.slots[0].count)
        assertEquals(0, friday.slots[1].count)
        assertEquals(1, friday.slots[2].count)
        assertEquals(1, friday.slots[3].count)
    }

    @Test
    fun `一格挤多门课时给首字`() {
        val lessons = listOf(
            lesson("08:00", "08:45", startSection = 1, endSection = 1, course = "高等数学"),
            lesson("08:50", "09:35", startSection = 2, endSection = 2, course = "大学物理"),
        )
        val s = state(snapshot = snapshot(weeks = listOf(week(lessons = lessons))))
        val card = s.cards.filterIsInstance<OverviewCardUi.ThisWeek>().single()
        val slot = card.days[4].slots[0]
        assertEquals(2, slot.count)
        assertEquals("高", slot.initial)
    }

    @Test
    fun `一格只有一门课时不写字`() {
        val lessons = listOf(lesson("08:00", "08:45", startSection = 1, endSection = 1))
        val s = state(snapshot = snapshot(weeks = listOf(week(lessons = lessons))))
        val card = s.cards.filterIsInstance<OverviewCardUi.ThisWeek>().single()
        assertEquals("", card.days[4].slots[0].initial)
    }


    @Test
    fun `卡片顺序跟着排布走`() {
        val layout = OverviewLayout(
            order = listOf(
                OverviewSection.ThisWeek,
                OverviewSection.Timeline,
                OverviewSection.Card,
                OverviewSection.Power,
                OverviewSection.Bath,
                OverviewSection.Checkin,
                OverviewSection.Exams,
                OverviewSection.Semester,
            ),
        )
        val s = state(
            snapshot = snapshot(weeks = listOf(week())),
            layout = layout,
            card = CardUiState(bound = true),
        )
        assertEquals(
            listOf(
                OverviewSection.ThisWeek,
                OverviewSection.Timeline,
                OverviewSection.Card,
                OverviewSection.Semester,
            ),
            s.sections(),
        )
    }

    @Test
    fun `隐藏的卡不出现`() {
        val hidden = OverviewLayout.Default.hidden + OverviewSection.Timeline
        val s = state(layout = OverviewLayout.Default.copy(hidden = hidden))
        assertFalse(s.sections().contains(OverviewSection.Timeline))
    }

    @Test
    fun `排布里没有数据的格子直接跳过不留空位`() {
        val s = state(snapshot = snapshot(weeks = listOf(week())), card = CardUiState())
        assertEquals(
            listOf(OverviewSection.Timeline, OverviewSection.Semester, OverviewSection.ThisWeek),
            s.sections(),
        )
    }

    @Test
    fun `排布为空时不会崩`() {
        val s = state(snapshot = snapshot(), layout = OverviewLayout(order = emptyList()))
        assertTrue(s.cards.isEmpty())
        assertTrue(s.isEmpty)
    }


    @Test
    fun `只读与失效原样透传`() {
        val s = state(readOnly = true, expired = true)
        assertTrue(s.readOnly)
        assertTrue(s.expired)
    }

    @Test
    fun `刷新错误不会变成常驻横幅`() {
        val s = state(snapshot = snapshot(), refreshMark = RefreshMark.None)
        assertNull("没点刷新时，顶上一句话都不该有", s.refreshNotice)
    }

    @Test
    fun `加载中什么都不画但不算空`() {
        val s = state(isLoading = true)
        assertTrue(s.isLoading)
    }

    @Test
    fun `刷新中不算加载中`() {
        val s = state(isRefreshing = true)
        assertTrue(s.isRefreshing)
        assertFalse(s.isLoading)
    }


    @Test
    fun `时间轴的空闲节点会插在课与课之间`() {
        val morning = lesson("08:00", "09:40")
        val afternoon = lesson("14:00", "15:40", startSection = 5, endSection = 6)
        val s = state(
            snapshot = snapshot(weeks = listOf(week(lessons = listOf(morning, afternoon)))),
            nowMinute = minute(12, 0),
        )
        val nodes = s.timeline().nodes
        assertTrue(nodes.any { it is TimelineNodeUi.Now })
        val now = nodes.filterIsInstance<TimelineNodeUi.Now>().single()
        assertEquals("12:00", now.clock)
        assertTrue(now.free)
    }

    @Test
    fun `上课中不额外插现在行`() {
        val lesson = lesson("08:00", "09:40")
        val s = state(
            snapshot = snapshot(weeks = listOf(week(lessons = listOf(lesson)))),
            nowMinute = minute(8, 30),
        )
        assertTrue(s.timeline().nodes.none { it is TimelineNodeUi.Now })
    }

    @Test
    fun `已结束的课标注已结束`() {
        val morning = lesson("08:00", "09:40")
        val afternoon = lesson("14:00", "15:40", startSection = 5, endSection = 6)
        val s = state(
            snapshot = snapshot(weeks = listOf(week(lessons = listOf(morning, afternoon)))),
            nowMinute = minute(12, 0),
        )
        val rows = s.timeline().nodes.filterIsInstance<TimelineNodeUi.Lesson>()
        assertEquals("已结束", rows.first { it.course == "高等数学" }.pill)
    }

    @Test
    fun `课程色号只看字符没有随机性`() {
        //同一个课名两次调用必须给同一个色号，否则每次重组颜色都会跳
        val lesson = lesson("08:00", "09:40")
        val a = state(
            snapshot = snapshot(weeks = listOf(week(lessons = listOf(lesson)))),
            nowMinute = minute(8, 30),
        ).timeline().colorIndex
        val b = state(
            snapshot = snapshot(weeks = listOf(week(lessons = listOf(lesson)))),
            nowMinute = minute(8, 30),
        ).timeline().colorIndex
        assertEquals(a, b)
    }

    @Test
    fun `节次标签是两位数补零`() {
        val lesson = lesson("08:00", "09:40", startSection = 1, endSection = 2)
        val s = state(
            snapshot = snapshot(weeks = listOf(week(lessons = listOf(lesson)))),
            nowMinute = minute(8, 30),
        )
        assertEquals(
            "01-02 节",
            s.timeline().nodes.filterIsInstance<TimelineNodeUi.Lesson>().single().sectionLabel,
        )
    }


    @Test
    fun `空闲时没有刷新提示`() {
        assertNull(state(snapshot = snapshot()).refreshNotice)
    }

    @Test
    fun `刷新成功给一句已更新`() {
        val notice = state(snapshot = snapshot(), refreshMark = RefreshMark.Ok).refreshNotice
        assertNotNull(notice)
        assertEquals(RefreshNotice.Tone.Ok, notice!!.tone)
        assertEquals("已更新", notice.title)
        assertNull("成功时标题就说完了，不该再挂第二行", notice.text)
    }

    @Test
    fun `被静默跳过要说清楚`() {
        val notice = state(
            snapshot = snapshot(),
            refreshMark = RefreshMark.Notice,
            refreshReason = "统一身份登录已失效",
        ).refreshNotice
        assertEquals(RefreshNotice.Tone.Notice, notice!!.tone)
        assertEquals("没有更新", notice.title)
        assertEquals("统一身份登录已失效", notice.text)
    }

    @Test
    fun `中性提示没有原因时给兜底文案`() {
        val notice = state(snapshot = snapshot(), refreshMark = RefreshMark.Notice).refreshNotice
        assertEquals("没有可用账户", notice!!.text)
    }

    @Test
    fun `一半成功不能报失败也不能报已更新`() {
        //报 Ok 会让用户以为余额也是新的；报「刷新失败」又把他刚刷到的课表说成失败。
        val notice = state(
            snapshot = snapshot(),
            refreshMark = RefreshMark.Partial,
            refreshReason = "统一身份登录已失效",
        ).refreshNotice
        assertEquals("更新了一部分", notice!!.title)
        assertEquals("统一身份登录已失效", notice.text)
        assertEquals(
            "不是故障，是说明：用户没做错任何事，只是有个账户要重新登录",
            RefreshNotice.Tone.Notice,
            notice.tone,
        )
    }

    @Test
    fun `故障用 Warn 语气`() {
        val notice = state(
            snapshot = snapshot(),
            refreshMark = RefreshMark.Warn,
            refreshReason = "教务登录已失效",
        ).refreshNotice
        assertEquals(RefreshNotice.Tone.Warn, notice!!.tone)
        assertEquals("刷新失败", notice.title)
        assertEquals("教务登录已失效", notice.text)
    }

    @Test
    fun `故障没给原因时也有字`() {
        val notice = state(snapshot = snapshot(), refreshMark = RefreshMark.Warn).refreshNotice
        assertEquals("刷新失败", notice!!.title)
        assertEquals("请检查网络后重试", notice.text)
    }

    @Test
    fun `今天没有课时panelMeta说明没排课`() {
        val other = lesson("10:00", "11:40", date = "2026-11-09")
        val s = state(
            snapshot = snapshot(weeks = listOf(week(lessons = listOf(other)))),
            nowMinute = minute(8, 0),
        )
        val card = s.timeline()
        assertEquals(2, card.headline.tone)
        assertEquals("下次上课", card.panelTitle)
        assertNotNull(card.nodes.firstOrNull())
    }
}