package com.luolit.app.feature.checkin

import com.luolit.app.model.CheckinUiState as RawCheckinUiState

/**
 * 查寝页的纯逻辑：把 `data` 层的接口字段翻成「现在能不能签、为什么不能」。
 *
 * **全是纯函数**，所以能在 JVM 单测里跑。这个页面最容易骗人的地方是把
 * 「不能签」笼统说成一句「暂不可签到」——用户看不出是该等时间、该去扫码，
 * 还是本来就什么都不用做（请假 / 非考勤日 / 已正常归宿）。
 * 那六种情况下一步动作完全不同，所以必须逐条分开。
 */
object CheckinMapper {

    /**
     * 「签到方式」由 `cqfs` 决定：1 = 扫码，2（或空）= 定位。
     *
     * 空值按定位算：接口没给的时候，定位是更常见的那个，而且真去签时
     * `CheckinController` 还会再核对一次 `canSign`，不会误签。
     */
    fun modeOf(cqfs: String): SignMode = when (cqfs.trim()) {
        "1" -> SignMode.QrCode
        "", "2" -> SignMode.Location
        else -> SignMode.Unknown
    }

    fun of(raw: RawCheckinUiState): CheckinUiState = CheckinUiState(
        bound = raw.bound,
        busy = raw.busy,
        locating = raw.locating,
        signing = raw.signing,
        loaded = raw.loaded,
        signed = raw.hasQd || raw.isZcgs,
        signedAt = raw.qdsj,
        statusText = raw.statusText.ifBlank { statusTextOf(raw) },
        statusDetail = statusDetailOf(raw),
        canSign = raw.canSign,
        mode = modeOf(raw.cqfs),
        nearestName = raw.nearestName,
        distanceMeters = raw.distanceMeters,
        allowMeters = raw.allowMeters,
        inRange = raw.inRange,
        accuracyMeters = raw.accuracyMeters,
        at = raw.at,
        message = raw.message,
        messageErr = raw.messageErr,
        error = raw.error,
    )

    /**
     * 状态徽标。
     *
     * 顺序不能换，且必须与 `XsfwService.statusBadge()` 一致 —— 那边是接口口径，
     * 这边是界面兜底（`RawCheckinUiState.statusText` 为空时才走到这里，
     * 比如冷启动只读磁盘缓存那一帧）。
     */
    fun statusTextOf(raw: RawCheckinUiState): String = when {
        raw.hasQd -> "已签到"
        raw.isZcgs -> "已正常归宿"
        raw.isWg -> "已记晚归"
        raw.isQj -> "离校请假"
        !raw.loaded -> "还没读到状态"
        !raw.isCqmd -> "不在名单"
        !raw.inDate -> "非考勤日"
        !raw.inTime -> "未到时段"
        raw.canSign -> "可立即签到"
        else -> "当前不可签到"
    }

    /**
     * 一句话说清「为什么是这个状态」。
     *
     * 之所以要这么一个函数而不是直接用 `message`：`message` 是**上一次操作的
     * 回执**（签到成功、距离不够），会一直留着；这一句说的是**当下的客观状态**。
     * 两者混用会出现「签到成功」下面还写着「未到时段」这种自相矛盾的画面。
     */
    fun statusDetailOf(raw: RawCheckinUiState): String = when {
        raw.hasQd -> if (raw.qdsj.isNotBlank()) "今天 ${raw.qdsj} 签到成功" else "今天已完成签到"
        raw.isZcgs -> "系统已登记正常归宿，不用再签"
        raw.isWg -> "系统已记晚归，不用再签"
        raw.isQj -> "你在离校请假状态，今天不用签"
        !raw.loaded -> "下拉刷新读一次今日查寝状态"
        !raw.isCqmd -> "今日不在查寝名单内，不用签"
        !raw.inDate -> "今天不是考勤日"
        modeOf(raw.cqfs) == SignMode.QrCode -> "这学期用的是扫码签到，要到现场用官方页扫"
        modeOf(raw.cqfs) == SignMode.Unknown -> "查寝方式不是定位签到，只能走官方页"
        !raw.inTime -> "还没到签到时段，到点后这里会亮起来"
        raw.canSign -> "在签到时段内，核对下面的位置后点签到"
        else -> "当前不在可签到状态"
    }

    /**
     * 签到按钮上的字。
     *
     * 六种状态六种说法。都写「签到」的话，用户会以为点了没反应 ——
     * 实际上有四种情况点了**本来就不该有反应**。
     */
    fun buttonLabelOf(state: CheckinUiState): String = when {
        state.signing -> "正在签到…"
        state.busy -> "正在读取状态…"
        state.signed -> "今天已签到"
        state.mode == SignMode.QrCode -> "打开官方查寝页扫码"
        state.mode == SignMode.Unknown -> "打开官方查寝页"
        !state.canSign -> state.statusText.ifBlank { "暂不可签到" }
        state.inRange == false -> "不在签到范围内"
        state.inRange == null -> "先获取当前位置"
        else -> "一键签到"
    }

    /**
     * 按钮能不能点。
     *
     * 「已签到」不能点（点第二遍没意义）；「打开官方页」始终能点（那是兜底入口）；
     * 定位签到要求绑定 + 时段内 + 在范围内。
     */
    fun buttonEnabledOf(state: CheckinUiState): Boolean = when {
        state.signing || state.busy -> false
        state.signed -> false
        state.mode == SignMode.QrCode || state.mode == SignMode.Unknown -> true
        !state.bound -> false
        else -> state.canSubmit
    }

    /** 按钮到底是「应用内签」还是「打开官方页」。 */
    fun buttonOpensOfficial(state: CheckinUiState): Boolean =
        state.mode == SignMode.QrCode || state.mode == SignMode.Unknown

    /**
     * 页面底部的说明。
     *
     * 只在**用户还能做点什么**的时候写。已经签完了还劝「去签到」是噪音，
     * 而且会让人怀疑是不是没签上。
     */
    fun footerOf(state: CheckinUiState): String? = when {
        !state.bound -> "查寝用的是校园卡那份登录，先在设置里绑定统一身份。"
        state.signed -> null
        state.mode == SignMode.QrCode -> "扫码签到必须到现场扫，应用里代不了。"
        state.inRange == false -> {
            val allow = state.allowMeters
            if (allow != null) "签到点允许范围是 $allow 米，走到范围内再试。" else null
        }

        state.accuracyMeters != null && state.accuracyMeters > 50 -> {
            "定位精度 ${state.accuracyMeters} 米，偏大；到窗边或室外再试会更准。"
        }

        else -> null
    }
}