package com.luolit.app.ui

import com.luolit.app.data.SecretStore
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
            store.autoCardRefreshOn = on
            if (on) store.autoCardRefreshAt = now
            state.update {
                it.copy(cardRefresh = it.cardRefresh.copy(enabled = on, at = if (on) now else it.cardRefresh.at))
            }
        } else {
            store.autoEduRefreshOn = on
            if (on) store.autoEduRefreshAt = now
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
            store.autoCardRefreshMinutes = value
            store.autoCardRefreshAt = now
            state.update { it.copy(cardRefresh = it.cardRefresh.copy(minutes = value, at = now)) }
        } else {
            store.autoEduRefreshMinutes = value
            store.autoEduRefreshAt = now
            state.update { it.copy(eduRefresh = it.eduRefresh.copy(minutes = value, at = now)) }
        }
        onTouchPrefs()
    }

    private fun checkDue() {
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        val now = System.currentTimeMillis()
        val edu = state.value.eduRefresh
        if (edu.due(now)) {
            store.autoEduRefreshAt = now
            state.update { it.copy(eduRefresh = it.eduRefresh.copy(at = now)) }
            val canEdu = store.cookie.isNotBlank() ||
                (store.sessionExpired && store.secrets.has(SecretStore.Scope.Edu))
            if (canEdu) onRefreshEdu()
        }
        val card = state.value.cardRefresh
        if (card.due(now)) {
            store.autoCardRefreshAt = now
            state.update { it.copy(cardRefresh = it.cardRefresh.copy(at = now)) }
            if (store.cardBound) onRefreshCard()
            if (store.zhydBound || store.cardEverBound) onRefreshPower()
        }
    }
}
