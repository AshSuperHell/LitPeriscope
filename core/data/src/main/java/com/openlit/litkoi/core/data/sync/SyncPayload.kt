package com.openlit.litkoi.core.data.sync

import com.openlit.litkoi.core.data.campus.PowerSample
import com.openlit.litkoi.core.data.campus.ZhydService
import com.openlit.litkoi.core.model.Exam
import kotlinx.serialization.Serializable


@Serializable
data class SyncCard(
    val balance: String = "",
    val name: String = "",
    val cardNo: String = "",
    val department: String = "",
    val validUntil: String = "",
    val at: Long = 0L,
)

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

@Serializable
data class SyncCheckin(
    val lastDate: String = "",
    val lastStatus: String = "",
    val lastAt: Long = 0L,
) {
    val isEmpty: Boolean
        get() = lastDate.isBlank() && lastStatus.isBlank() && lastAt <= 0L
}

@Serializable
data class SyncPrefs(
    val themeMode: String = "",
    val overviewOrder: String = "",
    val overviewHidden: String = "",
    //显式标记本包携带了 overviewHidden（即使为空串「全部显示」），避免旧包缺字段覆盖本机。
    val hasOverviewHidden: Boolean = false,
    val navHidden: String = "",
    //显式标记本包携带了 navHidden（即使为空串「全部显示」），避免旧包缺字段覆盖本机。
    val hasNavHidden: Boolean = false,
    val nameMode: String = "",
    val nickname: String = "",
    //显式标记本包携带了 nickname（即使被清空），避免旧包缺字段覆盖本机。
    val hasNickname: Boolean = false,
    val dynamicColor: String = "",
    val themeSeed: Long = 0L,
    val glassEffect: String = "",
    val classReminderOn: String = "",
    val powerLowAlertOn: String = "",
    val checkinReminderOn: String = "",
    val keepAliveOn: String = "",
    val autoEduRefreshOn: String = "",
    val autoEduRefreshMinutes: Int = 0,
    val autoCardRefreshOn: String = "",
    val autoCardRefreshMinutes: Int = 0,
) {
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

object SyncMerge {

    fun samePrefs(local: SyncPrefs, remote: SyncPrefs): Boolean =
        local.valuesOnly() == remote.valuesOnly()

    private fun SyncPrefs.valuesOnly(): SyncPrefs =
        copy(hasOverviewHidden = false, hasNickname = false, hasNavHidden = false)

    //去重有两道，缺一不可
    //同 id：同一个 id 只能是同一场考试的两个版本（一边改了时间），保留本机那份
    fun unionExams(local: List<Exam>, remote: List<Exam>): List<Exam> {
        val seenKeys = HashSet<String>()
        val seenContent = HashSet<String>()
        return (local + remote)
            .filter { exam ->
                seenKeys.add(examKey(exam)) && seenContent.add(contentKey(exam))
            }
            .sortedWith(compareBy({ it.date }, { it.startTime }))
            .map { it.copy(manual = true) }
    }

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

    fun examKey(exam: Exam): String = if (exam.id.isNotBlank()) {
        "id:${exam.id}"
    } else {
        "${exam.date}|${exam.startTime}|${exam.course}|${exam.note}"
    }
}
