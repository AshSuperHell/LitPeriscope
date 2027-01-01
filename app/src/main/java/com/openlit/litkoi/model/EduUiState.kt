package com.openlit.litkoi.model

import com.openlit.litkoi.core.model.Snapshot

enum class Phase {
    Boot,
    NeedLogin,
    Loading,
    Ready,
    Failed,
}

enum class RefreshMark {
    None,

    Ok,

    Notice,

    Warn,

    //单独一档是因为 Ok 和 Warn 都会说谎：报 Ok 会让用户以为余额也是新的，报 Warn 又把他刚刷到的课表说成失败。
    Partial,
}

data class EduUiState(
    val phase: Phase = Phase.Boot,
    val snapshot: Snapshot? = null,
    val error: String? = null,
    val refreshing: Boolean = false,
    val refreshMark: RefreshMark = RefreshMark.None,
    val refreshReason: String? = null,
    //登录态已失效，但本地还有缓存：照常显示数据，只是不能改、不能刷新。
    //只有「确实有东西可看」时才进这个状态；一份缓存都没有时仍然只能去登录。
    val readOnly: Boolean = false,
    //两者都进只读，但文案不能一样，主动退出的人看到「已失效」会以为出了故障。
    val everExpired: Boolean = false,
    val lastSyncAt: Long = 0L,
    val weekIndex: Int = 0,
)
