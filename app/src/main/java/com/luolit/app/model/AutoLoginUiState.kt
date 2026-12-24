package com.luolit.app.model

data class AutoLoginUiState(
    val enabled: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val autoLogin: Boolean = false,
    val blockedReason: String = "",
    val testBusy: Boolean = false,
    val testOk: Boolean? = null,
    val testMessage: String? = null,
)
