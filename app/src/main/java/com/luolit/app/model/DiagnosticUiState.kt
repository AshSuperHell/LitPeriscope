package com.luolit.app.model

/**
 * 诊断页看到的东西：本机状态 + 日志尾巴。
 *
 * **只放「界面画得出来的」**，读文件与清文件由 `DiagnosticController` 做 ——
 * `feature` 层不许碰磁盘和 Keystore（`FeatureBoundaryTest` 守）。
 *
 * 这里刻意不出现 cookie 值、学号、姓名：日志本身已经脱敏（`AuthLog.sanitizeMessage`），
 * 界面这一层连「有没有」都只以布尔出现，免得截图外传时带出账号信息。
 */
data class DiagnosticUiState(
    val versionName: String = "",
    /** 教务有可用 Cookie。 */
    val eduSession: Boolean = false,
    /** 统一身份（校园卡）有可用 Cookie。 */
    val ssoSession: Boolean = false,
    /** 本机存了教务账号密码。 */
    val eduCredential: Boolean = false,
    /** 本机存了统一身份账号密码。 */
    val ssoCredential: Boolean = false,
    /** 今天失败的统一身份自动重登次数；成功不计数。 */
    val autoLoginToday: Int = 0,
    /** 累计发起的自动重登次数。 */
    val autoLoginTotal: Int = 0,
    /** 累计成功次数。 */
    val autoLoginSuccess: Int = 0,
    /** 累计失败次数。 */
    val autoLoginFailure: Int = 0,
    /** 最近一次自动重登**成功**的时刻；0 表示还没成功过。 */
    val autoLoginLastOkAt: Long = 0L,
    /** 日志总行数。0 表示这一版还没写过任何东西。 */
    val logLines: Int = 0,
    val logBytes: Long = 0L,
    /** 最近若干行，**新的在前**。整份日志可能有几千行，界面只给尾巴。 */
    val logTail: List<String> = emptyList(),
) {
    /** 首页入口右侧那句摘要。 */
    val summary: String
        get() = if (logLines == 0) "无日志" else "$logLines 行"
}
