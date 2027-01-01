package com.openlit.litkoi.feature.attendance

import com.openlit.litkoi.model.AttendanceTaskUiState
import com.openlit.litkoi.model.AttendanceUiState as RawAttendanceUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttendanceMapperTest {

    private fun task(
        qdfs: String = "1",
        qdpl: String = "2",
        todayNeeded: Boolean = true,
        inWindow: Boolean = true,
        signed: Boolean = false,
        finished: Boolean = false,
        sfqj: Boolean = false,
        qjxssfqd: Boolean = true,
        allowOutOfRange: Boolean = false,
        needsAdditional: Boolean = false,
        inRange: Boolean? = true,
        distanceMeters: Int? = 12,
        allowMeters: Int? = 100,
    ) = AttendanceTaskUiState(
        rwbh = "R1",
        title = "测试任务",
        startDate = "2027-01-01",
        endDate = "2027-01-02",
        startTime = "11:00",
        endTime = "23:00",
        qdfs = qdfs,
        qdfsLabel = if (qdfs == "1") "手机定位签到" else "扫码签到",
        qdpl = qdpl,
        qdplLabel = if (qdpl == "2") "循环签到" else "一次签到",
        sfqj = sfqj,
        qjxssfqd = qjxssfqd,
        finished = finished,
        todayNeeded = todayNeeded,
        signed = signed,
        signedAt = if (signed) "17:48:20" else "",
        signedPlace = if (signed) "学校" else "",
        inWindow = inWindow,
        allowOutOfRange = allowOutOfRange,
        needsAdditional = needsAdditional,
        nearestName = "学校",
        distanceMeters = distanceMeters,
        allowMeters = allowMeters,
        inRange = inRange,
    )

    private fun state(
        task: AttendanceTaskUiState = task(),
        busy: Boolean = false,
        locating: Boolean = false,
        signingTask: String? = null,
        bound: Boolean = true,
        loaded: Boolean = true,
        tasks: List<AttendanceTaskUiState>? = null,
        accuracyMeters: Int? = 8,
    ) = AttendanceMapper.of(
        RawAttendanceUiState(
            bound = bound,
            busy = busy,
            locating = locating,
            signingTask = signingTask,
            loaded = loaded,
            tasks = tasks ?: listOf(task),
            accuracyMeters = accuracyMeters,
        ),
    )

    @Test
    fun `时间文案区分循环与一次性`() {
        assertEquals("11:00 - 23:00", AttendanceMapper.timeRangeOf(task()))
        assertEquals(
            "2027-01-01 11:00 - 2027-01-02 23:00",
            AttendanceMapper.timeRangeOf(task(qdpl = "1")),
        )
    }

    @Test
    fun `未签到可定位任务显示待签到与一键签到`() {
        val mapped = state().tasks.single()
        assertEquals("待签到", mapped.statusText)
        assertEquals("手机定位签到", mapped.methodLabel)
        assertEquals("一键签到", mapped.buttonLabel)
        assertTrue(mapped.buttonEnabled)
        assertFalse(mapped.buttonOpensOfficial)
        assertTrue(mapped.canSubmit)
    }

    @Test
    fun `已签到与结束请假今日无需分别说明`() {
        val signed = state(task(signed = true)).tasks.single()
        assertEquals("已签到", signed.statusText)
        assertTrue(signed.statusDetail.contains("17:48:20"))
        assertEquals("今天已签到", signed.buttonLabel)
        assertFalse(signed.buttonEnabled)

        val finished = state(task(finished = true)).tasks.single()
        assertEquals("任务已结束", finished.statusText)
        assertEquals("任务已结束", finished.buttonLabel)
        assertFalse(finished.buttonEnabled)

        val leave = state(task(sfqj = true, qjxssfqd = false)).tasks.single()
        assertEquals("已请假", leave.statusText)
        assertTrue(leave.statusDetail.contains("不用签"))

        val notNeeded = state(task(todayNeeded = false)).tasks.single()
        assertEquals("今日无需签到", notNeeded.statusText)
        assertFalse(notNeeded.buttonEnabled)

        val before = state(task(inWindow = false)).tasks.single()
        assertEquals("未到时段", before.statusText)
        assertTrue(before.statusDetail.contains("不在签到时段内"))
    }

    @Test
    fun `扫码拍照与附加信息走官方页`() {
        val scan = state(task(qdfs = "12")).tasks.single()
        assertFalse(scan.nativeLocationOnly)
        assertTrue(scan.buttonOpensOfficial)
        assertEquals("打开官方签到页", scan.buttonLabel)
        assertTrue(scan.buttonEnabled)
        assertTrue(scan.statusDetail.contains("扫码"))

        val photo = state(task(qdfs = "14")).tasks.single()
        assertTrue(photo.statusDetail.contains("拍照"))

        val extra = state(task(needsAdditional = true)).tasks.single()
        assertTrue(extra.statusDetail.contains("附加信息"))
        assertTrue(extra.buttonOpensOfficial)
    }

    @Test
    fun `范围外默认不可签但允许范围外时可签`() {
        val blocked = state(task(inRange = false)).tasks.single()
        assertEquals("不在签到范围内", blocked.buttonLabel)
        assertFalse(blocked.buttonEnabled)
        assertFalse(blocked.canSubmit)
        assertTrue(blocked.statusDetail.contains("范围外"))

        val allowed = state(task(inRange = false, allowOutOfRange = true)).tasks.single()
        assertEquals("一键签到", allowed.buttonLabel)
        assertTrue(allowed.buttonEnabled)
        assertTrue(allowed.canSubmit)
        assertTrue(allowed.statusDetail.contains("允许范围外"))
    }

    @Test
    fun `没定位时提示先获取当前位置且不能提交`() {
        val mapped = state(task(inRange = null, distanceMeters = null, allowOutOfRange = true)).tasks.single()
        assertEquals("先获取当前位置", mapped.buttonLabel)
        assertFalse(mapped.buttonEnabled)
        assertFalse(mapped.canSubmit)
        assertTrue(mapped.statusDetail.contains("先获取当前位置"))
    }

    @Test
    fun `正在签到与读取中按钮不可重复点`() {
        val signing = state(busy = false, signingTask = "R1").tasks.single()
        assertEquals("正在签到…", signing.buttonLabel)
        assertFalse(signing.buttonEnabled)

        val reading = state(busy = true).tasks.single()
        assertEquals("正在读取状态…", reading.buttonLabel)
        assertFalse(reading.buttonEnabled)
    }

    @Test
    fun `未绑定时不能提交且底部提示绑定`() {
        val mapped = state(bound = false).tasks.single()
        assertFalse(mapped.buttonEnabled)
        assertTrue(mapped.footer!!.contains("统一身份"))
    }

    @Test
    fun `定位精度差时提示`() {
        val mapped = state(accuracyMeters = 120).tasks.single()
        assertTrue(mapped.footer!!.contains("精度"))
    }

    @Test
    fun `汇总状态供校园生活与概览卡使用`() {
        val pending = state()
        assertEquals("待签到", AttendanceMapper.summaryOf(pending))

        val signed = state(task(signed = true))
        assertEquals("已签到", AttendanceMapper.summaryOf(signed))

        val empty = state(loaded = true, tasks = emptyList())
        assertEquals("今日无任务", AttendanceMapper.summaryOf(empty))

        val unbound = state(bound = false)
        assertNull(AttendanceMapper.summaryOf(unbound))
    }
}
