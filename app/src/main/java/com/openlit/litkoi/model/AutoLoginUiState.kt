package com.openlit.litkoi.model

data class AutoLoginUiState(
    val enabled: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val blockedReason: String = "",
    val testBusy: Boolean = false,
    val testOk: Boolean? = null,
    val testMessage: String? = null,
)
