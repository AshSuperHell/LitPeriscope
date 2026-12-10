package com.luolit.app.core.data.sync

import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.Week
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分通道同步的核心约定。
 *
 * 这一组守两件事：
 *  - **内容哈希不含打包时刻与设备名** —— 否则内容没改、只是重新打包，就会被误判成
 *    「云端被改过」，该覆盖的时候走了合并，用户刚删掉的考试又被加回来；
 *  - **三类数据各有各的文件与基线** —— 改主题不该让考试的基线失效。
 */
class SyncChannelTest {

    private fun exam(course: String, id: String = "", start: String = "09:00") = Exam(
        date = "2026-12-20",
        startTime = start,
        endTime = "11:00",
        course = course,
        place = "A101",
        manual = true,
        id = id,
    )

    @Test
    fun `考试哈希不含打包时刻与设备名`() {
        val a = ExamSync(at = 1_000L, from = "PhoneA", exams = listOf(exam("数据结构")))
        val b = ExamSync(at = 9_999L, from = "PhoneB", exams = listOf(exam("数据结构")))

        assertEquals(
            "内容一样就该是同一个哈希，否则每次打包都会被判成「云端变了」",
            SyncCodec.hashExams(a),
            SyncCodec.hashExams(b),
        )
    }

    @Test
    fun `内容变了哈希就变`() {
        val a = ExamSync(exams = listOf(exam("数据结构")))
        val b = ExamSync(exams = listOf(exam("操作系统")))

        assertNotEquals(SyncCodec.hashExams(a), SyncCodec.hashExams(b))
    }

    @Test
    fun `考试条数变了哈希也变`() {
        val a = ExamSync(exams = listOf(exam("数据结构")))
        val b = ExamSync(exams = listOf(exam("数据结构"), exam("操作系统", start = "14:00")))

        assertNotEquals("删掉一场必须能被发现", SyncCodec.hashExams(a), SyncCodec.hashExams(b))
    }

    @Test
    fun `设置哈希同样不含时间戳`() {
        val a = PrefSync(at = 1_000L, from = "A", prefs = SyncPrefs(themeMode = "Dark"))
        val b = PrefSync(at = 8_888L, from = "B", prefs = SyncPrefs(themeMode = "Dark"))

        assertEquals(SyncCodec.hashPrefs(a), SyncCodec.hashPrefs(b))
    }

    @Test
    fun `设置内容变了哈希就变`() {
        val a = PrefSync(prefs = SyncPrefs(themeMode = "Dark"))
        val b = PrefSync(prefs = SyncPrefs(themeMode = "Light"))

        assertNotEquals(SyncCodec.hashPrefs(a), SyncCodec.hashPrefs(b))
    }

    @Test
    fun `三个通道用不同的文件名`() {
        val files = SyncChannel.entries.map { it.file }
        assertEquals("文件名不能撞", files.size, files.toSet().size)
        assertTrue(files.all { it.startsWith("luolit-") && it.endsWith(".json") })
    }

    @Test
    fun `编码解码往返`() {
        val original = ExamSync(
            at = 1_000L,
            from = "Phone",
            exams = listOf(exam("数据结构", id = "m1")),
        )
        val back = SyncCodec.decodeExams(SyncCodec.encodeExams(original))

        assertEquals(original.exams, back?.exams)
        assertEquals(original.from, back?.from)
    }

    @Test
    fun `坏 JSON 解码返回 null 而不是抛异常`() {
        assertTrue(SyncCodec.decodeExams("{不是 json") == null)
        assertTrue(SyncCodec.decodePrefs("[]") == null)
    }

    @Test
    fun `空课表不算有内容`() {
        assertFalse(TimetableSync().hasLessons)
    }

    /*
     * 「云端课表是空的」必须能被识别出来。
     *
     * 同步里用它决定「要不要拿云端覆盖本机」：另一台设备刚装好、没登录教务时
     * 会上传一份空课表，如果照着覆盖，本机完整的课表就没了。
     */
    @Test
    fun `只有周次没有课节的课表也算空`() {
        val weeksWithoutLessons = listOf(
            Week(no = 1, monday = "", sunday = "", days = emptyList(), lessons = emptyList()),
            Week(no = 2, monday = "", sunday = "", days = emptyList(), lessons = emptyList()),
        )
        val table = TimetableSync(weeks = weeksWithoutLessons)

        assertFalse("周次框架在、但一节没有，仍然是空课表", table.hasLessons)
    }

    @Test
    fun `有一节课就算有内容`() {
        val lesson = Lesson(
            date = "2026-12-20",
            weekday = 1,
            startTime = "08:00",
            endTime = "09:40",
            startSection = 1,
            endSection = 2,
            periods = 2,
            course = "高等数学",
            teacher = "张老师",
            place = "A101",
        )
        val table = TimetableSync(
            weeks = listOf(
                Week(no = 1, monday = "", sunday = "", days = emptyList(), lessons = listOf(lesson)),
            ),
        )

        assertTrue(table.hasLessons)
    }

    @Test
    fun `空内容哈希为空串`() {
        assertEquals("", SyncCodec.sha256(""))
        assertEquals("", SyncCodec.sha256("   "))
    }

    /*
     * 「内容没变就不上传」的判据。
     *
     * 这两条守的是「切个页面就弹同步提示」那个真机现象：以前每一路都无条件 PUT，
     * 于是用户什么都没改也会被告知「考试已覆盖云端」。
     */
    @Test
    fun `重新打包但内容相同 哈希相等 因此可以跳过上传`() {
        val local = ExamSync(at = 100L, from = "A", exams = listOf(exam("数据结构")))
        val remoteSame = ExamSync(at = 999L, from = "B", exams = listOf(exam("数据结构")))

        assertEquals(
            "内容相同就该跳过上传，否则每次同步都把云端 mtime 顶掉",
            SyncCodec.hashExams(local),
            SyncCodec.hashExams(remoteSame),
        )
    }

    @Test
    fun `删掉一场考试后哈希必须不同`() {
        val before = ExamSync(exams = listOf(exam("数据结构"), exam("操作系统", start = "14:00")))
        val after = ExamSync(exams = listOf(exam("数据结构")))

        assertNotEquals(
            "删除必须被认成内容变了，否则云端永远清不掉",
            SyncCodec.hashExams(before),
            SyncCodec.hashExams(after),
        )
    }

    @Test
    fun `课表哈希同样只看内容`() {
        val a = TimetableSync(at = 1L, from = "A", currentWeek = 12)
        val b = TimetableSync(at = 2L, from = "B", currentWeek = 12)

        assertEquals(SyncCodec.hashTimetable(a), SyncCodec.hashTimetable(b))
        assertNotEquals(
            SyncCodec.hashTimetable(a),
            SyncCodec.hashTimetable(b.copy(currentWeek = 13)),
        )
    }

    /*
     * 一次性覆盖指令（`CoverNext`）。
     *
     * 它要解决的场景：用户在 A 删掉一场考试、点「上传本机」，B 下次同步若只看到
     * 「云端内容变了」会走并集，把删掉的那条并回来 —— 删除传不过去。
     * 指令让 B 整份覆盖，删除才真的生效。
     */
    @Test
    fun `覆盖指令必须参与内容哈希`() {
        val plain = ExamSync(exams = listOf(exam("数据结构")))
        val withCover = plain.copy(coverNext = "abc123")

        assertNotEquals(
            "指令不进哈希的话，接收方会认为「云端没变」，按本地覆盖云端，根本看不到指令",
            SyncCodec.hashExams(plain),
            SyncCodec.hashExams(withCover),
        )
    }

    @Test
    fun `不同指令编号哈希不同`() {
        val a = ExamSync(coverNext = "aaa", exams = listOf(exam("数据结构")))
        val b = ExamSync(coverNext = "bbb", exams = listOf(exam("数据结构")))

        assertNotEquals(
            "编号要能区分「这是新指令」和「上一条还没清掉」",
            SyncCodec.hashExams(a),
            SyncCodec.hashExams(b),
        )
    }

    @Test
    fun `每次生成的指令编号都不同`() {
        val ids = List(20) { SyncCodec.newCoverId() }

        assertEquals("编号重复会让接收方把新指令当成执行过的旧指令", ids.size, ids.toSet().size)
        assertTrue(ids.all { it.length == 12 })
    }

    @Test
    fun `覆盖指令编码解码往返`() {
        val original = TimetableSync(coverNext = "cover1", currentWeek = 14)

        assertEquals("cover1", SyncCodec.decodeTimetable(SyncCodec.encodeTimetable(original))?.coverNext)
    }

    @Test
    fun `旧版文件没有指令字段 解码后为空串`() {
        val legacy = """{"v":1,"at":1,"from":"Phone","exams":[]}"""
        val decoded = SyncCodec.decodeExams(legacy)

        assertEquals("", decoded?.coverNext)
    }
}
