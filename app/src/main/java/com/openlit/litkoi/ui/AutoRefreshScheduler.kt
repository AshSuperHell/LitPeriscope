package com.openlit.litkoi.ui

import com.openlit.litkoi.data.Store
import com.openlit.litkoi.data.hasCampusIdentity
import com.openlit.litkoi.notify.CheckinReminderScheduler
import com.openlit.litkoi.notify.KeepAliveScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class AutoRefreshScheduler(
    private val store: Store,
    private val scope: CoroutineScope,
    private val onRefreshEdu: () -> Unit,
    private val onRefreshCard: () -> Unit,
    private val onRefreshPower: () -> Unit,
    private val onRefreshCheckin: () -> Unit = {},
    private val canAutoLoginEdu: () -> Boolean,
    private val onTick: () -> Unit = {},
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

    //at == 0L 视为「从未刷过」，不触发：否则全新安装的第一次 tick 会拿一堆空会话去撞教务和校园卡接口。
    private fun checkDue() {
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        val now = System.currentTimeMillis()
        val prefs = store.preference

        if (prefs.autoEduRefreshOn && prefs.autoEduRefreshAt > 0L &&
            now - prefs.autoEduRefreshAt >= prefs.autoEduRefreshMinutes * 60_000L
        ) {
            prefs.autoEduRefreshAt = now
            if (store.session.cookie.isNotBlank() || canAutoLoginEdu()) onRefreshEdu()
            onTick()
        }

        if (prefs.autoCardRefreshOn && prefs.autoCardRefreshAt > 0L &&
            now - prefs.autoCardRefreshAt >= prefs.autoCardRefreshMinutes * 60_000L
        ) {
            prefs.autoCardRefreshAt = now
            if (store.session.cardBound || store.session.cardEverBound) onRefreshCard()
            if (store.session.zhydBound || store.session.cardEverBound) onRefreshPower()
            if (store.hasCampusIdentity()) onRefreshCheckin()
            onTick()
        }
    }
}