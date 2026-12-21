package com.luolit.app.data

import android.content.Context
import android.webkit.CookieManager
import com.luolit.app.core.data.net.LitApi
import com.luolit.app.login.LoginActivity
import java.time.LocalDate

/**
 * 让无界面 WebView 静默走统一身份认证（CAS）换一张教务会话（`lljw` 域的 `JSESSIONID`），
 * 底层复用 [CasSso.obtainSessionWeb]。
 *
 * 与 [ZhydWebSession] / [XsfwWebSession] 同一套做法：
 *  - 先只清掉 `lljw` 域的旧 `JSESSIONID`（绝不动 `ids.lit.edu.cn` 的指纹和 TGC），
 *    避免首页自带的匿名或已失效旧会话直接放行；
 *  - 只在真正跳入教务内页（[LoginActivity.isEduLoggedInUrl]）后才收取 Cookie。
 */
internal object EduWebSession {

    /** 借用有效 CAS TGC 换一张教务会话；拿不到返回 null。 */
    suspend fun obtain(context: Context): String? = CasSso.obtainSessionWeb(
        context = context,
        homeUrl = LitApi.SSO_LOGIN,
        targetHost = LitApi.HOST,
        fallbackCookieUrl = "${LitApi.BASE}/new/desktop/getCalendar",
        logTag = "EduWeb",
        requireTgc = true,
        cookiePredicate = { it.contains("JSESSIONID") },
        urlPredicate = { LoginActivity.isEduLoggedInUrl(it) },
        postDelayMs = 1_200L,
        tolerateCasRedirect = true,
        beforeLoad = ::expireEduSessionCookie,
    )

    /** 轻量探活并验证教务 Cookie：会话失效抛 `ApiException(auth = true)`，有效则重置闲置超时。 */
    suspend fun verify(cookie: String) {
        val today = LocalDate.now()
        LitApi(cookie).calendar(today, today.plusDays(1))
    }

    private fun expireEduSessionCookie() {
        runCatching {
            val cm = CookieManager.getInstance()
            // 只过期 lljw 域的 JSESSIONID，绝不动 ids.lit.edu.cn 的 browserFingerprint 与 TGC。
            for (path in listOf("/", "/new", "/new/")) {
                cm.setCookie(LitApi.BASE, "JSESSIONID=; Max-Age=0; Path=$path")
                cm.setCookie("${LitApi.BASE}/new/", "JSESSIONID=; Max-Age=0; Path=$path")
            }
            cm.flush()
        }
    }
}
