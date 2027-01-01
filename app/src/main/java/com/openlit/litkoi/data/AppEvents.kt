package com.openlit.litkoi.data

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

class AppEvents {

    private val channel = Channel<AppEvent>(Channel.UNLIMITED)

    val flow: Flow<AppEvent> = channel.receiveAsFlow()

    fun emit(event: AppEvent) {
        channel.trySend(event)
    }

    fun toast(text: String) {
        if (text.isNotBlank()) emit(AppEvent.Toast(text))
    }
}

sealed interface AppEvent {

    data class Toast(val text: String) : AppEvent

    //为什么必须有一条可见的反馈：自动上传是默认开着的，它会在用户看不见的地方改写云端。
    data class SyncToast(val text: String) : AppEvent

    data class OpenWeb(val url: String, val tag: String = "") : AppEvent

    //tag 只是给日志与调试看的，不要拿它做分支。
    data class OpenPay(val url: String, val tag: String = "") : AppEvent

    data class OpenExternal(val url: String) : AppEvent

    data class InstallApk(val path: String) : AppEvent
}
