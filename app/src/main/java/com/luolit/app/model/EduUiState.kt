package com.luolit.app.model

import com.luolit.app.core.model.Snapshot

/**
 * 应用登录阶段。
 *
 * **界面上已经不再按它分页**（Mochi 界面永远进主框架，未登录时各页显示自己的空态），
 * 它现在只决定内部行为：要不要重读、刷新算不算成功、导入后能不能放行到只读。
 */
enum class Phase {
    Boot,
    NeedLogin,
    Loading,
    Ready,
    Failed,
}

/** 刷新指示器的瞬时反馈：空闲 / 成功 / 需要说明的失败或提示。 */
enum class RefreshMark {
    None,

    /** 刷新成功。 */
    Ok,

    /**
     * 一句**中性**说明，不是故障：典型场景是「没有任何登录态」。
     *
     * 与 [Warn] 分开的理由很直接：主动退出登录之后下拉刷新，用户没做错任何事，
     * 弹一个黄三角等于告诉他「出问题了」。这里只把事实摊开（未登录），
     * 不报警、不兜底、不拿云端旧数据覆盖本地。
     */
    Notice,

    /** 需要提醒的故障：登录态被服务端判失效、或网络失败。 */
    Warn,

    /**
     * 只成功了一半：有账户刷回来了，也有「本该登录」的账户没刷成。
     *
     * 单独一档是因为 [Ok] 和 [Warn] 都会说谎：报 [Ok] 会让用户以为余额也是新的，
     * 报 [Warn] 又把他刚刷到的课表说成失败。真机上最常见的就是这一档 ——
     * 教务还活着、统一身份已经过期，首页课表是新的、余额还停在三天前。
     */
    Partial,
}

/**
 * 教务数据块的状态：登录阶段、快照、刷新反馈、只读态。
 *
 * 快照与刷新流程是所有其他块（校园卡、考试、查寝、网盘兜底）的**底座**：
 * 它们读它写下的会话与数据，但都不改这份状态。
 */
data class EduUiState(
    val phase: Phase = Phase.Boot,
    val snapshot: Snapshot? = null,
    val error: String? = null,
    val refreshing: Boolean = false,
    /** 下拉刷新胶囊上的成功/提示/失败标记。 */
    val refreshMark: RefreshMark = RefreshMark.None,
    /** Warn 时显示给用户的原因（展开 3s、收起后黄三角再留 5s）。 */
    val refreshReason: String? = null,
    /**
     * 登录态已失效，但本地还有缓存：**照常显示数据，只是不能改、不能刷新**。
     *
     * 只有「确实有东西可看」时才进这个状态；一份缓存都没有时仍然只能去登录。
     */
    val readOnly: Boolean = false,
    /**
     * 只读的原因是不是「登录态被教务判失效」。
     *
     * [readOnly] 只说明「现在没有可用登录态」，但这句话有两种来源：一是教务返回未登录
     * （该说「登录态已失效」），二是用户自己点了「退出登录」（该说「未登录 · 正在浏览缓存」）。
     * 两者都进只读，但文案不能一样 —— 主动退出的人看到「已失效」会以为出了故障。
     */
    val everExpired: Boolean = false,
    /** 上一次成功同步的时刻（教务或任一账户刷到数据都算）。 */
    val lastSyncAt: Long = 0L,
    /** 课表页当前显示的周（下标，0 = 第一周）。 */
    val weekIndex: Int = 0,
)
