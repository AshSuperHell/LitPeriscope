package com.openlit.litkoi.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.openlit.litkoi.LitApplication
import com.openlit.litkoi.core.data.jw.AuthLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BathNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REVOKE) return
        val orderNo = intent.getStringExtra(EXTRA_ORDER_NO).orEmpty()
        val appContext = context.applicationContext
        val app = appContext as? LitApplication ?: return
        AuthLog.attach(appContext)
        AuthLog.record("BathMgr", "notification revoke clicked")
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                app.container.bath.revokeAndAwait(orderNo)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REVOKE = "com.openlit.litkoi.action.REVOKE_BATH_ORDER"
        const val EXTRA_ORDER_NO = "order_no"
    }
}
