package com.luolit.app.model

import com.luolit.app.core.data.sync.ImportPlan
import com.luolit.app.core.data.sync.WebDav

/**
 * WebDAV 同步（默认坚果云）的界面状态。
 *
 * [server] / [directory] / [user] / [file] 是**明文回显**（设置页要能编辑）；
 * 密码只以 [hasPassword] 的形式出现，界面上永远不回显明文，改了才覆盖。
 *
 * [pendingImport] 非空表示「已经下载并算好了合并计划，等用户点确认」。
 * 导入会覆盖本机数据与偏好，所以不能下载完就自动生效。
 */
data class DavUiState(
    val server: String = WebDav.JIANGUOYUN_URL,
    val directory: String = "/luolit",
    val user: String = "",
    val file: String = WebDav.DEFAULT_REMOTE_FILE,
    val hasPassword: Boolean = false,
    val autoUpload: Boolean = true,
    val autoDownload: Boolean = true,
    /** 上一次成功同步的时刻（上传或下载都算）。 */
    val lastAt: Long = 0L,
    val busy: Boolean = false,
    /** 正在做什么，按钮上文案用。 */
    val busyLabel: String = "",
    /** 一次性的结果说明（成功或失败），展示在分组里。 */
    val message: String? = null,
    val messageOk: Boolean = true,
    /** 连接测试是否通过过；null = 还没测过。 */
    val tested: Boolean? = null,
    val pendingImport: ImportPlan? = null,
) {
    /** 配置是否完整到可以发起请求。 */
    val configured: Boolean
        get() = server.isNotBlank() && user.isNotBlank() && hasPassword
}
