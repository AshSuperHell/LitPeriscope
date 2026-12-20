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

    // 设置页
    const val Account = "person-circle"
    const val Appearance = "color-palette"
    const val Bell = "notifications"
    /** 云本身（服务器、账号）。别拿它当「上传」用 —— 曾经 `Cloud` 和 `Upload` 都是 `cloud-upload`，网盘组四行看起来一个样。 */
    const val Cloud = "cloud"
    const val Info = "information-circle"
    const val SignOut = "log-out"
    const val Card = "card"
    const val Login = "log-in"
    const val Palette = "color-fill"
    const val Contrast = "contrast"
    /** 主题色色板（种子色块）。和 [Palette]（单色填充）区分：这里是一整排色块。 */
    const val Brush = "brush"
    const val Badge = "id-card"
    /** 统一身份凭证（本地存的账号密码）。 */
    const val Shield = "shield-checkmark"
    /** 教务凭证。与 [Shield] 分开：两套账号密码，两个 `Scope`，图标也不该是同一个。 */
    const val Key = "key"
    const val Power = "flash"
    const val Moon = "moon"
    const val Heartbeat = "pulse"
    const val Link = "link"
    /** 解绑：断开的链。与 [Cancel]（清掉某样东西）不是一回事 —— 解绑是「断开关系」。 */
    const val Unlink = "unlink"
    /** 排序用的上下箭头。列表行里的迷你按钮，不是「下一页」的 ›。 */
    const val ChevronUp = "chevron-up"
    const val ChevronDown = "chevron-down"
    /** 诊断：日志与排错。别和 [Info] 混 —— 那个是「这是什么」。 */
    const val Bug = "bug"
    /** 复制日志到剪贴板。 */
    const val Clipboard = "clipboard"
    /** 手动收发：云 + 箭头。 */
    const val Upload = "cloud-upload"
    const val Download = "cloud-download"
    /** 自动收发：只画方向箭头，跟上面那对手动图标区分开。 */
    const val AutoUpload = "arrow-up-circle"
    const val AutoDownload = "arrow-down-circle"
    /** 应用更新：普通下载箭头（不是云端，别和网盘那几行混）。 */
    const val Update = "download"
    /** 公告：喇叭。设置 → 关于 → 查看公告。 */
    const val Announcement = "megaphone"

    // 课表页
    const val Today = "today"
    const val Clock = "time"
    const val Pin = "location"

    // 澡堂与查寝
    /** 澡堂（水）。浴室行统一用这一个 —— 接口的 `sex` 是 "0"/"1" 这种码，
     *  换算不出可信的男女，挂错性别图标比不挂更糟。 */
    const val Bath = "water"
    /** 「默认浴室」那颗星：描边=还没设、实心=已设，**同一个名字靠 `filled` 区分**。 */
    const val Star = "star"
    /** 视觉特效（液态玻璃开关）。和 `Star` 分开：一个表示「已选定」，一个表示「有特效」。 */
    const val Sparkles = "sparkles"
    /** 已取消 / 已失效。 */
    const val Cancel = "close-circle"
    /** 查寝签到用。 */
    const val Checkmark = "checkmark"
    /** 「还没签到」。注意不能写 `ellipse`：新版图标库同名 Lucide `ellipse` 是扁椭圆，这里要正圆。 */
    const val Pending = "circle"
    /** 扫码签到：去官方页。跟 [Link] 区分开，那个是「绑定/关联」。 */
    const val CheckinOfficial = "open"
    /** 查寝整块的图标（概览卡、设置行）。 */
    const val Checkin = "bed"
    /** 充电桩（校园生活入口、设备列表）。Lucide 电池充电图标。 */
    const val Charging = "battery-charging"
    /** 计费规则（账单/价格说明）。 */
    const val Billing = "receipt"

    /**
     * 「校园生活」标签页：澡堂与查寝合在一页。
     *
     * 用 `storefront`（生活服务）而不是澡堂那滴水或查寝那张床：这一页是**入口**，
     * 两个子页各自有自己的图标；拿其中一个当页图标会让另一件事看起来不重要。
     */
    const val Campus = "storefront"

    // 首次使用引导
    const val Lock = "lock-closed"
    const val Sun = "sunny"
    const val ArrowForward = "arrow-forward"
    const val ChevronBack = "chevron-back"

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
