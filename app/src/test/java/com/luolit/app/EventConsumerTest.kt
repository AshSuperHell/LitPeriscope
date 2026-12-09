package com.luolit.app

import java.io.File
import org.junit.Assert.assertNotNull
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
 * `events.flow`，就要求在源码里找到一个 `events.flow.collect`，并且那个文件同时处理了
 * 查寝与支付事件。字数不多，但能防住「又加了一个只有写没有读的事件」。
 *
 * 不钉死文件名：消费方从 `MainActivity` 拆到了 `AppEventEffects.kt`，
 * 约束是「有人收」，不是「必须写在主入口」。
 */
class EventConsumerTest {

    private val sourceRoot = File("src/main/java/com/luolit/app")

    /** 订阅 `events.flow` 的文件；找不到返回 null。 */
    private val eventConsumer: File? by lazy {
        sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .firstOrNull { it.readText().contains("events.flow.collect") }
    }

    @Test
    fun `发事件的地方必须有人收`() {
        assertTrue("找不到源码目录：${sourceRoot.absolutePath}", sourceRoot.isDirectory)

        val emitters = sourceRoot.walkTopDown()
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

        assertNotNull(
            "有人在发事件，但源码里找不到 `events.flow.collect`：" +
                "事件会被静默丢掉，界面表现为「点了没反应也不报错」。\n" +
                "发事件的文件：" + emitters.joinToString(", "),
            eventConsumer,
        )
    }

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
        val text = requireConsumer()
        assertTrue(
            "事件消费方应处理 OpenPay",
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
        val text = requireConsumer()
        assertTrue(
            "事件消费方应处理 tag == \"checkin\" 的 OpenWeb 事件",
            text.contains("\"checkin\" ->"),
        )
        assertTrue(
            "处理 checkin 事件时应拉起 CheckinWebActivity",
            text.contains("CheckinWebActivity::class.java"),
        )
    }

    @Test
    fun `外部链接事件有消费方拉起浏览器`() {
        val text = requireConsumer()
        assertTrue(
            "事件消费方应处理 OpenExternal（更新下载页等外部链接）",
            text.contains("is AppEvent.OpenExternal ->"),
        )
        assertTrue(
            "处理 OpenExternal 时应走 ACTION_VIEW 拉起系统浏览器",
            text.contains("Intent.ACTION_VIEW"),
        )
    }

    /**
     * 自动上传的提示必须有消费方。
     *
     * 自动上传默认开着，会在用户看不见的地方改写云端；没有这条提示时，
     * 用户对「云端到底有没有我的数据」完全无法建立信任 —— 真机上撞到过：
     * 新建考试后云端已被改，屏幕上什么都没发生。
     */
    @Test
    fun `同步提示事件有消费方`() {
        val text = requireConsumer()
        assertTrue(
            "事件消费方应处理 SyncToast（自动上传提示）",
            text.contains("is AppEvent.SyncToast ->"),
        )
        assertTrue(
            "同步提示要落到 toast，否则发了也没人看见",
            text.contains("toastState.show(event.text)"),
        )
    }

    private fun requireConsumer(): String {
        val file = eventConsumer
        assertNotNull("找不到任何 `events.flow.collect` 订阅方", file)
        return file!!.readText()
    }
}
