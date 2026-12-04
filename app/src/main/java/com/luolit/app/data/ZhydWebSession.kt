package com.luolit.app.data

import android.content.Context
import com.luolit.app.core.data.campus.ZhydService

/**
 * 让 WebView 去换一张电费会话，底层复用 [CasSso.obtainSessionWeb]。
 */
object ZhydWebSession {

    /** 打开电费首页，等它落回电费域；拿不到 JSESSIONID 就返回 null。 */
    suspend fun obtain(context: Context): String? = CasSso.obtainSessionWeb(
        context = context,
        homeUrl = ZhydService.HOME,
        targetHost = ZhydService.HOST,
        fallbackCookieUrl = ZhydService.HOME,
        logTag = "ZhydWeb",
    )
}
