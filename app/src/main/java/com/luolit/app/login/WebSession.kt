package com.luolit.app.login

import android.webkit.CookieManager
import com.luolit.app.core.data.jw.AuthLog

//退出登录/解绑如果只清前者，下次点「登录」WebView 会带着旧会话跳回内网首页、 自动把同一个人的 cookie 又递回来：用户看到的是「退出登录没生效」。
object WebSession {

    //一次性清空而不是按域删：CookieManager 只能按 URL 逐个覆盖同名 cookie，拿不到「某个域下有哪些 cookie」的完整清单，删不干净就会漏。
    //flush() 不能省：removeAllCookies 是异步的，不刷盘的话进程重启后老 cookie 会从磁盘恢复回来。
    fun clear() {
        AuthLog.record("WebSession", "clear CookieManager")
        runCatching {
            CookieManager.getInstance().apply {
                removeAllCookies(null)
                flush()
            }
        }
    }
}
