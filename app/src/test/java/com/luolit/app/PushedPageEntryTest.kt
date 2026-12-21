package com.luolit.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 架构约束：**做了页面就等于欠一个入口**。
 *
 * `CheckinWebActivity` 在 manifest 里待了很久却没有任何 `startActivity`，
 * `CampusCoordinator.onCookie()` 也无人调用 —— 统一身份永远绑不上，表面上只是
 * 「余额卡一直显示旧的」。同一类问题还会以另一种形式出现：页面写好了、
 * 路由也注册了，但**没有一处能点进**，于是它等于不存在。
 *
 * 这条测试钉住两条链路：
 *  1. 每个推入页路由常量，都在 `NativeApp` 的 `MochiNavHost` 里有一个渲染分支；
 *  2. 澡堂与查寝除了概览卡（有数据条件）之外，还要有一个**不依赖数据**的入口
 *     —— 平时是「校园生活」标签页，标签被关掉时回落成设置里的一组。
 */
class PushedPageEntryTest {

    private val nativeApp = File("src/main/java/com/luolit/app/ui/native/NativeApp.kt")

    @Test
    fun `推入页路由都有渲染分支`() {
        assertTrue("找不到 NativeApp.kt", nativeApp.isFile)
        val text = nativeApp.readText()
        listOf("BathRoute", "CheckinRoute", "ChargersRoute").forEach { route ->
            assertTrue(
                "NativeApp 里注册了 $route，但找不到 `route == $route ->` 的渲染分支",
                text.contains("route == $route ->"),
            )
        }
    }

    /**
     * 进页面时要主动刷一次。
     *
     * `BathController` 的初始状态只有磁盘上的默认浴室码，`bathrooms` 是空的；
     * `CheckinController` 的初始状态 `loaded = false`。不刷的话两页永远停在
     * 「还没读到…」，而用户看到的是空白——像是坏了。
     */
    @Test
    fun `进页面会主动刷新`() {
        val text = nativeApp.readText()
        assertTrue("进澡堂页应触发一次 refresh", text.contains("bathActions.refresh()"))
        assertTrue("进查寝页应触发一次 refresh", text.contains("checkinActions.refresh()"))
        assertTrue("进充电桩页应触发一次 refresh", text.contains("chargerActions.refreshIfStale()"))
    }

    /**
     * 澡堂 / 查寝必须有**不依赖数据**的入口。
     *
     * 概览卡的两个条件都是「有数据才出现」：
     *  - 澡堂卡要 `activeOrder != null`（可用户恰恰是没订单时才来约）；
     *  - 查寝卡要 `bound && loaded`（冷启动直接进设置的用户没有这张卡）。
     *
     * 现在两个页面升成了底部标签页（`NavPage.Campus`），那是常驻入口。
     * 但标签页可以被用户关掉（设置 → 页面设置），那时设置首页必须回落出
     * 「校园生活」这一组 —— 否则就是「页面做好了、入口却找不到」的老毛病。
     * 这条测试钉住回落组的两行 key 与 `NativeApp` 的接线。
     */
    @Test
    fun `校园生活页有澡堂与查寝入口`() {
        val campus = File("src/main/java/com/luolit/app/feature/campus/CampusScreen.kt")
        val mapper = File("src/main/java/com/luolit/app/feature/campus/CampusMapper.kt")
        assertTrue("找不到 CampusScreen.kt", campus.isFile)
        assertTrue("找不到 CampusMapper.kt", mapper.isFile)

        val screen = campus.readText()
        assertTrue("校园生活页应能打开澡堂", screen.contains("onOpenBath"))
        assertTrue("校园生活页应能打开查寝", screen.contains("onOpenCheckin"))

        val rows = mapper.readText()
        assertTrue("缺少澡堂入口行", rows.contains("\"campus-bath\""))
        assertTrue("缺少查寝入口行", rows.contains("\"campus-checkin\""))
    }

    /** 关掉标签页之后的回落入口：设置首页的「校园生活」组。 */
    @Test
    fun `校园生活标签关掉后设置里有回落入口`() {
        val mapper = File("src/main/java/com/luolit/app/feature/settings/SettingsMapper.kt")
        val text = mapper.readText()
        assertTrue("缺少「校园生活」回落组", text.contains("\"校园生活\""))
        assertTrue("缺少澡堂入口行", text.contains("\"life-bath\""))
        assertTrue("缺少查寝入口行", text.contains("\"life-checkin\""))
        assertTrue(
            "回落组必须挂在「校园生活页不可见」这个条件上，否则平时会重复给入口",
            text.contains("!state.pages.isVisible(NavPage.Campus)"),
        )
    }

    /** 「校园生活」必须真的在标签栏里 —— 页面写好了但标签里没有，等于不存在。 */
    @Test
    fun `校园生活是标签页`() {
        val navPage = File("src/main/java/com/luolit/app/model/NavPage.kt")
        assertTrue("找不到 NavPage.kt", navPage.isFile)
        val text = navPage.readText()
        assertTrue("NavPage 里缺少校园生活页", text.contains("Campus("))
        assertTrue(
            "NativeApp 的标签页 when 里没有 Campus 分支",
            nativeApp.readText().contains("NavPage.Campus ->"),
        )
    }
}
