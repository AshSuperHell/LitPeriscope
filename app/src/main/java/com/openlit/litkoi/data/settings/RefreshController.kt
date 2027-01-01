package com.openlit.litkoi.data.settings

import com.openlit.litkoi.data.AppEvents
import com.openlit.litkoi.data.Store
import com.openlit.litkoi.model.RefreshUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

//唯一事实来源是偏好这里不缓存一份自己的状态，读写都直接落到 PreferenceStore：调度器在后台线程每 60 秒读一次偏好判定到期，界面改完也写同一处。
//如果各自持一份内存副本，就会出现「设置页显示改了、调度器还在用旧值」，正是本项目反复踩的那个坑（两套 loginRequest 计数器、两套自动重登开关）。
class RefreshController(
    private val store: Store,
    private val events: AppEvents,
) {

    private val _ui = MutableStateFlow(read())
    val ui: StateFlow<RefreshUiState> = _ui.asStateFlow()

    var onChanged: () -> Unit = {}

    private fun read(): RefreshUiState = RefreshUiState(
        eduOn = store.preference.autoEduRefreshOn,
        eduMinutes = store.preference.autoEduRefreshMinutes,
        cardOn = store.preference.autoCardRefreshOn,
        cardMinutes = store.preference.autoCardRefreshMinutes,
    )

    fun refresh() {
        _ui.update { read() }
    }

    fun setEduOn(on: Boolean) {
        store.preference.autoEduRefreshOn = on
        store.preference.prefAt = System.currentTimeMillis()
        //刚打开时把「上次刷新时刻」推到当前：否则会因为距上次已过一小时而立刻刷一次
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
        //改间隔等于重新计时，不然「改成 2 小时」之后可能立刻就刷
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