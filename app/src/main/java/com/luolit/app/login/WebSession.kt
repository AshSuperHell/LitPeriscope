package com.luolit.app.login

import android.webkit.CookieManager
import android.webkit.WebStorage
import com.luolit.app.core.data.jw.AuthLog
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * 内置 WebView 里的会话 cookie。
 *
 * 本校两套账号（教务 CAS / 一校通）都是「在 WebView 里登录，再从 [CookieManager] 里
 * 把 JSESSIONID 抠出来存进 SharedPreferences」。**于是登录态在盘上有两份**：
 *
 *  - `Store.cookie` / `Store.cardCookie` —— App 自己发请求时用的那一份；
 *  - `CookieManager` —— WebView 的 cookie 罐，登录页下次打开时会直接复用。
 *
 * 退出登录/解绑如果只清前者，下次点「登录」WebView 会带着旧会话跳回内网首页、
 * 自动把同一个人的 cookie 又递回来：用户看到的是「退出登录没生效」。
 * 所以两个动作都必须连这里一起清。
 */
object WebSession {

    /**
     * 清空本应用 WebView 的所有 cookie，并立刻落盘。
     *
     * 一次性清空而不是按域删：`CookieManager` 只能按 URL 逐个覆盖同名 cookie，
     * 拿不到「某个域下有哪些 cookie」的完整清单，删不干净就会漏。
     * 两套账号本来就该一起退（退出登录 = 这台设备不再持有任何账号），
     * 代价只是下次登录要重新输一次密码 —— 正是用户点「退出」时期望的。
     *
     * `flush()` 不能省：`removeAllCookies` 是异步的，不刷盘的话进程重启后
     * 老 cookie 会从磁盘恢复回来。
     */
    fun clear() {
        AuthLog.record("WebSession", "clear CookieManager")
        runCatching {
            val manager = CookieManager.getInstance()
            manager.removeAllCookies { manager.flush() }
            WebStorage.getInstance().deleteAllData()
        }
    }

    suspend fun clearAndAwait() = withContext(Dispatchers.Main) {
        val manager = CookieManager.getInstance()
        WebStorage.getInstance().deleteAllData()
        suspendCancellableCoroutine { continuation ->
            manager.removeAllCookies {
                manager.flush()
                if (continuation.isActive) continuation.resume(Unit)
            }
        }
    }
}
