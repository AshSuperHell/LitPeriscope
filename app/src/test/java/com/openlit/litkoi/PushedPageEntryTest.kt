package com.openlit.litkoi

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

//澡堂与查寝除了概览卡（有数据条件）之外，还要有一个不依赖数据的入口，平时是「校园生活」标签页，标签被关掉时回落成设置里的一组。
class PushedPageEntryTest {

    private val nativeApp = File("src/main/java/com/openlit/litkoi/ui/native/NativeApp.kt")

    @Test
    fun `推入页路由都有渲染分支`() {
        assertTrue("找不到 NativeApp.kt", nativeApp.isFile)
        val text = nativeApp.readText()
        listOf("BathRoute", "CheckinRoute", "ChargersRoute", "SchoolCalendarRoute").forEach { route ->
            assertTrue(
                "NativeApp 里注册了 $route，但找不到 `route == $route ->` 的渲染分支",
                text.contains("route == $route ->"),
            )
        }
    }

    @Test
    fun `课表页有校历入口且接到推入路由`() {
        val schedule = File("src/main/java/com/openlit/litkoi/feature/schedule/ScheduleScreen.kt")
        assertTrue("找不到 ScheduleScreen.kt", schedule.isFile)
        assertTrue("课表页应提供校历入口回调", schedule.readText().contains("onOpenSchoolCalendar"))
        assertTrue(
            "NativeApp 应把课表页校历入口接到 SchoolCalendarRoute",
            nativeApp.readText().contains("onOpenSchoolCalendar = { nav.push(SchoolCalendarRoute) }"),
        )
    }

    @Test
    fun `进页面会主动刷新`() {
        val text = nativeApp.readText()
        assertTrue("进澡堂页应触发一次 refresh", text.contains("bathActions.refresh()"))
        assertTrue("进查寝页应触发一次 refresh", text.contains("checkinActions.refresh()"))
        assertTrue("进签到页应触发一次 refresh", text.contains("attendanceActions.refresh()"))
        assertTrue("进充电桩页应触发一次 refresh", text.contains("chargerActions.refreshIfStale()"))
    }

    //澡堂 / 查寝必须有不依赖数据的入口。
    @Test
    fun `校园生活页有澡堂与查寝入口`() {
        val campus = File("src/main/java/com/openlit/litkoi/feature/campus/CampusScreen.kt")
        val mapper = File("src/main/java/com/openlit/litkoi/feature/campus/CampusMapper.kt")
        assertTrue("找不到 CampusScreen.kt", campus.isFile)
        assertTrue("找不到 CampusMapper.kt", mapper.isFile)

        val screen = campus.readText()
        assertTrue("校园生活页应能打开澡堂", screen.contains("onOpenBath"))
        assertTrue("校园生活页应能打开查寝", screen.contains("onOpenCheckin"))
        assertTrue("校园生活页应能打开校历", screen.contains("onOpenSchoolCalendar"))

        val rows = mapper.readText()
        assertTrue("缺少澡堂入口行", rows.contains("\"campus-bath\""))
        assertTrue("缺少签到与查寝入口行", rows.contains("\"campus-checkin\""))
        assertTrue("合并入口应包含今日签到", rows.contains("AttendanceMapper.summaryOf"))
    }

    @Test
    fun `校园生活标签关掉后设置里有回落入口`() {
        val mapper = File("src/main/java/com/openlit/litkoi/feature/settings/SettingsMapper.kt")
        val text = mapper.readText()
        assertTrue("缺少「校园生活」回落组", text.contains("\"校园生活\""))
        assertTrue("缺少澡堂入口行", text.contains("\"life-bath\""))
        assertTrue("缺少查寝入口行", text.contains("\"life-checkin\""))
        assertTrue(
            "回落组必须挂在「校园生活页不可见」这个条件上，否则平时会重复给入口",
            text.contains("!state.pages.isVisible(NavPage.Campus)"),
        )
    }

    //「校园生活」必须真的在标签栏里，页面写好了但标签里没有，等于不存在。
    @Test
    fun `校园生活是标签页`() {
        val navPage = File("src/main/java/com/openlit/litkoi/model/NavPage.kt")
        assertTrue("找不到 NavPage.kt", navPage.isFile)
        val text = navPage.readText()
        assertTrue("NavPage 里缺少校园生活页", text.contains("Campus("))
        assertTrue(
            "NativeApp 的标签页 when 里没有 Campus 分支",
            nativeApp.readText().contains("NavPage.Campus ->"),
        )
    }
}
