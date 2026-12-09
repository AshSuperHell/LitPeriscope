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

    /**
     * 云端同步的结果提示。
     *
     * 与 [Toast] 分开是为了让外壳能**节流**：自动上传跟着改设置走，连续调几次外观
     * 就会连弹好几次。同样的文字在短时间内只播一次，用户才不会觉得在刷屏。
     *
     * 为什么必须有一条可见的反馈：自动上传是**默认开着**的，它会在用户看不见的地方
     * 改写云端。全程没有任何提示时，用户对「云端到底有没有我的数据」完全无法建立信任
     * ——真机上撞到过：新建考试后云端已被改，界面上什么都没发生。
     */
    data class SyncToast(val text: String) : AppEvent

    /** 需要打开某个网页（查寝官方页、支付页）。旧的各种 `*Request` 计数器的替代。 */
    data class OpenWeb(val url: String, val tag: String = "") : AppEvent

    /**
     * 打开支付页。
     *
     * 与 [OpenWeb] 分开是因为两者的**落地方式不同**：查寝是普通 WebView 页（共享
     * CookieManager、要放行定位），支付页则要处理「跳转农行 App 再回来」「只在特定
     * 域名里注入 JS 桥」这些事，走的是 [com.luolit.app.login.CardPayWebActivity]。
     * 合成一个事件就得在外壳里按 url 猜意图，而 url 是后端给的，猜不准。
     *
     * [tag] 只是给日志与调试看的，不要拿它做分支。
     */
    data class OpenPay(val url: String, val tag: String = "") : AppEvent

    /** 调起系统浏览器打开外部链接（如新版本 APK 直链或 Gitee Releases 下载页）。 */
    data class OpenExternal(val url: String) : AppEvent

    /**
     * 调起系统安装器安装应用内下载好的 APK。
     *
     * 与 [OpenExternal] 分开：这个要走 FileProvider 授权、还要处理「安装未知应用」
     * 权限，落地方式与打开网页完全不同。
     */
    data class InstallApk(val path: String) : AppEvent
}
