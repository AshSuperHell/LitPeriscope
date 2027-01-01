package com.openlit.litkoi.data

import android.content.Context
import com.openlit.litkoi.core.data.campus.XsfwService

internal object XsfwWebSession {

    suspend fun obtain(
        context: Context,
        homeUrl: String = XsfwService.CHECKIN_PAGE_URL,
        fallbackCookieUrl: String = XsfwService.SERVICE_URL,
        logTag: String = "XsfwWeb",
    ): String? = CasSso.obtainSessionWeb(
        context = context,
        //必须带 hash 路由：只开 index.do 时服务端会反复跳 errorPage，_WEU 永远种不下来
        homeUrl = homeUrl,
        targetHost = XsfwService.HOST,
        fallbackCookieUrl = fallbackCookieUrl,
        logTag = logTag,
        requireTgc = true,
        cookiePredicate = { XsfwService.hasSession(it) },
        postDelayMs = 1_200L,
        tolerateCasRedirect = true,
    )
}
