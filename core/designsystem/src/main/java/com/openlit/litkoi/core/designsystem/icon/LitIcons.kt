package com.openlit.litkoi.core.designsystem.icon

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

object LitIcons {
    const val Overview = "home"
    const val Schedule = "calendar"
    const val Exams = "document-text"
    const val Grades = "stats-chart"
    const val Settings = "settings"

    const val Refresh = "refresh"
    const val Building = "construct"
    const val School = "school"
    const val Cache = "cloud-offline"
    const val Warning = "alert-circle"
    const val Success = "checkmark-circle"

    const val Add = "add"
    const val Edit = "create"
    const val Delete = "trash"
    const val ExamDay = "calendar-number"

    const val Account = "person-circle"
    const val Appearance = "color-palette"
    const val Bell = "notifications"
    const val Cloud = "cloud"
    const val Info = "information-circle"
    const val SignOut = "log-out"
    const val Card = "card"
    const val Login = "log-in"
    const val Palette = "color-fill"
    const val Contrast = "contrast"
    const val Brush = "brush"
    const val Badge = "id-card"
    const val Shield = "shield-checkmark"
    const val Key = "key"
    const val Power = "flash"
    const val Moon = "moon"
    const val Heartbeat = "pulse"
    const val Link = "link"
    const val Unlink = "unlink"
    const val ChevronUp = "chevron-up"
    const val ChevronDown = "chevron-down"
    const val Bug = "bug"
    const val Clipboard = "clipboard"
    const val Upload = "cloud-upload"
    const val Download = "cloud-download"
    const val AutoUpload = "arrow-up-circle"
    const val AutoDownload = "arrow-down-circle"
    const val Update = "download"
    const val Announcement = "megaphone"

    const val Today = "today"
    const val Clock = "time"
    const val Pin = "location"

    const val Bath = "water"
    const val Star = "star"
    const val Sparkles = "sparkles"
    const val Cancel = "close-circle"
    const val Checkmark = "checkmark"
    //注意不能写 ellipse：新版图标库同名 Lucide ellipse 是扁椭圆，这里要正圆。
    const val Pending = "circle"
    const val CheckinOfficial = "open"
    const val Checkin = "bed"
    const val Charging = "battery-charging"
    const val Billing = "receipt"

    //用 storefront（生活服务）而不是澡堂那滴水或查寝那张床：这一页是入口，两个子页各自有自己的图标；拿其中一个当页图标会让另一件事看起来不重要。
    const val Campus = "storefront"
    const val SchoolCalendar = "calendar-range"

    const val Lock = "lock-closed"
    const val Sun = "sunny"
    const val ArrowForward = "arrow-forward"
    const val ChevronBack = "chevron-back"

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

//注意这里必须直接调 MochiIonicons.vector 而不是 MochiIonicon 或 rememberMochiIonicon：后两者会先回查本 provider，绕回来就是无限递归。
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

@Composable
fun ProvideLitIcons(content: @Composable () -> Unit) {
    ProvideMochiIcons(LitMochiIconProvider, content)
}
