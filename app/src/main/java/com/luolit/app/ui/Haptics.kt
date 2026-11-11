package com.luolit.app.ui

import android.os.Build
import androidx.compose.foundation.Indication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role

/**
 * 全局触感反馈。
 *
 * 只有三种语义，够用且不会让界面「到处在震」：
 *  - [tap]：按钮、dock、下拉项、可展开的卡片——手指按下就有回应，不必等页面动起来；
 *  - [longPress]：进入拖动、推够上滑距离这类「手势成了」的时刻；
 *  - [toggle]：开关，开与关给不同的手感（系统支持时）。
 *
 * 为什么不用 `Button` 自带的触感：Compose 的 Material 组件并不统一做，各平台行为也不同；
 * 这里统一走 [HapticFeedback]，Android 侧最终落到 `View.performHapticFeedback`，
 * 会尊重系统「触感反馈」总开关——用户在系统里关了，App 这边自然也不震。
 *
 * 关掉开关时对象依然存在（[enabled] = false），调用点不必到处判空：`LocalHaptics.current`
 * 永远有值，[Off] 是「没装反馈也照样能调」的兜底（单测里直接渲染某个卡片就是这种情况）。
 */
class Haptics internal constructor(
    private val feedback: HapticFeedback?,
    private val enabled: Boolean,
) {

    fun tap() = play(HapticFeedbackType.VirtualKey)

    /**
     * 刻度：手指每越过一条刻度（比如学期进度条上的一周）震一下。
     *
     * 和 [tap] 的区别是语义与强度：`SegmentTick` 是系统给「分段选值/表盘走针」准备的
     * 那一下，比虚拟键更短更脆；连续拨动时靠这一下一下叠出「棘轮」的手感，
     * 眼睛不看屏幕也知道自己滑过了几格。
     *
     * 34 之前没有这个类型，退回虚拟键 —— 仍是一下短促的嗒，只是没那么「细」。
     */
    fun tick() = play(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackType.SegmentTick
        } else {
            HapticFeedbackType.VirtualKey
        },
    )

    fun longPress() = play(HapticFeedbackType.LongPress)

    fun toggle(on: Boolean) = play(
        if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff,
    )

    private fun play(type: HapticFeedbackType) {
        if (enabled) feedback?.performHapticFeedback(type)
    }

    companion object {
        /** 什么都不做。没提供 [LocalHaptics] 时（单测、预览）用它。 */
        val Off = Haptics(feedback = null, enabled = false)
    }
}

/** 按设置项装配一个 [Haptics]；开关一变就换新对象，之前记住的旧对象自然失效。 */
@Composable
fun rememberHaptics(enabled: Boolean): Haptics {
    val feedback = LocalHapticFeedback.current
    return remember(feedback, enabled) { Haptics(feedback, enabled) }
}

val LocalHaptics = staticCompositionLocalOf { Haptics.Off }

/**
 * 点一下就震一下的 [clickable]。
 *
 * 用法与 `clickable` 完全一致，所以「哪些点击该有反馈」只剩一个判断：这里用
 * [hapticClickable]，纯展示性的点击（比如展开长文）用普通 `clickable`。
 * 不逐个在 onClick 里手写 `haptics.tap()`：四十多个调用点，漏一个就是「这个按钮没反应」。
 */
@Composable
fun Modifier.hapticClickable(
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    indication: Indication? = null,
    onClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier {
    val haptics = LocalHaptics.current
    val wrapped: () -> Unit = {
        haptics.tap()
        onClick()
    }
    // 分成两支是为了复用 foundation 里那两个稳定重载：给了交互源就要连 indication
    // 一起传（自定义按下缩放的那几处靠它），没给就走最简重载。
    return if (interactionSource == null) {
        clickable(enabled = enabled, onClickLabel = onClickLabel, role = role, onClick = wrapped)
    } else {
        clickable(
            interactionSource = interactionSource,
            indication = indication,
            enabled = enabled,
            onClickLabel = onClickLabel,
            role = role,
            onClick = wrapped,
        )
    }
}
