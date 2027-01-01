package com.openlit.litkoi.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.openlit.litkoi.LitApplication

class UpdateNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CANCEL) return
        val app = context.applicationContext as? LitApplication ?: return
        app.container.update.cancelDownload()
    }

    companion object {
        const val ACTION_CANCEL = "com.openlit.litkoi.action.CANCEL_UPDATE_DOWNLOAD"
    }
}
