package com.luolit.app.core.designsystem.icon

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.icons.MochiIonicons
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.LocalMochiSymbolWeight
import ui.feice.mochi.theme.MochiIconProvider
import ui.feice.mochi.theme.ProvideMochiIcons

/**
 * 应用用到的图标，全部取自 mochi-icons 内置的 Ionicons 8.1（MIT）。
 *
 * 图标名集中在这里而不是散落在页面里：写错一个名字会在这一个文件里被看出来，
 * 换图标也只改一行。Ionicons 的基础名同时有描边（`home`）、实心（`home` + Filled 样式）
 * 和直角（`home-sharp`）三种画法，这里只记基础名，画法由 [LitIcon] 的 `filled` 决定。
 */
object LitIcons {
    // 一级导航
    const val Overview = "home"
    const val Schedule = "calendar"
    const val Exams = "document-text"
    const val Grades = "stats-chart"
    const val Settings = "settings"

    // 动作与状态
    const val Refresh = "refresh"
    const val Building = "construct"
    const val School = "school"
    const val Cache = "cloud-offline"
    const val Warning = "alert-circle"
    const val Success = "checkmark-circle"

    // 考试页
    const val Add = "add"
    const val Edit = "create"
    const val Delete = "trash"
    const val ExamDay = "calendar-number"

    // 课表页
    const val Today = "today"
    const val Clock = "time"
    const val Pin = "location"

    /**
     * Mochi 组件自己画的几个小符号（搜索框的放大镜、列表行的 ›、返回箭头、清除按钮、勾）
     * 请求的是 SF Symbols 的名字，这里翻成 Ionicons；不认识的返回 null，组件用自己的兜底画法。
     */
    fun mochiSymbol(key: String): String? = when (key) {
        "chevron-forward", "list.chevron" -> "chevron-forward"
        "chevron-back" -> "chevron-back"
        "chevron.up.chevron.down" -> "chevron-expand"
        "checkmark" -> "checkmark"
        "close" -> "close"
        "search" -> "search"
        "eye" -> "eye"
        else -> null
    }
}

/**
 * 画一个应用图标。默认描边、22dp、跟随当前内容色，描边粗细跟着所在文字的[字重][LocalMochiSymbolWeight]。
 *
 * 图标本身就是按钮的唯一内容时传 [contentDescription]；旁边有文字时留空，读屏只读文字。
 */
@Composable
fun LitIcon(
    name: String,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = 22.dp,
    filled: Boolean = false,
    contentDescription: String? = null,
) {
    MochiIonicon(
        name = name,
        modifier = modifier,
        style = if (filled) MochiIconStyle.Filled else MochiIconStyle.Outline,
        tint = tint,
        size = size,
        contentDescription = contentDescription,
    )
}

/**
 * 把 Mochi 内置符号也接到 Ionicons 上，让整屏图标出自同一套笔触。
 *
 * 注意这里必须直接调 [MochiIonicons.vector] 而不是 [MochiIonicon] 或 `rememberMochiIonicon`：
 * 后两者会先回查本 provider，绕回来就是无限递归。
 */
private object LitMochiIconProvider : MochiIconProvider {
    @Composable
    override fun resolve(key: String, filled: Boolean): ImageVector? {
        val name = LitIcons.mochiSymbol(key) ?: return null
        val context = LocalContext.current
        val weight = LocalMochiSymbolWeight.current
        return remember(name, filled, weight) {
            MochiIonicons.vector(
                context = context,
                name = name,
                style = if (filled) MochiIconStyle.Filled else MochiIconStyle.Outline,
                weight = weight,
            )
        }
    }
}

/** 装在界面根部：Mochi 组件内部的符号从此也用 Ionicons。 */
@Composable
fun ProvideLitIcons(content: @Composable () -> Unit) {
    ProvideMochiIcons(LitMochiIconProvider, content)
}
