package com.openlit.litkoi.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.openlit.litkoi.core.designsystem.theme.LitTheme
import com.openlit.litkoi.model.DavPreset
import com.openlit.litkoi.model.LauncherIcon
import com.openlit.litkoi.model.NameMode
import com.openlit.litkoi.model.ThemeMode
import ui.feice.mochi.basic.Text
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

//设置页最容易出的错不是画错，而是这类判断必须可测，所以不能留在 Composable 里。

@Composable
fun SettingsHomeScreen(
    state: SettingsUiState,
    onOpenPage: (SettingsPage) -> Unit,
    modifier: Modifier = Modifier,
    nowMillis: Long = System.currentTimeMillis(),
    onOpenBath: (() -> Unit)? = null,
    onOpenCheckin: (() -> Unit)? = null,
) {
    val sections = remember(state, nowMillis, onOpenPage, onOpenBath, onOpenCheckin) {
        SettingsMapper.homeSections(state, nowMillis, onOpenPage, onOpenBath, onOpenCheckin)
    }
    MochiLazyCompactTitleScaffold(
        title = "设置",
        modifier = modifier,
        navigationIcon = { MochiBackButton() },
    ) {
        sectionsItems(sections)
    }
}

@Composable
fun SettingsPageScreen(
    page: SettingsPage,
    state: SettingsUiState,
    actions: SettingsActions,
    modifier: Modifier = Modifier,
    nowMillis: Long = System.currentTimeMillis(),
) {
    //从别的分组页切过来、或者退出再进，都会重读，否则看到的是上次那份。
    LaunchedEffect(page) {
        if (page == SettingsPage.Diagnostic) actions.refreshDiagnostics()
    }
    SettingsScaffold(
        title = page.label,
        state = state,
        actions = actions,
        modifier = modifier,
        nowMillis = nowMillis,
    ) { pageActions ->
        SettingsMapper.sectionsFor(page, state, nowMillis, pageActions)
    }
}

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    actions: SettingsActions,
    modifier: Modifier = Modifier,
    nowMillis: Long = System.currentTimeMillis(),
) {
    SettingsScaffold(
        title = "设置",
        state = state,
        actions = actions,
        modifier = modifier,
        nowMillis = nowMillis,
    ) { pageActions ->
        SettingsMapper.sections(
            account = state.account,
            appearance = state.appearance,
            overview = state.overview,
            pages = state.pages,
            notify = state.notify,
            refresh = state.refresh,
            dav = state.dav,
            update = state.update,
            diagnostic = state.diagnostic,
            versionName = state.versionName,
            nowMillis = nowMillis,
            actions = pageActions,
        )
    }
}


internal data class ReleaseNoteBlock(
    val text: String,
    val heading: Boolean = false,
)

internal fun parseReleaseNoteBlocks(raw: String?): List<ReleaseNoteBlock> {
    if (raw.isNullOrBlank()) return emptyList()
    val headingRegex = Regex("""^#{1,6}\s+""")
    val ruleRegex = Regex("""^[-*_]{3,}$""")
    val bulletRegex = Regex("""^(\s*)[-*+]\s+""")
    val linkRegex = Regex("""\[([^\]]+)]\([^)]+\)""")
    val boldRegex = Regex("""\*\*(.+?)\*\*|__(.+?)__""")
    val codeRegex = Regex("""`([^`]+)`""")

    fun cleanInline(line: String): String = line
        .replace(linkRegex, "$1")
        .replace(boldRegex) { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } }
        .replace(codeRegex, "$1")
        .trim()

    return buildList {
        raw.replace("\r\n", "\n").lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || ruleRegex.matches(trimmed)) return@forEach
            when {
                headingRegex.containsMatchIn(trimmed) -> {
                    val title = cleanInline(trimmed.replaceFirst(headingRegex, ""))
                    if (title.isNotEmpty()) add(ReleaseNoteBlock(title, heading = true))
                }
                bulletRegex.containsMatchIn(line) -> {
                    val match = bulletRegex.find(line)!!
                    val indent = match.groupValues[1].length
                    val prefix = if (indent >= 2) "  ◦ " else "• "
                    val body = cleanInline(line.substring(match.range.last + 1))
                    if (body.isNotEmpty()) add(ReleaseNoteBlock(prefix + body, heading = false))
                }
                else -> {
                    val body = cleanInline(trimmed)
                    if (body.isNotEmpty()) add(ReleaseNoteBlock(body, heading = false))
                }
            }
        }
    }
}




private val previewState = SettingsUiState(
    account = SettingsUiState.AccountUi(
        name = "张三",
        id = "2023123456",
        eduLoggedIn = true,
        cardLoggedIn = false,
        lastSyncAt = 1_800_000_000_000L,
    ),
    versionName = "1.1.1",
)

private object PreviewActions : SettingsActions {
    override fun setThemeMode(mode: ThemeMode) = Unit
    override fun setDynamicColor(on: Boolean) = Unit

    override fun setThemeSeed(argb: Long) = Unit
    override fun setGlass(on: Boolean) = Unit
    override fun setNameMode(mode: NameMode) = Unit
    override fun setLauncherIcon(icon: LauncherIcon) = Unit
    override fun editNickname(current: String) = Unit
    override fun setNickname(value: String) = Unit
    override fun setClassReminder(on: Boolean) = Unit
    override fun setPowerLowAlert(on: Boolean) = Unit
    override fun setCheckinReminder(on: Boolean) = Unit
    override fun setKeepAlive(on: Boolean) = Unit
    override fun runProbeNow() = Unit
    override fun refreshNotifyHealth() = Unit
    override fun openNotificationSettings() = Unit
    override fun openBatterySettings() = Unit
    override fun openExactAlarmSettings() = Unit
    override fun openBackgroundPowerSettings() = Unit
    override fun setEduRefreshOn(on: Boolean) = Unit
    override fun setEduRefreshMinutes(minutes: Int) = Unit
    override fun setCardRefreshOn(on: Boolean) = Unit
    override fun setCardRefreshMinutes(minutes: Int) = Unit
    override fun moveOverviewSection(section: com.openlit.litkoi.feature.overview.OverviewSection, up: Boolean) = Unit
    override fun setOverviewSectionVisible(
        section: com.openlit.litkoi.feature.overview.OverviewSection,
        visible: Boolean,
    ) = Unit

    override fun resetOverview() = Unit
    override fun setPageVisible(page: com.openlit.litkoi.model.NavPage, visible: Boolean) = Unit
    override fun resetPages() = Unit
    override fun openDiagnosticLog() = Unit
    override fun copyDiagnosticLog() = Unit
    override fun clearDiagnosticLog() = Unit
    override fun refreshDiagnostics() = Unit
    override fun setDavPreset(preset: DavPreset) = Unit
    override fun setDavServer(value: String) = Unit
    override fun setDavDirectory(value: String) = Unit
    override fun setDavUser(value: String) = Unit
    override fun setDavPassword(value: String) = Unit
    override fun setDavAutoUpload(on: Boolean) = Unit
    override fun inspectRemote() = Unit
    override fun dismissRemoteStats() = Unit
    override fun openDavEditor() = Unit
    override fun davTest() = Unit
    override fun davSync() = Unit
    override fun checkUpdate() = Unit
    override fun setAutoUpdateCheck(on: Boolean) = Unit
    override fun downloadUpdate() = Unit
    override fun startUpdateDownload() = Unit
    override fun cancelUpdateDownload() = Unit
    override fun backgroundUpdateDownload() = Unit
    override fun retryUpdateDownload() = Unit
    override fun installUpdate() = Unit
    override fun openRepository() = Unit
    override fun openDevelopers() = Unit
    override fun openLicenses() = Unit
    override fun openAnnouncement() = Unit
    override fun dismissUpdate() = Unit
    override fun requestLogin() = Unit
    override fun retrySsoAutoLogin() = Unit
    override fun logoutEdu() = Unit
    override fun logoutSso() = Unit
    override fun fullLogout() = Unit
}

@Preview(name = "设置首页 · 浅色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun SettingsHomePreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        SettingsHomeScreen(state = previewState, onOpenPage = {})
    }
}

@Preview(name = "设置首页 · 深色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun SettingsHomeDarkPreview() {
    LitTheme(darkTheme = true, dynamicColor = false) {
        SettingsHomeScreen(state = previewState, onOpenPage = {})
    }
}

@Preview(name = "外观分组页", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun SettingsPagePreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        SettingsPageScreen(
            page = SettingsPage.Appearance,
            state = previewState,
            actions = PreviewActions,
        )
    }
}

@Preview(name = "账户分组页", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun SettingsAccountPagePreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        SettingsPageScreen(
            page = SettingsPage.Account,
            state = previewState,
            actions = PreviewActions,
        )
    }
}

@Preview(name = "页面设置", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun SettingsPagesPagePreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        SettingsPageScreen(
            page = SettingsPage.Pages,
            state = previewState,
            actions = PreviewActions,
        )
    }
}
