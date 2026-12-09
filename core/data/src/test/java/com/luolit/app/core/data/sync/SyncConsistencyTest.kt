package com.luolit.app.core.data.sync

import com.luolit.app.core.model.Exam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 同步的一致性判断与「假一致」。
 *
 * 这一组守的是**界面不能说假话**：
 *  - 勾选项只决定「写什么」，不该让没勾的差异变成「一致」；
 *  - 没勾的项确实不同时，必须补一句「这次不处理」；
 *  - 同 id 内容不同时，被丢掉的那条要能报出来。
 *
 * 真机上撞到过：云端 4 场、本机 5 场，界面说「云端与本机一致」——
 * 用户以为同步好了，实际两边都不同。
 */
class SyncConsistencyTest {

    private fun exam(course: String, start: String = "09:00", id: String = "") = Exam(
        date = "2026-12-24",
        startTime = start,
        endTime = "11:00",
        course = course,
        place = "X1",
        manual = true,
        id = id,
    )

    private fun bundle(
        exams: List<Exam> = emptyList(),
        prefs: SyncPrefs = SyncPrefs(themeMode = "Dark"),
    ) = SyncBundle(manualExams = exams, prefs = prefs)

    @Test
    fun `没勾考试时 考试不同也不能算一致`() {
        val local = listOf(exam("本机A"), exam("本机B"))
        val remote = bundle(listOf(exam("云端C")))

        // 勾了：显然不一致
        assertFalse(SyncMerge.sameContent(local, SyncPrefs(themeMode = "Dark"), remote, SyncScope.ALL))
        // 没勾：这一项不会被写，所以「会写的项」确实一致……
        assertTrue(
            SyncMerge.sameContent(local, SyncPrefs(themeMode = "Dark"), remote, setOf(SyncItem.PREFS)),
        )
    }

    @Test
    fun `没勾考试但两边不同时必须补一句实话`() {
        val local = listOf(exam("A"), exam("B"), exam("C"), exam("D"), exam("E"))
        val remote = bundle(listOf(exam("C"), exam("D"), exam("E"), exam("F")))

        val skipped = SyncMerge.skippedDifferences(
            localExams = local,
            localPrefs = SyncPrefs(themeMode = "Dark"),
            remote = remote,
            scope = setOf(SyncItem.PREFS),
        )

        assertEquals(1, skipped.size)
        assertTrue("要报出两边场数：$skipped", skipped.single().contains("5"))
        assertTrue(skipped.single().contains("4"))
    }

    @Test
    fun `两边真的完全一样时没有跳过项`() {
        val exams = listOf(exam("A"), exam("B"))
        val skipped = SyncMerge.skippedDifferences(
            localExams = exams,
            localPrefs = SyncPrefs(themeMode = "Dark"),
            remote = bundle(exams),
            scope = setOf(SyncItem.PREFS),
        )
        assertTrue("没差别就别多嘴：$skipped", skipped.isEmpty())
    }

    @Test
    fun `全勾时没有跳过项`() {
        val skipped = SyncMerge.skippedDifferences(
            localExams = listOf(exam("A")),
            localPrefs = SyncPrefs(themeMode = "Dark"),
            remote = bundle(listOf(exam("B"))),
            scope = SyncScope.ALL,
        )
        assertTrue(skipped.isEmpty())
    }

    @Test
    fun `plan 把跳过项带进弹层数据`() {
        val plan = SyncMerge.plan(
            remote = bundle(listOf(exam("云端"))),
            localPrefAt = 0L,
            localExams = listOf(exam("本机")),
            localPrefs = SyncPrefs(themeMode = "Dark"),
            scope = setOf(SyncItem.PREFS),
        )
        assertTrue("弹层必须知道有东西没同步：${plan.skipped}", plan.skipped.isNotEmpty())
    }

    @Test
    fun `同 id 内容不同时能报出被丢掉的那条`() {
        val local = listOf(exam("TEST", start = "09:00", id = "m1"))
        val remote = listOf(exam("TEST", start = "09:30", id = "m1"))

        val dup = SyncMerge.conflictingDuplicates(local, remote)

        assertEquals("同一个 id 只能是同一场考试的两个版本", 1, dup.size)
        assertEquals("09:30", dup.single().startTime)
    }

    @Test
    fun `同 id 内容相同时不算冲突`() {
        val local = listOf(exam("TEST", id = "m1"))
        val remote = listOf(exam("TEST", id = "m1"))

        assertTrue(SyncMerge.conflictingDuplicates(local, remote).isEmpty())
    }

    @Test
    fun `id 为空时不做同 id 判断`() {
        // 手敲的记录可能 id 为空，不能因为都是空串就当成同一条
        val local = listOf(exam("A", start = "09:00"))
        val remote = listOf(exam("B", start = "10:00"))

        assertTrue(SyncMerge.conflictingDuplicates(local, remote).isEmpty())
    }

    @Test
    fun `并集保留两边不同的考试`() {
        val local = listOf(exam("本机A", id = "m1"))
        val remote = listOf(exam("云端B", id = "m2"))

        val merged = SyncMerge.unionExams(local, remote)

        assertEquals(2, merged.size)
        assertTrue(merged.all { it.manual })
    }

    @Test
    fun `两台设备各敲同一场时 内容相同就该合并成一条`() {
        // 真机上出现过两条一模一样的 XXX：同课程、同日期、同时间，只因为 id 不同
        // 就被当成两场，并排显示
        val local = listOf(exam("XXX", start = "08:00", id = "m1"))
        val remote = listOf(exam("XXX", start = "08:00", id = "m2"))

        val merged = SyncMerge.unionExams(local, remote)

        assertEquals("同一场考试不该显示两条", 1, merged.size)
        assertEquals("保留本机那份", "m1", merged.single().id)
    }

    @Test
    fun `内容相同但备注不同要保留两条`() {
        // 同一门课同一天同一时段，一场期中一场期末：确实是两场
        val local = listOf(exam("高数", start = "08:00", id = "m1").copy(note = "期中"))
        val remote = listOf(exam("高数", start = "08:00", id = "m2").copy(note = "期末"))

        assertEquals(2, SyncMerge.unionExams(local, remote).size)
    }

    @Test
    fun `内容相同时 sameExams 也要判成同一批`() {
        // 少了这条，两台设备各敲一条一模一样的考试会被永久判成「不一样」，
        // 每次自动上传都弹一次冲突框
        val local = listOf(exam("XXX", start = "08:00", id = "m1"))
        val remote = listOf(exam("XXX", start = "08:00", id = "m2"))

        assertTrue(SyncMerge.sameExams(local, remote))
    }

    @Test
    fun `并集同 id 时保留本机版本`() {
        val local = listOf(exam("TEST", start = "09:00", id = "m1"))
        val remote = listOf(exam("TEST", start = "09:30", id = "m1"))

        val merged = SyncMerge.unionExams(local, remote)

        assertEquals("同一个 id 只能留一条", 1, merged.size)
        assertEquals("保留本机那份", "09:00", merged.single().startTime)
    }

    @Test
    fun `云端没带设置时不算设置不同`() {
        // 旧包可能整组缺字段：不能因此判「云端与本机不一致」
        val empty = SyncBundle(manualExams = listOf(exam("A")), prefs = SyncPrefs())
        assertTrue(
            SyncMerge.sameContent(
                listOf(exam("A")),
                SyncPrefs(themeMode = "Dark"),
                empty,
                SyncScope.ALL,
            ),
        )
    }

    @Test
    fun `freshnessLabel 对未知时间不出错`() {
        assertNull(null)
        assertTrue(SyncMerge.freshnessLabel(0L, 0L).isNotBlank())
    }
}
