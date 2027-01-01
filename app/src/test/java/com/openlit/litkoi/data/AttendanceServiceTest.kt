package com.openlit.litkoi.data

import com.openlit.litkoi.core.data.campus.AttendanceService
import com.openlit.litkoi.core.data.campus.XsfwService
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AttendanceServiceTest {

    private val listJson = """
        {"code":"0","msg":"成功","data":[{
          "QDKSRQ":"2027-01-01","QDJSRQ":"2027-01-02","QDFS":"1","QJXSSFQD_DISPLAY":"是",
          "QDCS":0,"QDKSSJ":"11:00","SXQDCS":2,"QDPL":"2","QDJSSJ":"23:00","SFQJ":"0",
          "QDLX_DISPLAY":"定位签到","QDPL_DISPLAY":"循环签到",
          "RWBH":"63AD6EDAEF0AFA24E0638A6210AC5C6A","WID":"63AD6EDAEF0BFA24E0638A6210AC5C6A",
          "QJXSSFQD":"1","SFQDFZR":"0","QDFS_DISPLAY":"手机定位签到",
          "QDLX":"477FC1A3D4162355E0638A6210AC0874","RWMC":"2027年元旦假期定位打卡"
        }]}
    """.trimIndent()

    private val todayJson = """
        {"code":"0","msg":"成功","data":{
          "RWXX":{"SFQD":"0","EWMSXSJ_DISPLAY":"","QDJSRQ":"2027-01-02","QDFS":"1",
            "QDKSSJ":"11:00","QDPL_DISPLAY":"循环签到","SFZRQN":"1","FJXX_DISPLAY":"否",
            "JRSFXYQD":"1","CURTIME":"2027-01-01 17:47:10","SFFWWQD":"1",
            "QDKSRQ":"2027-01-01","FJXX":"0","QDPL":"2","QDJSSJ":"23:00",
            "RWBH":"63AD6EDAEF0AFA24E0638A6210AC5C6A",
            "WID":"63AD6EDAEF0BFA24E0638A6210AC5C6A","SFQDFZR":"0",
            "SFFWWQD_DISPLAY":"是","QDFS_DISPLAY":"手机定位签到","SFJS":"0","SFZSJDN":"1",
            "RWMC":"2027年元旦假期定位打卡"},
          "DDLIST":[{"PX":1,"DDMC":"学校","WD":"34.612367",
            "RWBH":"63AD6EDAEF0AFA24E0638A6210AC5C6A",
            "DDDM":"3FD8EA6ED7C66991E0638A6210AC85D6","YXFW":10000,
            "JD":"112.441368"}],
          "QDXX":{},"FJXXRESULT":[],"YQLIST":[]
        }}
    """.trimIndent()

    @Test
    fun `解析今日任务列表与详情字段`() {
        val metas = AttendanceService.parseTaskList(listJson)
        assertEquals(1, metas.size)
        val meta = metas.single()
        assertEquals("63AD6EDAEF0AFA24E0638A6210AC5C6A", meta.rwbh)
        assertEquals("2027年元旦假期定位打卡", meta.title)
        assertEquals("手机定位签到", meta.qdfsLabel)
        assertEquals("11:00", meta.startTime)
        assertEquals("23:00", meta.endTime)
        assertTrue(meta.qjxssfqd)
        assertFalse(meta.sfqj)

        val task = AttendanceService.parseToday(todayJson, meta)
        assertTrue(task.todayNeeded)
        assertTrue(task.inWindow)
        assertFalse(task.signed)
        assertFalse(task.finished)
        assertFalse(task.needsAdditional)
        assertTrue(task.allowOutOfRange)
        assertTrue(task.nativeLocationOnly)
        assertTrue(task.canSign)
        assertEquals(1, task.points.size)
        val point = task.points.single()
        assertEquals("学校", point.name)
        assertEquals("3FD8EA6ED7C66991E0638A6210AC85D6", point.code)
        assertEquals(112.441368, point.lng, 0.000001)
        assertEquals(34.612367, point.lat, 0.000001)
        assertEquals(10000.0, point.radiusMeters, 0.001)
    }

    @Test
    fun `已签到与结束任务不显示为可签`() {
        val meta = AttendanceService.parseTaskList(listJson).single()
        val signed = AttendanceService.parseToday(todayJson, meta).copy(
            signed = true,
            signedAt = "17:48:20",
            signedPlace = "学校",
            inWindow = false,
        )
        assertFalse(signed.canSign)

        val ended = AttendanceService.parseToday(
            todayJson.replace("\"SFJS\":\"0\"", "\"SFJS\":\"1\""),
            meta,
        )
        assertTrue(ended.finished)
        assertFalse(ended.canSign)

        val leave = meta.copy(sfqj = true, qjxssfqd = false)
        assertTrue(leave.blockedByLeave)
        assertFalse(leave.copy(todayNeeded = true, inWindow = true).canSign)
    }

    @Test
    fun `非定位或需要附加信息的任务不走原生一键签到`() {
        val meta = AttendanceService.parseTaskList(listJson).single()
        val scan = AttendanceService.parseToday(todayJson, meta).copy(qdfs = "12")
        assertFalse(scan.nativeLocationOnly)
        val photo = AttendanceService.parseToday(todayJson, meta).copy(qdfs = "14")
        assertFalse(photo.nativeLocationOnly)
        val extra = AttendanceService.parseToday(todayJson, meta).copy(needsAdditional = true)
        assertFalse(extra.nativeLocationOnly)
    }

    @Test
    fun `签到参数在范围内带地点代码在范围外不带`() {
        val inRange = JSONObject(
            AttendanceService.buildSignJson(
                AttendanceService.SignRequest(
                    rwbh = "R1",
                    inRange = true,
                    pointCode = "P1",
                    pointName = "学校",
                    lngBd09 = 112.47,
                    latBd09 = 34.62,
                ),
            ),
        )
        assertEquals("1", inRange.getString("SFFWN"))
        assertEquals("P1", inRange.getString("DDDM"))
        assertEquals("学校", inRange.getString("DDMC"))
        assertEquals("R1", inRange.getString("RWBH"))
        assertEquals(112.47, inRange.getDouble("QDJD"), 0.000001)
        assertEquals(34.62, inRange.getDouble("QDWD"), 0.000001)

        val outRange = JSONObject(
            AttendanceService.buildSignJson(
                AttendanceService.SignRequest(
                    rwbh = "R1",
                    inRange = false,
                    pointCode = "P1",
                    pointName = "洛阳市",
                    lngBd09 = 112.47,
                    latBd09 = 34.62,
                ),
            ),
        )
        assertEquals("0", outRange.getString("SFFWN"))
        assertFalse(outRange.has("DDDM"))
        assertEquals("洛阳市", outRange.getString("DDMC"))
    }

    @Test
    fun `签到结果优先读 data prompt 再回落到 msg`() {
        val (ok, msg) = AttendanceService.parseSignResult(
            """{"code":"0","msg":"成功","data":{"FLAG":"1","prompt":"签到成功"}}""",
        )
        assertTrue(ok)
        assertEquals("签到成功", msg)

        val (bad, badMsg) = AttendanceService.parseSignResult(
            """{"code":"1","msg":"不在签到时间内","data":{}}""",
        )
        assertFalse(bad)
        assertEquals("不在签到时间内", badMsg)
    }

    @Test
    fun `选最近签到点与范围判断正确`() {
        val bd = XsfwService.wgs84ToBd09(112.414, 34.611)
        val points = listOf(
            AttendanceService.Point("A", "远点", bd.lng + 0.002, bd.lat, 100.0),
            AttendanceService.Point("B", "近点", bd.lng + 0.0003, bd.lat, 100.0),
        )
        val nearest = AttendanceService.pickNearest(bd.lng, bd.lat, points)
        assertNotNull(nearest)
        assertEquals("近点", nearest!!.point.name)
        assertTrue(nearest.inRange)
        assertTrue(nearest.distanceMeters in 10.0..50.0)

        val far = AttendanceService.pickNearest(bd.lng + 0.01, bd.lat, points)
        assertNotNull(far)
        assertFalse(far!!.inRange)
        assertNull(AttendanceService.pickNearest(bd.lng, bd.lat, emptyList()))
    }

    @Test
    fun `页面深链带任务编号`() {
        assertEquals(AttendanceService.PAGE_URL, AttendanceService.pageUrl())
        assertEquals(
            "${AttendanceService.SERVICE_URL}#/jrqdxq?RWBH=R1",
            AttendanceService.pageUrl("R1"),
        )
    }
}
