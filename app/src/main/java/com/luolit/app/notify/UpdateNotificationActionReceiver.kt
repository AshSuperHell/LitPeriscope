package com.luolit.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.luolit.app.LitApplication

class UpdateNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CANCEL) return
        val app = context.applicationContext as? LitApplication ?: return
        app.container.update.cancelDownload()
    }

    companion object {
        const val ACTION_CANCEL = "com.luolit.app.action.CANCEL_UPDATE_DOWNLOAD"
    }
}
