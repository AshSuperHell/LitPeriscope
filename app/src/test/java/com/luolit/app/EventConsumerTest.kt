package com.luolit.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 架构约束：**一次性事件必须有消费方**。
 *
 * `AppEvents` 从 M2 就存在，`BathController` / `CheckinController` 等十几个地方
 * 往里发 `toast`，`CheckinController` 还发 `OpenWeb`。但界面侧**一行订阅都没有** ——
 * 结果是：
 *  - 「预约成功 · 用水码 482913」这类提示全部被静默丢掉；
 *  - 查寝页那个「打开官方查寝页扫码」的按钮点下去毫无反应，也不报错。
 *
 * 这与项目已经踩过两次的坑是同一类（`loginRequest` 两份计数器、`CardLoginActivity`
 * 无启动点）：**生产者接上了，消费者没接上，编译器不会拦，测试也全绿**。
 *
 * 这条测试的做法很笨也很直接：只要源码里有 `events.emit(...)` / `events.toast(...)` /
 * `events.flow`，就要求主入口（`MainActivity`）里出现 `events.flow.collect`。
 * 字数不多，但能防住「又加了一个只有写没有读的事件」。
 */
class EventConsumerTest {

    private val mainActivity = File("src/main/java/com/luolit/app/MainActivity.kt")

    @Test
    fun `发事件的地方必须有人收`() {
        val root = File("src/main/java/com/luolit/app")
        assertTrue("找不到源码目录：${root.absolutePath}", root.isDirectory)

        val emitters = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.name != "AppEvents.kt" }
            .filter { file ->
                val text = file.readText()
                // `events.emit(` 与 `events.toast(` 是唯一的两个发事件入口
                text.contains("events.emit(") || text.contains("events.toast(")
            }
            .map { it.name }
            .toList()

        // 没有任何地方发事件时这条约束自动成立（将来事件通道若被删掉也不用改测试）
        if (emitters.isEmpty()) return

        assertTrue(
            "有人在发事件，但 MainActivity 里找不到 `events.flow.collect`：" +
                "事件会被静默丢掉，界面表现为「点了没反应也不报错」。\n" +
                "发事件的文件：" + emitters.joinToString(", "),
            mainActivity.isFile && mainActivity.readText().contains("events.flow.collect"),
        )
    }

    /**
     * `OpenWeb` 的每一种 tag 都要有落地。
     *
     * 现在是 `"checkin"` 走 `CheckinWebActivity`（共享 CookieManager、自动放行定位权限），
     * 别的 tag 走 `else -> Unit`。新增一种 tag 却忘了接启动，就等于「打开了空气」。
     * 这里只钉住当前唯一的那个 tag，加新 tag 时这条会提醒你同时改两处。
     */
    /**
     * 支付事件必须有落地，且两处充值都要能走出去。
     *
     * 这条是给「声明了 Activity 却没人启动」那一类问题加的守卫：
     * `CardPayWebActivity` 在 manifest 里待了很久、代码也齐全，但**全库没有一处
     * `startActivity`** —— 充值下单成功后拿到支付地址，然后什么也不发生。
     * 界面表现为「点了去支付，页面不动」，不崩溃、不报错。
     */
    @Test
    fun `支付事件拉起支付页`() {
        val text = mainActivity.readText()
        assertTrue(
            "MainActivity 应处理 OpenPay 事件",
            text.contains("is AppEvent.OpenPay ->"),
        )
        assertTrue(
            "处理 OpenPay 时应拉起 CardPayWebActivity",
            text.contains("CardPayWebActivity::class.java"),
        )
        assertTrue(
            "支付回来要拉一次余额，否则卡片停在旧数字",
            text.contains("onPayReturned()"),
        )
    }

    /**
     * 两处充值都必须真的发出支付事件。
     *
     * 反过来的坑：界面按钮接好了、Controller 也算出了 `payUrl`，但没人把它变成
     * 一次 `OpenPay`，于是按钮点了只会在状态里留下一个没人读的字符串。
     */
    @Test
    fun `校园卡与电费都会发支付事件`() {
        listOf(
            "src/main/java/com/luolit/app/data/campus/CardController.kt",
            "src/main/java/com/luolit/app/data/campus/PowerController.kt",
        ).forEach { path ->
            val file = File(path)
            assertTrue("找不到 $path", file.isFile)
            assertTrue(
                "$path 下单成功后应发 OpenPay，否则支付页永远不会打开",
                file.readText().contains("AppEvent.OpenPay("),
            )
        }
    }

    @Test
    fun `查寝的 OpenWeb 事件有对应页面`() {
        val text = mainActivity.readText()
        assertTrue(
            "MainActivity 应处理 tag == \"checkin\" 的 OpenWeb 事件",
            text.contains("\"checkin\" ->"),
        )
        assertTrue(
            "处理 checkin 事件时应拉起 CheckinWebActivity",
            text.contains("CheckinWebActivity::class.java"),
        )
    }
}