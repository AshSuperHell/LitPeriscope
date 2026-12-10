package com.luolit.app.core.data.sync

import com.luolit.app.core.data.campus.PowerSample
import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.model.Exam
import kotlinx.serialization.Serializable

/*
 * 这个文件只剩两样东西：
 *  1. [SyncPrefs]：设置的传输格式（三个通道里「设置」那一路用它）；
 *  2. [SyncMerge]：手动考试的并集与去重口径 —— 同步与本地保存都按同一份规则去重，
 *     两边各写一份迟早会对不上（「合并说一样、本地说两条」）。
 *
 * 以前的 [SyncBundle] / [ImportPlan] 那一整套「一个文件装两样、下载完弹三选一」
 * 已经删了：现在三类数据分开存、分开判断，没有「整包导入」这回事。
 *
 * 下面几个 `SyncXxx` 是**本机存储**用的 DTO，不进同步包（校园卡、电费、澡堂、查寝
 * 都是服务端数据的缓存，换台设备登录一次就回来了）。留着是因为 `Store` 还在用。
 */

/**
 * 本地存储用的 DTO：校园卡余额与读取时间。**不进同步包**（官网能拉到）。
 */
@Serializable
data class SyncCard(
    val balance: String = "",
    val name: String = "",
    val cardNo: String = "",
    val department: String = "",
    val validUntil: String = "",
    val at: Long = 0L,
)

/** 本地存储用的 DTO：寝室电费缓存。**不进同步包**。 */
@Serializable
data class SyncPower(
    val building: String = "",
    val room: String = "",
    val kwh: String = "",
    val money: String = "",
    val subsidy: String = "",
    val subsidyMoney: String = "",
    val at: Long = 0L,
    val dailyAt: Long = 0L,
    val dailyRoom: String = "",
    val daily: List<ZhydService.DailyUsage> = emptyList(),
    val history: List<PowerSample> = emptyList(),
    val devices: List<ZhydService.PowerDevice> = emptyList(),
) {
    val isEmpty: Boolean
        get() = building.isBlank() &&
            room.isBlank() &&
            kwh.isBlank() &&
            money.isBlank() &&
            subsidy.isBlank() &&
            subsidyMoney.isBlank() &&
            daily.isEmpty() &&
            history.isEmpty() &&
            devices.isEmpty()
}

/** 本地存储用的 DTO：澡堂偏好与当前预约缓存。**不进同步包**。 */
@Serializable
data class SyncBath(
    val defaultCode: String = "",
    val lastCode: String = "",
    val activeCode: String = "",
    val activeRoom: String = "",
    val activeRoomCode: String = "",
    val activeSlot: String = "",
    val activeDate: String = "",
    val activeOrderNo: String = "",
    val lastAt: Long = 0L,
) {
    val isEmpty: Boolean
        get() = defaultCode.isBlank() &&
            lastCode.isBlank() &&
            activeCode.isBlank() &&
            activeRoom.isBlank() &&
            activeOrderNo.isBlank()
}

/** 本地存储用的 DTO：智能查寝最近记录。**不进同步包**。 */
@Serializable
data class SyncCheckin(
    val lastDate: String = "",
    val lastStatus: String = "",
    val lastAt: Long = 0L,
) {
    val isEmpty: Boolean
        get() = lastDate.isBlank() && lastStatus.isBlank() && lastAt <= 0L
}

/**
 * 同步包里的设备偏好。字段名与 [Store] 的键一致，导入时逐个写回。
 *
 * 设置**不参与合并**：逐字段拼会得到用户从没设过的组合（主题来自 A 机、字号来自 B 机）。
 * 所以云端设置与本机不同时只弹二选一，不拼。
 */
@Serializable
data class SyncPrefs(
    val themeMode: String = "",
    val overviewOrder: String = "",
    val overviewHidden: String = "",
    /** 显式标记本包携带了 [overviewHidden]（即使为空串「全部显示」），避免旧包缺字段覆盖本机。 */
    val hasOverviewHidden: Boolean = false,
    /** 底部标签栏里被关掉的页面（逗号分隔的 key）。空串 = 全部显示。 */
    val navHidden: String = "",
    /** 显式标记本包携带了 [navHidden]（即使为空串「全部显示」），避免旧包缺字段覆盖本机。 */
    val hasNavHidden: Boolean = false,
    /** 概览称呼：`real` / `nick`。空串 = 旧包没带。 */
    val nameMode: String = "",
    val nickname: String = "",
    /** 显式标记本包携带了 [nickname]（即使被清空），避免旧包缺字段覆盖本机。 */
    val hasNickname: Boolean = false,
    val dynamicColor: String = "",
    /** 主题色 ARGB；0 = 旧包没带。 */
    val themeSeed: Long = 0L,
    /** 液态玻璃开关：`on` / `off`；空串 = 旧包没带。 */
    val glassEffect: String = "",
    /** 课表视图：`week` / `day`；空串或旧版无效值（如 `Grid`）在导入时忽略。 */
    val scheduleViewMode: String = "",
    /** 提醒与保活开关：`on` / `off`；空串 = 旧包没带。 */
    val classReminderOn: String = "",
    val powerLowAlertOn: String = "",
    val checkinReminderOn: String = "",
    val keepAliveOn: String = "",
    /** 后台定时刷新开关与间隔（分钟，0 = 旧包没带）。 */
    val autoEduRefreshOn: String = "",
    val autoEduRefreshMinutes: Int = 0,
    val autoCardRefreshOn: String = "",
    val autoCardRefreshMinutes: Int = 0,
) {
    /** 有没有任何一项偏好可导入。 */
    val isEmpty: Boolean
        get() = listOf(
            themeMode,
            overviewOrder,
            overviewHidden,
            navHidden,
            nameMode,
            nickname,
            dynamicColor,
            glassEffect,
            scheduleViewMode,
            classReminderOn,
            powerLowAlertOn,
            checkinReminderOn,
            keepAliveOn,
            autoEduRefreshOn,
            autoCardRefreshOn,
        ).all { it.isBlank() } &&
            !hasOverviewHidden &&
            !hasNavHidden &&
            !hasNickname &&
            themeSeed == 0L &&
            autoEduRefreshMinutes <= 0 &&
            autoCardRefreshMinutes <= 0
}

/**
 * 手动考试的去重与比较口径。
 *
 * 这里只剩「考试」相关的纯函数，因为它们被三处共用：
 *  - 同步合并（[unionExams]）；
 *  - 本地保存（`ExamController.save` 用 [contentKey] 去重）；
 *  - 本地读取（`Store.readManualExams` 读时再兜一遍）。
 *
 * 三处各写一份判据迟早会不一致 —— 真机上就出现过「同步说只有一场、本地列表显示两条」。
 */
object SyncMerge {

    /**
     * 两份设置是不是同一份。
     *
     * 只比**值**，不比「这一项带没带」的三个布尔标记（`hasOverviewHidden` 等）：
     * 它们是序列化用的旁注 —— 本机把昵称清空后 `hasNickname=true, nickname=""`，
     * 而旧包是 `hasNickname=false, nickname=""`，两者语义完全相同。
     * 拿旁注一起比，用户清空一次昵称就会被永久判成「云端设置不一样」。
     */
    fun samePrefs(local: SyncPrefs, remote: SyncPrefs): Boolean =
        local.valuesOnly() == remote.valuesOnly()

    private fun SyncPrefs.valuesOnly(): SyncPrefs =
        copy(hasOverviewHidden = false, hasNickname = false, hasNavHidden = false)

    /**
     * 两份手动考试取并集：本机那份优先，按日期时间排好。
     *
     * 去重有两道，缺一不可：
     *  1. **同 id**：同一个 id 只能是同一场考试的两个版本（一边改了时间），保留本机那份；
     *  2. **内容完全相同**：两台设备各自敲了同一场（id 各自动生成、互不相同），
     *     那是同一场考试，不该并排显示两条。
     *
     * 第 2 道以前没有：真机上就出现过两条一模一样的 XXX（同课程、同日期、同时间），
     * 只因为 id 不同就被当成两场。按 id 去重是对的，但**内容一样时 id 不该是理由**。
     */
    fun unionExams(local: List<Exam>, remote: List<Exam>): List<Exam> {
        val seenKeys = HashSet<String>()
        val seenContent = HashSet<String>()
        return (local + remote)
            .filter { exam ->
                // 同 id 或内容完全相同，都只留第一条（本机在前）
                seenKeys.add(examKey(exam)) && seenContent.add(contentKey(exam))
            }
            .sortedWith(compareBy({ it.date }, { it.startTime }))
            .map { it.copy(manual = true) }
    }

    /**
     * 一场考试的**内容身份**：不看 id，只看用户能看见的那几项。
     *
     * 用来识别「两台设备各敲了同一场」。刻意包含 `note`（期中 / 期末 / 补考）：
     * 同一门课同一天同一时段但备注不同，确实是两场（比如正考与补考排在一起）。
     */
    fun contentKey(exam: Exam): String = listOf(
        exam.date,
        exam.startTime,
        exam.endTime,
        exam.course.trim(),
        exam.place.trim(),
        exam.seat.trim(),
        exam.term,
        exam.note,
    ).joinToString("|")

    /**
     * 一场考试的身份：能拿去重的那几个字段。
     *
     * 有 `id` 用 `id`（同一场考试改了时间也还是同一场）；没有就按内容拼 ——
     * 手敲的考试本来就没有 id。**这个口径同时给 [unionExams] 与 [contentKey] 用**。
     */
    fun examKey(exam: Exam): String = if (exam.id.isNotBlank()) {
        "id:${exam.id}"
    } else {
        "${exam.date}|${exam.startTime}|${exam.course}|${exam.note}"
    }
}
