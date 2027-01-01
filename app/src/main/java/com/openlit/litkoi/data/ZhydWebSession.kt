package com.openlit.litkoi.data

import android.content.Context
import com.openlit.litkoi.core.data.campus.ZhydService

object ZhydWebSession {

    suspend fun obtain(context: Context): String? = CasSso.obtainSessionWeb(
        context = context,
        homeUrl = ZhydService.HOME,
        targetHost = ZhydService.HOST,
        fallbackCookieUrl = ZhydService.HOME,
        logTag = "ZhydWeb",
    )
}
