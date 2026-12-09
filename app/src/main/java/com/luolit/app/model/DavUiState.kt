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
 * [pending] 非空表示「已经读到了云端那一份，等用户选方向」。上传、下载、刚配好网盘
 * 三条路都汇到这一个状态：只要本机与云端都可能有数据，就必须让用户选，不能替他决定。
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
    /** 非空 = 云端那份已读到，等用户在「本机 / 云端 / 合并」里选一个。 */
    val pending: SyncChoice? = null,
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

    /** 待选方向的弹层正文。`null` = 没有待选择的事。 */
    val pendingMessage: String?
        get() {
            val plan = pending?.plan ?: return null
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
 * 云端那份读到了、还没决定怎么处理。
 *
 * 上传、下载、刚配好网盘三条路都汇到这里 —— 它们的区别只在「为什么读云端」，
 * 而**要不要覆盖、覆盖谁**是同一个问题，所以只留一个状态、一个弹层。
 * 早先分成 `pendingImport`（下载）与 `pendingConflict`（上传被拦）两份，
 * 结果是同一件事长了两张脸，文案与按钮还得各写一遍。
 *
 * [plan] 里带着云端包与覆盖判定；[reason] 只影响正文第一句怎么说。
 */
data class SyncChoice(
    val plan: ImportPlan,
    val reason: Reason,
) {
    enum class Reason {
        /** 用户主动点「从网盘取回」。 */
        Download,

        /** 自动上传前发现云端在别处被改过。 */
        Conflict,

        /** 刚配好网盘，第一次读云端。 */
        FirstSetup,
    }

    /** 云端那份来自哪台设备（包里的 `from`）。 */
    val remoteFrom: String get() = plan.bundle.from

    /** 云端那份的打包时间。 */
    val remoteAt: Long get() = plan.bundle.at

    /** 弹层标题：三种来由要说清「为什么现在问你」。 */
    val title: String
        get() = when (reason) {
            Reason.Download -> "从网盘取回？"
            Reason.Conflict -> "云端那份变了"
            Reason.FirstSetup -> "云端已有同步数据"
        }

    /** 弹层正文：谁改的、什么时候、哪份更新。 */
    val message: String
        get() {
            val base = SyncMerge.freshnessLabel(plan.remoteDataAt, plan.localDataAt)
            val who = remoteFrom.ifBlank { "另一台设备" }
            val whenText = if (remoteAt <= 0L) {
                "时间未知"
            } else {
                java.time.LocalDateTime.ofInstant(
                    java.time.Instant.ofEpochMilli(remoteAt),
                    java.time.ZoneId.systemDefault(),
                ).format(java.time.format.DateTimeFormatter.ofPattern("M月d日 HH:mm"))
            }
            val lead = when (reason) {
                Reason.Download -> "云端那份 $whenText 由 $who 上传"
                Reason.Conflict -> "云端那份 $whenText 由 $who 上传，和上次同步时不一样了"
                Reason.FirstSetup -> "云端那份 $whenText 由 $who 上传"
            }
            return "$lead，$base。\n选一份继续，或先合并。"
        }
}
