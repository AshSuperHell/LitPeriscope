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