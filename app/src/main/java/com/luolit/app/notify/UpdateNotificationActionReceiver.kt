package com.luolit.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.luolit.app.LitApplication

/**
 * 接收应用更新下载进度通知上的「取消下载」操作，复用 `UpdateController.cancelDownload()`。
 */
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
