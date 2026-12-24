package com.luolit.app.data

import android.content.Context
import android.webkit.CookieManager
import com.luolit.app.core.data.net.LitApi
import com.luolit.app.login.LoginActivity
import java.time.LocalDate

//先只清掉 lljw 域的旧 JSESSIONID（绝不动 ids.lit.edu.cn 的指纹和 TGC），避免首页自带的匿名或已失效旧会话直接放行
//只在真正跳入教务内页（LoginActivity.isEduLoggedInUrl）后才收取 Cookie。
internal object EduWebSession {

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

    suspend fun verify(cookie: String) {
        val today = LocalDate.now()
        LitApi(cookie).calendar(today, today.plusDays(1))
    }

    private fun expireEduSessionCookie() {
        runCatching {
            val cm = CookieManager.getInstance()
            for (path in listOf("/", "/new", "/new/")) {
                cm.setCookie(LitApi.BASE, "JSESSIONID=; Max-Age=0; Path=$path")
                cm.setCookie("${LitApi.BASE}/new/", "JSESSIONID=; Max-Age=0; Path=$path")
            }
            cm.flush()
        }
    }
}
