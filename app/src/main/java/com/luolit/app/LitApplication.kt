package com.luolit.app

import android.app.Application
import android.webkit.WebView
import com.luolit.app.data.AppContainer
import com.luolit.app.data.Store

/**
 * 进程入口：创建一次 [AppContainer]。
 *
 * 这里刻意**不做**任何初始化工作（不预热网络、不读快照、不排定时任务）——
 * 冷启动时主线程上每多一件事，第一帧就晚一点。需要预热的东西放到界面首帧之后
 * （例如图标预载已经在 `MainActivity` 里用后台协程做了）。
 */
class LitApplication : Application() {

    /** 进程内唯一。`Store` 用 application context，不会泄漏 Activity。 */
    val container: AppContainer by lazy { AppContainer(Store(this)) }

    override fun onCreate() {
        super.onCreate()
        // 仅 debug：允许 chrome://inspect 接管 WebView，用来验证域名白名单/桥守卫。
        // release 不打开，避免把页面内容暴露给调试端口。
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
    }
}
