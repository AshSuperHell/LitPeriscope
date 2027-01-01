package com.openlit.litkoi.feature.attendance

import com.openlit.litkoi.model.AttendanceTaskUiState
import com.openlit.litkoi.model.AttendanceUiState as RawAttendanceUiState

object AttendanceMapper {

    fun of(raw: RawAttendanceUiState): AttendanceUiState {
        val tasks = raw.tasks.map { task ->
            val native = task.nativeLocationOnly
            val opensOfficial = !native
            val canSubmit = raw.bound && task.canSign && native &&
                (task.inRange == true || (task.allowOutOfRange && task.inRange == false))
            AttendanceTaskUi(
                rwbh = task.rwbh,
                title = task.title.ifBlank { "签到任务" },
                timeRange = timeRangeOf(task),
                methodLabel = task.qdfsLabel.ifBlank { methodLabelOf(task) },
                statusText = statusTextOf(task),
                statusDetail = statusDetailOf(task),
                signed = task.signed,
                signedAt = task.signedAt,
                signedPlace = task.signedPlace,
                canSign = task.canSign,
                nativeLocationOnly = native,
                needsLocation = task.needsLocation,
                allowOutOfRange = task.allowOutOfRange,
                nearestName = task.nearestName,
                distanceMeters = task.distanceMeters,
                allowMeters = task.allowMeters,
                inRange = task.inRange,
                accuracyMeters = raw.accuracyMeters,
                buttonLabel = buttonLabelOf(task, raw, opensOfficial),
                buttonEnabled = buttonEnabledOf(task, raw, opensOfficial),
                buttonOpensOfficial = opensOfficial,
                footer = footerOf(task, raw, native),
            )
        }
        return AttendanceUiState(
            bound = raw.bound,
            busy = raw.busy,
            locating = raw.locating,
            signingTask = raw.signingTask,
            loaded = raw.loaded,
            tasks = tasks,
            message = raw.message,
            messageErr = raw.messageErr,
            error = raw.error,
        )
    }

    fun timeRangeOf(task: AttendanceTaskUiState): String {
        val loop = task.qdpl == "2"
        if (loop) {
            if (task.startTime.isBlank() && task.endTime.isBlank()) return "今日"
            return listOf(task.startTime, task.endTime).filter { it.isNotBlank() }.joinToString(" - ")
        }
        val start = listOf(task.startDate, task.startTime).filter { it.isNotBlank() }.joinToString(" ")
        val end = listOf(task.endDate, task.endTime).filter { it.isNotBlank() }.joinToString(" ")
        return when {
            start.isBlank() && end.isBlank() -> "今日"
            end.isBlank() -> start
            else -> "$start - $end"
        }
    }

    fun methodLabelOf(task: AttendanceTaskUiState): String = when {
        task.qdfs.contains('2') || task.qdfs.contains('3') -> "扫码签到"
        task.qdfs.contains('4') -> "拍照签到"
        task.qdfs.contains('1') -> "定位签到"
        else -> "签到"
    }

    fun statusTextOf(task: AttendanceTaskUiState): String = when {
        task.finished -> "任务已结束"
        task.blockedByLeave -> "已请假"
        task.signed -> "已签到"
        !task.todayNeeded -> "今日无需签到"
        !task.inWindow -> "未到时段"
        task.canSign -> "待签到"
        else -> "当前不可签到"
    }

    fun statusDetailOf(task: AttendanceTaskUiState): String = when {
        task.finished -> "任务已结束"
        task.blockedByLeave -> "今日已请假，不用签"
        task.signed -> when {
            task.signedAt.isNotBlank() && task.signedPlace.isNotBlank() -> "今日 ${task.signedAt} 在 ${task.signedPlace} 签到"
            task.signedAt.isNotBlank() -> "今日 ${task.signedAt} 已签到"
            else -> "今日已完成签到"
        }
        !task.todayNeeded -> "今天无需签到"
        !task.inWindow -> "当前不在签到时段内"
        !task.nativeLocationOnly -> when {
            task.needsAdditional && !task.needsScan && !task.needsPhoto -> "需要在官方页填写附加信息后签到"
            task.needsScan && task.needsPhoto -> "需要扫码并拍照，只能走官方页"
            task.needsScan -> "需要扫码签到，只能走官方页"
            task.needsPhoto -> "需要拍照签到，只能走官方页"
            else -> "当前签到方式只能在官方页完成"
        }
        task.inRange == null -> "先获取当前位置，再核对签到点距离"
        task.inRange == true -> "在签到范围内，核对位置后即可一键签到"
        task.allowOutOfRange -> "当前在签到范围外，该任务允许范围外签到"
        else -> "当前在签到范围外，走到范围内再试"
    }

    private fun buttonLabelOf(
        task: AttendanceTaskUiState,
        raw: RawAttendanceUiState,
        opensOfficial: Boolean,
    ): String = when {
        raw.signingTask == task.rwbh -> "正在签到…"
        raw.busy -> "正在读取状态…"
        task.signed -> "今天已签到"
        task.finished -> "任务已结束"
        task.blockedByLeave -> "今日已请假"
        !task.todayNeeded -> "今日无需签到"
        opensOfficial -> "打开官方签到页"
        !task.canSign -> statusTextOf(task)
        task.inRange == null -> "先获取当前位置"
        task.inRange == false && !task.allowOutOfRange -> "不在签到范围内"
        else -> "一键签到"
    }

    private fun buttonEnabledOf(
        task: AttendanceTaskUiState,
        raw: RawAttendanceUiState,
        opensOfficial: Boolean,
    ): Boolean = when {
        raw.signingTask != null || raw.busy || raw.locating -> false
        task.signed || task.finished || task.blockedByLeave || !task.todayNeeded -> false
        opensOfficial -> true
        !raw.bound -> false
        else -> task.canSign && (task.inRange == true || (task.allowOutOfRange && task.inRange == false))
    }

    private fun footerOf(
        task: AttendanceTaskUiState,
        raw: RawAttendanceUiState,
        native: Boolean,
    ): String? = when {
        !raw.bound -> "签到与查寝用的是校园卡那份登录，先在设置里绑定统一身份。"
        task.signed || task.finished || task.blockedByLeave || !task.todayNeeded -> null
        !native -> "非定位签到需要到官方页完成。"
        task.inRange == false && !task.allowOutOfRange -> {
            val allow = task.allowMeters
            if (allow != null) "签到点允许范围是 $allow 米，走到范围内再试。" else "当前不在签到范围内。"
        }
        raw.accuracyMeters != null && raw.accuracyMeters > 50 -> {
            "定位精度 ${raw.accuracyMeters} 米，偏大；到窗边或室外再试会更准。"
        }
        else -> null
    }

    fun summaryOf(state: AttendanceUiState): String? {
        if (!state.bound || !state.loaded) return null
        if (state.tasks.isEmpty()) return "今日无任务"
        if (state.tasks.any { it.canSign }) return "待签到"
        val signed = state.tasks.count { it.signed }
        if (signed > 0 && signed == state.tasks.size) return "已签到"
        if (signed > 0) return "部分已签"
        return state.tasks.first().statusText.takeIf { it.isNotBlank() }
    }
}
