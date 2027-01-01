package com.openlit.litkoi.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.openlit.litkoi.LitApplication
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class BathAutoCancelReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext ?: context
        AuthLog.attach(appContext)
        val store = Store(appContext)
        if (!store.preference.bathAutoCancelOn || store.bathActiveCode.isBlank()) {
            BathAutoCancelScheduler.cancel(appContext)
            return
        }
        val app = appContext as? LitApplication ?: return

        val wakeLock = runCatching {
            appContext.getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "litkb:BathAutoCancel")
                ?.apply {
                    setReferenceCounted(false)
                    acquire(WAKE_LOCK_TIMEOUT_MS)
                }
        }.getOrNull()

        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val done = withTimeoutOrNull(POLL_TIMEOUT_MS) {
                    app.container.bath.pollAutoCancelAndAwait(source = "alarm")
                }
                if (done == null) {
                    AuthLog.record("BathAutoCancel", "alarm poll timeout after ${POLL_TIMEOUT_MS}ms")
                    BathAutoCancelScheduler.sync(appContext, store, forceReschedule = true)
                }
            } finally {
                try {
                    runCatching {
                        if (wakeLock?.isHeld == true) wakeLock.release()
                    }
                } finally {
                    pending.finish()
                }
            }
        }
    }

    private companion object {
        const val POLL_TIMEOUT_MS = 9_000L
        const val WAKE_LOCK_TIMEOUT_MS = 10_500L
    }
}
