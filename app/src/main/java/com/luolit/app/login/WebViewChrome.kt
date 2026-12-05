package com.luolit.app.login

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController

/**
 * 四个内置 WebView 页面共用的系统栏与尺寸样板。
 *
 * 以前 `applyBarAppearance` / `applyInsets` / `dp` 在每个 Activity 里各有一份，
 * 改一处状态栏样式要改四遍。这里只抽真正相同的部分；各页的导航白名单、
 * cookie 回传等业务逻辑仍留在各自 Activity。
 */

/** 深浅模式切换状态栏与导航栏图标的明暗。 */
internal fun Activity.applyBarAppearance(night: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val controller: WindowInsetsController = window.insetsController ?: return
    val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
    controller.setSystemBarsAppearance(if (night) 0 else light, light)
}

/** 让根布局避开状态栏、导航栏与刘海；R 以下交给系统的默认适配。 */
internal fun View.applyInsets() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    setOnApplyWindowInsetsListener { v, insets ->
        val bars = insets.getInsets(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        insets
    }
}

/** dp → px。手写布局里到处要用，四个页面共用一份。 */
internal fun Context.dp(value: Int): Int = Math.round(value * resources.displayMetrics.density)
