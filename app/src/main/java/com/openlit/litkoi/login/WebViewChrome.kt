package com.openlit.litkoi.login

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController


internal fun Activity.applyBarAppearance(night: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val controller: WindowInsetsController = window.insetsController ?: return
    val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
    controller.setSystemBarsAppearance(if (night) 0 else light, light)
}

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

internal fun Context.dp(value: Int): Int = Math.round(value * resources.displayMetrics.density)
