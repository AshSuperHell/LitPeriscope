package com.luolit.app.data.settings

import android.content.Intent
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

    /** 提醒或保活开关变化后通知外部按开关自动上传 WebDAV。 */
    var onChanged: () -> Unit = {}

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

    /** 导入同步包后重读提醒开关并同步全部系统调度器。 */
    fun reload() {
        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        _ui.update { read(probeBusy = it.probeBusy) }
    }

    /** 重新对一遍系统权限与定时任务（从系统设置页返回时调）。 */
    fun refreshHealth() {
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        _ui.update { read(probeBusy = it.probeBusy) }
    }

    /* ---------------- 系统设置快捷入口 ---------------- */

    /**
     * 跳到系统的通知 / 电池优化 / 精确闹钟页。
     *
     * 这三条以前只有诊断没有出口：页脚准确写着「还差通知权限」，而跳转的 Intent
     * 工厂写好了却零调用 —— 用户被诊断出问题，却拿不到修的办法（`docs/DEFECTS.md` D16）。
     *
     * 用 Application context 启动必须带 `NEW_TASK`。启动失败（个别 ROM 裁掉了这个
     * Activity）要用 toast 说出来，**不能静默** —— 静默失败正是这一条缺陷原本的形态。
     */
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

    /**
     * 打开厂商的「后台耗电管理」/ 系统的无限制后台运行入口。
     *
     * 国产 ROM 的这道限制读不出来（需要系统签名权限），所以无法判断是否已放行；
     * 跳转后给一句提示，告诉用户在列表里找到本应用选「允许后台耗电」。
     */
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
            if (!gate.isCurrent(gen)) {
                // 账号已经换了：结论丢弃，但「正在检查…」必须收回来，
                // 否则 refreshHealth() 会一直保留 probeBusy，按钮再也点不动。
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
