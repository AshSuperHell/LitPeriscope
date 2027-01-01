package com.openlit.litkoi

import android.app.Application
import android.webkit.WebView
import com.openlit.litkoi.data.AppContainer
import com.openlit.litkoi.data.Store

//这里刻意不做任何初始化工作（不预热网络、不读快照、不排定时任务），冷启动时主线程上每多一件事，第一帧就晚一点。
class LitApplication : Application() {

    //Store 用 application context，不会泄漏 Activity。
    val container: AppContainer by lazy { AppContainer(Store(this)) }

    override fun onCreate() {
        super.onCreate()
        //仅 debug：允许 chrome://inspect 接管 WebView，用来验证域名白名单/桥守卫。
        //release 不打开，避免把页面内容暴露给调试端口。
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
    }
}
