package com.luolit.app.model

import com.luolit.app.core.data.sync.SyncPrefs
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
 * 同步本身是自动的：考试页下拉、保存/删除考试都会触发，所以这里没有「待确认方向」
 * 那种状态 —— 唯一的例外是设置，它没法合并，只能二选一（见 [pendingPrefs]）。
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
    /**
     * 非空 = 云端设置与本机不同，等用户选一份。
     *
     * 只有设置需要这一步：考试是并集、课程表以云端为准，都不需要选。
     * 设置没法合并（逐字段拼会得到用户没设过的组合），只能二选一。
     */
    val pendingPrefs: SyncPrefs? = null,
    /**
     * 非空 = 用户点了「上传本机」，正等他看完说明、拖滑块确认。
     *
     * 上传不是普通的同步：它会打一条一次性覆盖指令，**别的设备下次刷新时
     * 本机数据会被云端整份替换**。这种不可撤销的动作要用户明确表态，
     * 不能点一下就执行。
     */
    val pendingOverwrite: Boolean = false,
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
