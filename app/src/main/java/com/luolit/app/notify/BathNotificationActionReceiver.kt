package com.luolit.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.luolit.app.LitApplication
import com.luolit.app.core.data.jw.AuthLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 接收澡堂预约码常驻通知上的「取消预约」操作，复用 `BathController` 的智能取消流程。
 */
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
        const val ACTION_REVOKE = "com.luolit.app.action.REVOKE_BATH_ORDER"
        const val EXTRA_ORDER_NO = "order_no"
    }
}
