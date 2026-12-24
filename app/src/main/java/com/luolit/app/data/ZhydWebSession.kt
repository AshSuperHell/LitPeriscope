package com.luolit.app.data

import android.content.Context
import com.luolit.app.core.data.campus.ZhydService

object ZhydWebSession {

    suspend fun obtain(context: Context): String? = CasSso.obtainSessionWeb(
        context = context,
        homeUrl = ZhydService.HOME,
        targetHost = ZhydService.HOST,
        fallbackCookieUrl = ZhydService.HOME,
        logTag = "ZhydWeb",
    )
}
