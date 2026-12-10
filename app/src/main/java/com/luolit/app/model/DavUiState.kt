package com.luolit.app.model

import com.luolit.app.core.data.sync.WebDav

/**
 * WebDAV 同步的界面状态。
 *
 * [server] / [directory] / [user] 是**明文回显**（设置页要能编辑）；
 * 密码只以 [hasPassword] 的形式出现，界面上永远不回显明文，改了才覆盖。
 *
 * 文件名不是用户可改项：三个通道各有固定名字（见 `SyncChannel`），
 * 让用户自己填只会让两台设备的文件名对不上，云端数据互相看不见。
 *
 * 同步按各条记录的修改时间合并。
 */
data class DavUiState(
    val server: String = WebDav.JIANGUOYUN_URL,
    val directory: String = "/luolit",
    val user: String = "",
    val hasPassword: Boolean = false,
    /** 自动同步开关：开着时考试页下拉、保存/删除考试会自动同步。 */
    val autoUpload: Boolean = true,
    /** 云端同步包里各类数据的条数；点「网盘数据」读完才有，关掉对话框清空。 */
    val remoteStats: List<RemoteStat>? = null,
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

) {
    /** 配置是否完整到可以发起请求。 */
    val configured: Boolean
        get() = server.isNotBlank() && user.isNotBlank() && hasPassword
}

/**
 * 「网盘数据」对话框里的一行：某项数据叫什么、云端有多少。
 *
 * 只放已经算好的字符串，弹层不参与计算 —— 统计口径要能被单测断言。
 */
data class RemoteStat(val label: String, val value: String)
