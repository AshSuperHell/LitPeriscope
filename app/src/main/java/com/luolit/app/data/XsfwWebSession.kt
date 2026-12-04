package com.luolit.app.data

import android.content.Context
import com.luolit.app.core.data.campus.XsfwService

/**
 * 让无界面 WebView 静默换一张查寝可信会话（含 `JSESSIONID` 与 `_WEU`），底层复用 [CasSso.obtainSessionWeb]。
 */
internal object XsfwWebSession {

    suspend fun obtain(context: Context): String? = CasSso.obtainSessionWeb(
        context = context,
        homeUrl = XsfwService.SERVICE_URL,
        targetHost = XsfwService.HOST,
        fallbackCookieUrl = XsfwService.SERVICE_URL,
        logTag = "XsfwWeb",
        requireTgc = true,
        cookiePredicate = { XsfwService.hasSession(it) },
        postDelayMs = 450L,
    )
}
