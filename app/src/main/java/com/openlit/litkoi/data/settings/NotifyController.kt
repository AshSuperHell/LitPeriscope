package com.openlit.litkoi.data.settings

import android.content.Intent
import com.openlit.litkoi.data.AppEvents
import com.openlit.litkoi.data.SessionGate
import com.openlit.litkoi.data.Store
import com.openlit.litkoi.model.NotifyUiState
import com.openlit.litkoi.notify.AppNotifier
import com.openlit.litkoi.notify.BackgroundHealth
import com.openlit.litkoi.notify.CheckinReminderScheduler
import com.openlit.litkoi.notify.ClassReminderScheduler
import com.openlit.litkoi.notify.KeepAliveProbeJob
import com.openlit.litkoi.notify.KeepAliveScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

//通知权限被拒、应用在电池优化名单里、精确闹钟被限制，任何一条都会让定时任务静默失效。
class NotifyController(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
) {

    private val _ui = MutableStateFlow(read())
    val ui: StateFlow<NotifyUiState> = _ui.asStateFlow()

    var onProbeFinished: () -> Unit = {}

    var onChanged: () -> Unit = {}

    private fun read(probeBusy: Boolean = false): NotifyUiState {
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

    fun reload() {
        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        _ui.update { read(probeBusy = it.probeBusy) }
    }

    fun refreshHealth() {
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        _ui.update { read(probeBusy = it.probeBusy) }
    }


    //用 Application context 启动必须带 NEW_TASK。
    //启动失败（个别 ROM 裁掉了这个 Activity）要用 toast 说出来，不能静默，静默失败正是这一条缺陷原本的形态。
    private fun startSystem(intent: Intent): Boolean =
        runCatching {
            store.appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess

    private fun openSystem(intent: Intent, what: String) {
        if (!startSystem(intent)) events.toast("这台设备打不开${what}设置页，请到系统设置里手动改")
    }

    fun openNotificationSettings() =
        openSystem(BackgroundHealth.notificationSettingsIntent(store.appContext), "通知")

    fun openBatterySettings() =
        openSystem(BackgroundHealth.ignoreBatteryOptimizationIntent(store.appContext), "电池优化")

    fun openExactAlarmSettings() =
        openSystem(BackgroundHealth.exactAlarmSettingsIntent(store.appContext), "精确闹钟")

    //国产 ROM 的这道限制读不出来（需要系统签名权限），所以无法判断是否已放行； 跳转后给一句提示，告诉用户在列表里找到本应用选「允许后台耗电」。
    fun openBackgroundPowerSettings() {
        val intents = BackgroundHealth.backgroundPowerSettingsIntents(store.appContext)
        for ((index, intent) in intents.withIndex()) {
            if (startSystem(intent)) {
                if (index == 0) events.toast("请在「后台耗电管理」里把本应用设为允许后台耗电")
                return
            }
        }
        events.toast("这台设备打不开后台耗电管理设置页，请到系统设置里手动改")
    }

    fun setClassReminder(on: Boolean) {
        store.preference.classReminderOn = on
        store.preference.prefAt = System.currentTimeMillis()
        if (on) runCatching { AppNotifier.ensureChannels(store.appContext) }
        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
        _ui.update { read(probeBusy = it.probeBusy) }
        onChanged()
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
        store.preference.prefAt = System.currentTimeMillis()
        if (on) runCatching { AppNotifier.ensureChannels(store.appContext) }
        _ui.update { read(probeBusy = it.probeBusy) }
        onChanged()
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
        store.preference.prefAt = System.currentTimeMillis()
        if (on) runCatching { AppNotifier.ensureChannels(store.appContext) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        _ui.update { read(probeBusy = it.probeBusy) }
        onChanged()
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
        store.preference.prefAt = System.currentTimeMillis()
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        _ui.update { read(probeBusy = it.probeBusy) }
        onChanged()
        events.toast(if (on) "已开启后台保活探针（每 15 分钟）" else "已关闭后台保活探针")
    }

    //跑一次要串三个域（校园卡 / 电费 / 学工），最长 18 秒，所以必须挡重复点击； 期间用户可能退出登录，因此跑完先比代际，不匹配就整段丢弃，否则会把上一个账号的会话结论写进这个账号的状态。
    fun runProbeNow() {
        if (_ui.value.probeBusy) return
        val gen = gate.current()
        _ui.update { it.copy(probeBusy = true) }
        scope.launch {
            val result = runCatching {
                KeepAliveProbeJob.runProbe(store.appContext, store, source = "manual")
            }
            if (!gate.isCurrent(gen)) {
                //账号已经换了：结论丢弃，但「正在检查…」必须收回来
                //否则 refreshHealth() 会一直保留 probeBusy，按钮再也点不动。
                _ui.update { it.copy(probeBusy = false) }
                return@launch
            }
            onProbeFinished()
            val summary = result.getOrNull()?.summary
            _ui.update { read(probeBusy = false) }
            events.toast(if (summary != null) "探针完成：$summary" else "探针执行失败")
        }
    }
}
