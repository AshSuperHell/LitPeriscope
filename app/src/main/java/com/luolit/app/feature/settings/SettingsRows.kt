package com.luolit.app.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIconTile
import com.luolit.app.core.designsystem.icon.LitIcons
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.list.MochiListDisclosure
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 把分组画成 `LazyListScope` 里的一串 item。
 *
 * 抽出来是因为**首页和五个分组页用的是同一套渲染**（`MochiLazyCompactTitleScaffold`
 * 的正文是 `LazyListScope`，不是 `ColumnScope`，没法拿普通 Composable 复用）。
 */
internal fun LazyListScope.sectionsItems(sections: List<SettingsSectionUi>) {
    sections.forEach { section ->
        item(key = "section-${section.key}") {
            MochiListSection(header = section.header, footer = section.footer) {
                section.rows.forEach { row -> SettingsRowView(row) }
            }
        }
    }
}

/**
 * 一行。
 *
 * 四种行对应 Mochi 的四种写法，直接映射过去，不自己拼卡片。
 */
/**
 * 首页账户入口的三个状态点：教务、统一身份、WebDAV。
 *
 * 绿 = 正常，红 = 失效，黄 = 未登录 / 未配置。
 */
@Composable
private fun StatusDots(dots: List<StatusDot>) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        dots.forEach { dot ->
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        when (dot) {
                            StatusDot.Ok -> StatusDotGreen
                            StatusDot.Expired -> StatusDotRed
                            StatusDot.Missing -> StatusDotAmber
                        },
                    ),
            )
        }
    }
}

private val StatusDotGreen = Color(0xFF34C759)
private val StatusDotRed = Color(0xFFFF3B30)
private val StatusDotAmber = Color(0xFFFFB020)

@Composable
private fun SettingsRowView(row: SettingsRowUi) {
    when (row) {
        is SettingsRowUi.Toggle -> MochiListRow(
            title = row.title,
            subtitle = row.subtitle,
            leading = { LitIconTile(row.leadingIcon()) },
            trailing = {
                MochiSwitch(
                    checked = row.checked,
                    onCheckedChange = row.onChange,
                    enabled = row.onChange != null,
                )
            },
            enabled = row.onChange != null,
        )

        is SettingsRowUi.Action -> MochiListRow(
            title = row.title,
            subtitle = row.subtitle,
            value = row.value,
            onClick = row.onClick,
            leading = { LitIconTile(row.leadingIcon()) },
            trailing = if (row.statusDots.isEmpty()) null else ({ StatusDots(row.statusDots) }),
            destructive = row.destructive,
            chevron = true,
        )

        is SettingsRowUi.Info -> MochiListRow(
            title = row.title,
            subtitle = row.subtitle,
            value = row.value,
            leading = { LitIconTile(row.leadingIcon()) },
        )

        is SettingsRowUi.Sortable -> MochiListRow(
            title = row.title,
            subtitle = row.subtitle,
            leading = { LitIconTile(row.leadingIcon()) },
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 上下移放在开关左边：开关是「要不要」，箭头是「在哪」，
                    // 位置靠右收口，和别的行尾控件对齐
                    ArrowButton(
                        name = LitIcons.ChevronUp,
                        enabled = row.canUp,
                        description = "上移${row.title}",
                        onClick = { row.onMove(true) },
                    )
                    ArrowButton(
                        name = LitIcons.ChevronDown,
                        enabled = row.canDown,
                        description = "下移${row.title}",
                        onClick = { row.onMove(false) },
                    )
                    MochiSwitch(
                        checked = row.visible,
                        onCheckedChange = row.onToggle,
                        // 只有「最后一张可见的卡」关不掉：`canHide` 对已隐藏的卡恒为 true，
                        // 所以直接拿它当 enabled 就对，不要写成 `canHide || visible`
                        // —— 那个表达式恒为 true，等于没有限制。
                        enabled = row.canHide,
                    )
                }
            },
        )

        is SettingsRowUi.Choice -> {
            // 展开式选择，iOS 设置页的做法。用 dropdown 会跟分组卡片的 26dp 圆角打架
            // （dropdown 默认是全圆胶囊，见 MEMORY 里记的坑）。
            var expanded by remember(row.key) { mutableStateOf(false) }
            MochiListDisclosure(
                title = row.title,
                expanded = expanded,
                onExpandedChange = { expanded = it },
                subtitle = row.subtitle,
                value = row.value,
                leading = { LitIconTile(row.leadingIcon()) },
            ) {
                row.options.forEach { option ->
                    MochiListRow(
                        title = option.label,
                        checked = option.selected,
                        onClick = {
                            option.onSelect()
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

/**
 * 排序用的迷你箭头按钮。
 *
 * Mochi 没有「列表行里的图标按钮」，所以用基础件拼：32dp 的圆形可点区域。
 * **不能用 `MochiButton`** —— 它最小高度 36dp、自带左右内边距，两个箭头加一个开关
 * 会把标题挤成省略号。禁用的那个降到 25% 透明度，与开关的置灰口径一致。
 */
@Composable
private fun ArrowButton(
    name: String,
    enabled: Boolean,
    description: String,
    onClick: () -> Unit,
) {
    val base = MochiTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        LitIcon(
            name = name,
            size = 18.dp,
            tint = if (enabled) base else base.copy(alpha = 0.25f),
        )
    }
}

/**
 * 每行左边那个图标块。
 *
 * 按**具体 key** 给，不按分组前缀：账户组里「教务账户」「统一身份」「上次读到数据」
 * 语义不同，都挂一个人像图标等于没给信息（第一版就是按前缀给的，真机上五行同图标）。
 * 图标是**画法**，属于页面；mapper 只决定「有哪些行、说什么话」。
 */
private fun SettingsRowUi.leadingIcon(): String = when (key) {
    // 首页的分组入口：每个分组一个图标，别让五行都挂同一个「i」
    "nav-account" -> LitIcons.Account
    "nav-appearance" -> LitIcons.Appearance
    "nav-overview" -> LitIcons.Overview
    "nav-notify" -> LitIcons.Bell
    "nav-refresh" -> LitIcons.Refresh
    "nav-dav" -> LitIcons.Cloud
    "nav-about" -> LitIcons.Info
    "nav-diagnostic" -> LitIcons.Bug
    "account-who" -> LitIcons.Account
    "account-edu" -> LitIcons.School
    "account-card" -> LitIcons.Card
    "account-last-sync" -> LitIcons.Clock
    "account-sso-retry" -> LitIcons.Refresh
    "appearance-theme" -> LitIcons.Contrast
    "appearance-seed" -> LitIcons.Palette
    "appearance-dynamic" -> LitIcons.Palette
    // 玻璃开关：用「闪」的图标表示视觉效果，和「取色」的调色板区分开
    "appearance-glass" -> LitIcons.Sparkles
    "appearance-name" -> LitIcons.Badge
    "appearance-nickname" -> LitIcons.Edit
    // 概览卡片：每张卡给一个和自己语义对得上的图标，别八行一个样
    "overview-timeline" -> LitIcons.Clock
    "overview-card" -> LitIcons.Card
    "overview-power" -> LitIcons.Power
    "overview-bath" -> LitIcons.Bath
    "overview-checkin" -> LitIcons.Checkin
    "overview-exams" -> LitIcons.Exams
    "overview-homework" -> LitIcons.Clipboard
    "overview-semester" -> LitIcons.Grades
    "overview-thisweek" -> LitIcons.Schedule
    "overview-reset" -> LitIcons.Refresh
    "notify-class" -> LitIcons.Bell
    "notify-power" -> LitIcons.Power
    "notify-checkin" -> LitIcons.Moon
    "notify-keepalive" -> LitIcons.Heartbeat
    "notify-probe" -> LitIcons.Refresh
    "keepalive-background" -> LitIcons.Shield
    // 自动刷新：教务用学校图标，校园卡用卡图标 —— 与账户组同一套语义，
    // 免得「教务」在两处是两个形状
    "refresh-edu" -> LitIcons.School
    "refresh-edu-interval" -> LitIcons.Clock
    "refresh-card" -> LitIcons.Card
    "refresh-card-interval" -> LitIcons.Clock
    "dav-config" -> LitIcons.Cloud
    "dav-test" -> LitIcons.Link
    // 操作结果：成功一个绿勾、失败一个警示，别和「配置」「测试」混成同一个形状
    "dav-message-ok" -> LitIcons.Success
    "dav-message-err" -> LitIcons.Warning
    // 同步内容：三样东西一起同步，用「清单」的形状
    "dav-scope-all" -> LitIcons.Exams
    // 网盘数据：看的是云端存了什么，用「下载」的形状（数据从云上读下来）
    "dav-stats" -> LitIcons.Download
    // 本地覆盖云端：数据从本机往上走，用「上传」的形状
    "dav-overwrite" -> LitIcons.Upload
    "dav-auto-upload" -> LitIcons.AutoUpload
    "about-update" -> LitIcons.Update
    "about-announcement" -> LitIcons.Announcement
    "about-app" -> LitIcons.Info
    "diag-version" -> LitIcons.Info
    "diag-edu" -> LitIcons.School
    "diag-sso" -> LitIcons.Shield
    "diag-creds" -> LitIcons.Key
    "diag-auto-login" -> LitIcons.Refresh
    "diag-view" -> LitIcons.Exams
    "diag-copy" -> LitIcons.Clipboard
    "diag-clear" -> LitIcons.Delete
    // 「校园生活」两个入口：水与床，不和上面那五个分组撞形状
    "life-bath" -> LitIcons.Bath
    "life-checkin" -> LitIcons.Checkin
    "nav-pages" -> LitIcons.Campus
    // 页面设置：每页一个和自己语义对得上的图标，别让五行一个样
    "pages-overview" -> LitIcons.Overview
    "pages-schedule" -> LitIcons.Schedule
    "pages-exams" -> LitIcons.Exams
    "pages-grades" -> LitIcons.Grades
    "pages-campus" -> LitIcons.Campus
    "pages-reset" -> LitIcons.Refresh
    "signout-edu" -> LitIcons.SignOut
    "signout-sso" -> LitIcons.SignOut
    "signout-all" -> LitIcons.Warning
    else -> LitIcons.Info
}
