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
 *     —— 设置在「校园生活」组里。
 */
class PushedPageEntryTest {

    private val nativeApp = File("src/main/java/com/luolit/app/ui/native/NativeApp.kt")
    private val settingsMapper = File("src/main/java/com/luolit/app/feature/settings/SettingsMapper.kt")

    @Test
    fun `推入页路由都有渲染分支`() {
        assertTrue("找不到 NativeApp.kt", nativeApp.isFile)
        val text = nativeApp.readText()
        listOf("BathRoute", "CheckinRoute").forEach { route ->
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
    }

    /**
     * 澡堂 / 查寝必须有**不依赖数据**的入口。
     *
     * 概览卡的两个条件都是「有数据才出现」：
     *  - 澡堂卡要 `activeOrder != null`（可用户恰恰是没订单时才来约）；
     *  - 查寝卡要 `bound && loaded`（冷启动直接进设置的用户没有这张卡）。
     *
     * 所以在设置首页的「校园生活」组里各留一行。这条测试防的是「以后重构设置页
     * 时顺手把这一组删掉，两个页面又变成没有入口」。
     */
    @Test
    fun `设置首页有校园生活入口`() {
        assertTrue("找不到 SettingsMapper.kt", settingsMapper.isFile)
        val text = settingsMapper.readText()
        assertTrue("设置首页缺少「校园生活」分组", text.contains("\"校园生活\""))
        assertTrue("缺少澡堂入口行", text.contains("\"life-bath\""))
        assertTrue("缺少查寝入口行", text.contains("\"life-checkin\""))
    }
}