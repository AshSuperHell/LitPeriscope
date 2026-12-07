package com.luolit.app.data.settings

import com.luolit.app.data.AppEvents
import com.luolit.app.data.Store
import com.luolit.app.model.RefreshUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 定时刷新的开关与间隔。
 *
 * ## 为什么单独一个 controller
 *
 * 这套逻辑原先只有 `AutoRefreshScheduler` 里的一个 60 秒循环，**没有任何界面能拨开它**：
 * 旧版由 Web 界面的 `WebBridge` 调 `TaskViewModel.setAutoRefresh`，Web 界面删除后
 * 没人补，于是 `AutoRefreshUi.enabled` 永远是默认的 `false`，两个 `if (due(now))`
 * 恒为假 —— 教务与校园卡的定时刷新整整一代版本没跑过
 * （见 `docs/DEFECTS.md` D1）。
 *
 * 把它放在这里而不是塞进 `NotifyController`：那一组讲的是「提醒 + 系统权限」，
 * 定时刷新不发通知、不需要通知权限，混进去会让「还差通知权限」那句话变成假话。
 *
 * ## 唯一事实来源是偏好
 *
 * 这里**不缓存一份自己的状态**，读写都直接落到 `PreferenceStore`：
 * 调度器在后台线程每 60 秒读一次偏好判定到期，界面改完也写同一处。
 * 如果各自持一份内存副本，就会出现「设置页显示改了、调度器还在用旧值」——
 * 正是本项目反复踩的那个坑（两套 `loginRequest` 计数器、两套自动重登开关）。
 * 界面订阅的是 [ui]，由每次写入后 [refresh] 从偏好重读，所以两边永远同源。
 */
class RefreshController(
    private val store: Store,
    private val events: AppEvents,
) {

    private val _ui = MutableStateFlow(read())
    val ui: StateFlow<RefreshUiState> = _ui.asStateFlow()

    /** 定时刷新开关或间隔变更后通知外部按开关自动上传 WebDAV。 */
    var onChanged: () -> Unit = {}

    private fun read(): RefreshUiState = RefreshUiState(
        eduOn = store.preference.autoEduRefreshOn,
        eduMinutes = store.preference.autoEduRefreshMinutes,
        cardOn = store.preference.autoCardRefreshOn,
        cardMinutes = store.preference.autoCardRefreshMinutes,
    )

    /** 从偏好重读。调度器改过偏好、或从系统设置页回来时调。 */
    fun refresh() {
        _ui.update { read() }
    }

    fun setEduOn(on: Boolean) {
        store.preference.autoEduRefreshOn = on
        store.preference.prefAt = System.currentTimeMillis()
        // 刚打开时把「上次刷新时刻」推到当前：否则会因为距上次已过一小时而立刻刷一次，
        // 用户刚拨开关就看到一次意料之外的全量请求。
        if (on) store.preference.autoEduRefreshAt = System.currentTimeMillis()
        afterChange("教务数据" to on)
        onChanged()
    }

    fun setCardOn(on: Boolean) {
        store.preference.autoCardRefreshOn = on
        store.preference.prefAt = System.currentTimeMillis()
        if (on) store.preference.autoCardRefreshAt = System.currentTimeMillis()
        afterChange("校园卡余额" to on)
        onChanged()
    }

    fun setEduMinutes(minutes: Int) {
        val value = minutes.coerceIn(15, 1440)
        store.preference.autoEduRefreshMinutes = value
        store.preference.prefAt = System.currentTimeMillis()
        // 改间隔等于重新计时，不然「改成 2 小时」之后可能立刻就刷
        store.preference.autoEduRefreshAt = System.currentTimeMillis()
        _ui.update { read() }
        onChanged()
        events.toast("教务数据每 ${RefreshUiState.label(value)}刷新一次")
    }

    fun setCardMinutes(minutes: Int) {
        val value = minutes.coerceIn(15, 1440)
        store.preference.autoCardRefreshMinutes = value
        store.preference.prefAt = System.currentTimeMillis()
        store.preference.autoCardRefreshAt = System.currentTimeMillis()
        _ui.update { read() }
        onChanged()
        events.toast("校园卡每 ${RefreshUiState.label(value)}刷新一次")
    }

    private fun afterChange(what: Pair<String, Boolean>) {
        _ui.update { read() }
        val (name, on) = what
        events.toast(if (on) "已开启${name}定时刷新" else "已关闭${name}定时刷新")
    }
}