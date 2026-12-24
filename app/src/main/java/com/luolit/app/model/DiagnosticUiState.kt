package com.luolit.app.model

data class DiagnosticUiState(
    val versionName: String = "",
    val eduSession: Boolean = false,
    val ssoSession: Boolean = false,
    val eduCredential: Boolean = false,
    val ssoCredential: Boolean = false,
    val autoLoginToday: Int = 0,
    val autoLoginTotal: Int = 0,
    val autoLoginSuccess: Int = 0,
    val autoLoginFailure: Int = 0,
    val autoLoginLastOkAt: Long = 0L,
    val logLines: Int = 0,
    val logBytes: Long = 0L,
    val logTail: List<String> = emptyList(),
) {
    val summary: String
        get() = if (logLines == 0) "无日志" else "$logLines 行"
}
