package com.luolit.app.data.settings

import com.luolit.app.data.AppEvents
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.model.NotifyUiState
import com.luolit.app.notify.AppNotifier
import com.luolit.app.notify.BackgroundHealth
import com.luolit.app.notify.CheckinReminderScheduler
import com.luolit.app.notify.ClassReminderScheduler
import com.luolit.app.notify.KeepAliveProbeJob
import com.luolit.app.notify.KeepAliveScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 提醒开关（课前 / 低电费 / 晚间查寝）、统一身份保活探针，以及这些功能赖以生效的系统权限状态。
 *
 * **为什么开个开关要碰这么多系统组件**：安卓上「我开了提醒」和「提醒真的会响」是两件事。
 * 通知权限被拒、应用在电池优化名单里、精确闹钟被限制，任何一条都会让定时任务静默失效。
 * 所以这里每次改完开关都重新读一遍 [BackgroundHealth]，让设置页能立刻显示「还差哪一步」。
 *
 * **探针的越界处**：`runProbe` 可能换回新的统一身份会话，校园卡与电费得重读磁盘。那两块
 * 不归这里管，所以只调 [onProbeFinished]，由容器接上 `card.reload()` / `power.reload()`。
 * 与 `DavController.onImported` 同一套做法：回调是可变的，因为容器先于 ViewModel 创建。
 */
class NotifyController(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
) {

    private val _ui = MutableStateFlow(read())
    val ui: StateFlow<NotifyUiState> = _ui.asStateFlow()

    /** 探针跑完（可能换回了新会话）：外壳去重读校园卡与电费。 */
    var onProbeFinished: () -> Unit = {}

    private fun read(probeBusy: Boolean = false): NotifyUiState {
        // 系统查询偶尔会抛（个别 ROM 的 PowerManager 空实现），坏一台机器不该让设置页白屏
        val health = runCatching { BackgroundHealth.check(store.appContext) }
            .getOrDefault(BackgroundHealth.Snapshot())
        return NotifyUiState(
            classReminderOn = store.preference.classReminderOn,
            powerLowAlertOn = store.preference.powerLowAlertOn,
            checkinReminderOn = store.preference.checkinReminderOn,
            keepAliveOn = store.preference.keepAliveOn,
            keepAliveLastAt = store.preference.keepAliveLastAt,
            keepAliveLastSummary = store.preference.keepAliveLastSummary,
            notificationsAllowed = health.notificationsAllowed,
            ignoringBatteryOptimizations = health.ignoringBatteryOptimizations,
            exactAlarmAllowed = health.exactAlarmAllowed,
            keepAliveScheduled = health.keepAliveScheduled,
            watchdogScheduled = health.watchdogScheduled,
            probeBusy = probeBusy,
        )
    }

    /** 重新对一遍系统权限与定时任务（从系统设置页返回时调）。 */
    fun refreshHealth() {
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        _ui.update { read(probeBusy = it.probeBusy) }
    }

    fun setClassReminder(on: Boolean) {
        store.preference.classReminderOn = on
        if (on) runCatching { AppNotifier.ensureChannels(store.appContext) }
        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
        _ui.update { read(probeBusy = it.probeBusy) }
        events.toast(
            if (on) {
                if (AppNotifier.canPostNotifications(store.appContext)) {
                    "已开启课前 15 分钟提醒"
                } else {
                    "已开启课前提醒，请授予通知权限"
                }
            } else {
                "已关闭课前提醒"
            },
        )
    }

    fun setPowerLowAlert(on: Boolean) {
        store.preference.powerLowAlertOn = on
        if (on) runCatching { AppNotifier.ensureChannels(store.appContext) }
        _ui.update { read(probeBusy = it.probeBusy) }
        events.toast(
            if (on) {
                if (AppNotifier.canPostNotifications(store.appContext)) {
                    "已开启低于 10 度电费提醒"
                } else {
                    "已开启电费提醒，请授予通知权限"
                }
            } else {
                "已关闭低电费提醒"
            },
        )
    }

    fun setCheckinReminder(on: Boolean) {
        store.preference.checkinReminderOn = on
        if (on) runCatching { AppNotifier.ensureChannels(store.appContext) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        _ui.update { read(probeBusy = it.probeBusy) }
        events.toast(
            if (on) {
                if (AppNotifier.canPostNotifications(store.appContext)) {
                    "已开启晚间 20:35 查寝提醒"
                } else {
                    "已开启查寝提醒，请授予通知权限"
                }
            } else {
                "已关闭晚间查寝提醒"
            },
        )
    }

    fun setKeepAlive(on: Boolean) {
        store.preference.keepAliveOn = on
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        _ui.update { read(probeBusy = it.probeBusy) }
        events.toast(if (on) "已开启统一身份后台保活探针（每 15 分钟）" else "已关闭统一身份后台保活探针")
    }

    /**
     * 手动跑一次探针。
     *
     * 跑一次要串三个域（校园卡 / 电费 / 学工），最长 18 秒，所以必须挡重复点击；
     * 期间用户可能退出登录，因此跑完先比代际，不匹配就整段丢弃 —— 否则会把上一个账号
     * 的会话结论写进这个账号的状态。
     */
    fun runProbeNow() {
        if (_ui.value.probeBusy) return
        val gen = gate.current()
        _ui.update { it.copy(probeBusy = true) }
        scope.launch {
            val result = runCatching {
                KeepAliveProbeJob.runProbe(store.appContext, store, source = "manual")
            }
            if (!gate.isCurrent(gen)) return@launch
            onProbeFinished()
            val summary = result.getOrNull()?.summary
            _ui.update { read(probeBusy = false) }
            events.toast(if (summary != null) "探针完成：$summary" else "探针执行失败")
        }
    }
}
