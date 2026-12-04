package com.luolit.app.ui

import com.luolit.app.data.Store
import com.luolit.app.notify.KeepAliveScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 教务与统一身份定时刷新调度器（仅在 App 进程存活时执行）。
 */
internal class AutoRefreshScheduler(
    private val store: Store,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<UiState>,
    private val onTouchPrefs: () -> Unit,
    private val onRefreshEdu: () -> Unit,
    private val onRefreshCard: () -> Unit,
    private val onRefreshPower: () -> Unit,
    /**
     * 教务「会话失效了还能不能自己登回来」。
     *
     * 由外面传进来而不是在这里读 `secrets.has(...)`：这个判定要包含用户新加的
     * 自动重登开关，散在四个地方各写一份的话，开关迟早只在一处生效。
     */
    private val canAutoLoginEdu: () -> Boolean,
) {

    fun start() {
        scope.launch {
            delay(5_000)
            while (true) {
                checkDue()
                delay(60_000)
            }
        }
    }

    fun setEnabled(target: String, on: Boolean) {
        val now = System.currentTimeMillis()
        if (target == "card") {
            store.preference.autoCardRefreshOn = on
            if (on) store.preference.autoCardRefreshAt = now
            state.update {
                it.copy(cardRefresh = it.cardRefresh.copy(enabled = on, at = if (on) now else it.cardRefresh.at))
            }
        } else {
            store.preference.autoEduRefreshOn = on
            if (on) store.preference.autoEduRefreshAt = now
            state.update {
                it.copy(eduRefresh = it.eduRefresh.copy(enabled = on, at = if (on) now else it.eduRefresh.at))
            }
        }
        onTouchPrefs()
    }

    fun setMinutes(target: String, minutes: Int) {
        val value = minutes.coerceIn(15, 1440)
        val now = System.currentTimeMillis()
        if (target == "card") {
            store.preference.autoCardRefreshMinutes = value
            store.preference.autoCardRefreshAt = now
            state.update { it.copy(cardRefresh = it.cardRefresh.copy(minutes = value, at = now)) }
        } else {
            store.preference.autoEduRefreshMinutes = value
            store.preference.autoEduRefreshAt = now
            state.update { it.copy(eduRefresh = it.eduRefresh.copy(minutes = value, at = now)) }
        }
        onTouchPrefs()
    }

    private fun checkDue() {
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        val now = System.currentTimeMillis()
        val edu = state.value.eduRefresh
        if (edu.due(now)) {
            store.preference.autoEduRefreshAt = now
            state.update { it.copy(eduRefresh = it.eduRefresh.copy(at = now)) }
            val canEdu = store.session.cookie.isNotBlank() || canAutoLoginEdu()
            if (canEdu) onRefreshEdu()
        }
        val card = state.value.cardRefresh
        if (card.due(now)) {
            store.preference.autoCardRefreshAt = now
            state.update { it.copy(cardRefresh = it.cardRefresh.copy(at = now)) }
            if (store.session.cardBound) onRefreshCard()
            if (store.session.zhydBound || store.session.cardEverBound) onRefreshPower()
        }
    }
}
