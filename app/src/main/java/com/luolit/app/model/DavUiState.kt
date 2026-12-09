package com.luolit.app.model

import com.luolit.app.core.data.sync.ImportPlan
import com.luolit.app.core.data.sync.SyncItem
import com.luolit.app.core.data.sync.SyncMerge
import com.luolit.app.core.data.sync.SyncScope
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
    /** 勾选要上传/取回的内容项。空集合 = 用户一个都没选。 */
    val scope: Set<SyncItem> = SyncScope.ALL,
    /** 「同步内容」明细是否展开。纯界面状态，不落盘。 */
    val scopeExpanded: Boolean = false,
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
    val pendingImport: ImportPlan? = null,
    /**
     * 自动上传被云端改动拦住时，这里放一份待用户决定的方向。
     *
     * 与 [pendingImport] 是两件事：那个是「下载了等确认导入」，这个是「想上传但云端变了」。
     */
    val pendingConflict: SyncConflict? = null,
    /**
     * 非空 = 「合并」确认框正在打开。
     *
     * 里面记的是**默认方向**（云端设置是否更新），按钮会用 `Primary` 标出推荐项；
     * 真正写盘时用哪一份由用户点的那一下决定，见 `DavController.applyConflictMerge`。
     */
    val mergeFromRemote: Set<SyncItem>? = null,
) {
    /** 配置是否完整到可以发起请求。 */
    val configured: Boolean
        get() = server.isNotBlank() && user.isNotBlank() && hasPassword

    /**
     * 导入确认弹层的正文。`null` = 没有待确认的导入。
     *
     * 只写「云端比本机新还是旧」不够：用户真正要知道的是**会覆盖掉什么**。
     * 所以按 [ImportPlan.overwritesData] / [ImportPlan.overwritesPrefs] 分开说，
     * 两个都为假时（本机空着）说「直接写入」—— 那时谈不上覆盖。
     *
     * 放在这里而不是 mapper 里，是因为弹层在 `SettingsScreen` 直接读 `state.dav`，
     * 而文案必须能被单测断言（`DavUiStateTest`），不能写在 composable 里。
     */
    val pendingImportMessage: String?
        get() {
            val plan = pendingImport ?: return null
            val freshness = SyncMerge.freshnessLabel(plan.remoteDataAt, plan.localDataAt)
            val scope = when {
                plan.overwritesData && plan.overwritesPrefs ->
                    "会覆盖本机的课表、手动考试、校园卡余额，以及外观与提醒设置"
                plan.overwritesData -> "会覆盖本机的课表、手动考试与校园卡余额"
                plan.overwritesPrefs -> "会覆盖本机的外观与提醒设置"
                else -> "本机还没有这些数据，直接写入"
            }
            return "$freshness。$scope。"
        }
}

/**
 * 「网盘数据」对话框里的一行：某项数据叫什么、云端有多少。
 *
 * 只放已经算好的字符串，弹层不参与计算 —— 统计口径要能被单测断言。
 */
data class RemoteStat(val label: String, val value: String)

/**
 * 自动上传前发现云端被别的设备改过。
 *
 * 只保存给用户看的信息；真正的两份内容留在 [com.luolit.app.data.dav.DavController] 的
 * 内存里，用户选完方向就立刻用掉，不落盘（避免旧包在下次启动被误用）。
 */
data class SyncConflict(
    /** 云端那份来自哪台设备（包里的 `from`）。 */
    val remoteFrom: String,
    /** 云端那份的打包时间。 */
    val remoteAt: Long,
    /** 云端数据基准时间，用来说明「比本机新还是旧」。 */
    val remoteDataAt: Long,
    /** 本机数据基准时间。 */
    val localDataAt: Long,
) {
    /** 弹层正文：谁改的、什么时候、哪份更新。 */
    val message: String
        get() {
            val who = remoteFrom.ifBlank { "另一台设备" }
            val whenText = if (remoteAt <= 0L) {
                "时间未知"
            } else {
                java.time.LocalDateTime.ofInstant(
                    java.time.Instant.ofEpochMilli(remoteAt),
                    java.time.ZoneId.systemDefault(),
                ).format(java.time.format.DateTimeFormatter.ofPattern("M月d日 HH:mm"))
            }
            return "云端那份在 $whenText 由 $who 上传，" +
                "${SyncMerge.freshnessLabel(remoteDataAt, localDataAt)}。\n" +
                "选一份继续，或先合并。"
        }
}
