package com.luolit.app.data

import android.content.Context
import com.luolit.app.core.data.campus.XsfwService

/**
 * 让无界面 WebView 静默换一张查寝可信会话（含 `JSESSIONID` 与 `_WEU`），底层复用 [CasSso.obtainSessionWeb]。
 */
internal object XsfwWebSession {

    suspend fun obtain(context: Context): String? = CasSso.obtainSessionWeb(
        context = context,
        // 必须带 hash 路由：只开 index.do 时服务端会反复跳 errorPage，_WEU 永远种不下来
        homeUrl = XsfwService.CHECKIN_PAGE_URL,
        targetHost = XsfwService.HOST,
        fallbackCookieUrl = XsfwService.SERVICE_URL,
        logTag = "XsfwWeb",
        requireTgc = true,
        cookiePredicate = { XsfwService.hasSession(it) },
        postDelayMs = 1_200L,
        tolerateCasRedirect = true,
    )
}
