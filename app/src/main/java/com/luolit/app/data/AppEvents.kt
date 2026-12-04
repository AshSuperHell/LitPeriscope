package com.luolit.app.data

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * 应用级的**一次性事件**通道。
 *
 * 状态用 `StateFlow`，事件用通道 —— 这条界线在 M2 划清：
 *
 * | 类型 | 例子 | 为什么 |
 * |---|---|---|
 * | 状态 | 余额、课表、是否忙碌 | 界面随时重进都要看到当前值，必须可重放 |
 * | 事件 | 「已添加考试」、拉起登录页、打开支付页 | 只该发生一次；放进状态就得靠「消费后清零」，
 * 而清零本身又是一次状态变更，进程重建时还会重放一遍 |
 *
 * 之前 [com.luolit.app.ui.UiState] 里同时塞了这两种：`toast`、`loginRequest`、
 * `openWebRequest` 都是「用计数器模拟事件」的产物，其中 `loginRequest` 还得靠界面
 * 手动 `consumeLoginRequest()` 归零，否则重建后会自己弹出登录页。
 *
 * 缓冲是无限的：事件消费者（外壳）可能比生产者晚一步订阅，`trySend` 不阻塞生产者。
 */
class AppEvents {

    private val channel = Channel<AppEvent>(Channel.UNLIMITED)

    /** 外壳订阅这一条，转成 Snackbar / 打开页面 / 拉起登录。 */
    val flow: Flow<AppEvent> = channel.receiveAsFlow()

    fun emit(event: AppEvent) {
        channel.trySend(event)
    }

    fun toast(text: String) {
        if (text.isNotBlank()) emit(AppEvent.Toast(text))
    }
}

/** 一次性事件的种类。新增一种就往这里加一个，`when` 会逼着外壳处理。 */
sealed interface AppEvent {

    /** 一句提示。等价于旧 `UiState.toast`，但只播一次。 */
    data class Toast(val text: String) : AppEvent

    /** 需要打开某个网页（查寝官方页、支付页）。旧的各种 `*Request` 计数器的替代。 */
    data class OpenWeb(val url: String, val tag: String = "") : AppEvent
}
