package com.openlit.litkoi

import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

//架构约束：一次性事件必须有消费方。
class EventConsumerTest {

    private val sourceRoot = File("src/main/java/com/openlit/litkoi")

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
                text.contains("events.emit(") || text.contains("events.toast(")
            }
            .map { it.name }
            .toList()

        if (emitters.isEmpty()) return

        assertNotNull(
            "有人在发事件，但源码里找不到 `events.flow.collect`：" +
                "事件会被静默丢掉，界面表现为「点了没反应也不报错」。\n" +
                "发事件的文件：" + emitters.joinToString(", "),
            eventConsumer,
        )
    }

    //支付事件必须有落地，且两处充值都要能走出去。
    //界面表现为「点了去支付，页面不动」，不崩溃、不报错。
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

    //两处充值都必须真的发出支付事件。
    //反过来的坑：界面按钮接好了、Controller 也算出了 payUrl，但没人把它变成一次 OpenPay，于是按钮点了只会在状态里留下一个没人读的字符串。
    @Test
    fun `校园卡与电费都会发支付事件`() {
        listOf(
            "src/main/java/com/openlit/litkoi/data/campus/CardController.kt",
            "src/main/java/com/openlit/litkoi/data/campus/PowerController.kt",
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
    fun `签到的 OpenWeb 事件有对应页面`() {
        val text = requireConsumer()
        assertTrue(
            "事件消费方应处理 tag == \"attendance\" 的 OpenWeb 事件",
            text.contains("\"attendance\" ->"),
        )
        assertTrue(
            "处理 attendance 事件时应走签到模式保存独立 cookie",
            text.contains("CheckinWebActivity.EXTRA_ATTENDANCE_MODE"),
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

    //自动上传的提示必须有消费方。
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
