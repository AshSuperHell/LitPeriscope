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

internal fun LazyListScope.sectionsItems(sections: List<SettingsSectionUi>) {
    sections.forEach { section ->
        item(key = "section-${section.key}") {
            MochiListSection(header = section.header, footer = section.footer) {
                section.rows.forEach { row -> SettingsRowView(row) }
            }
        }
    }
}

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
                        enabled = row.canHide,
                    )
                }
            },
        )

        is SettingsRowUi.Choice -> {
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

private fun SettingsRowUi.leadingIcon(): String = when (key) {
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
    "appearance-glass" -> LitIcons.Sparkles
    "appearance-name" -> LitIcons.Badge
    "appearance-nickname" -> LitIcons.Edit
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
    "refresh-edu" -> LitIcons.School
    "refresh-edu-interval" -> LitIcons.Clock
    "refresh-card" -> LitIcons.Card
    "refresh-card-interval" -> LitIcons.Clock
    "dav-config" -> LitIcons.Cloud
    "dav-test" -> LitIcons.Link
    "dav-message-ok" -> LitIcons.Success
    "dav-message-err" -> LitIcons.Warning
    "dav-scope-all" -> LitIcons.Exams
    "dav-stats" -> LitIcons.Download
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
    "life-bath" -> LitIcons.Bath
    "life-checkin" -> LitIcons.Checkin
    "nav-pages" -> LitIcons.Campus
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
