package com.luolit.app.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.model.DavPreset
import com.luolit.app.model.LauncherIcon
import com.luolit.app.model.NameMode
import com.luolit.app.model.ThemeMode
import ui.feice.mochi.basic.Text
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 设置页：账户、外观、提醒、网盘同步、关于、退出。
 *
 * ## 二级菜单
 *
 * 一级页（[SettingsHomeScreen]）只列五个分组入口，每组右侧带一句现状摘要；
 * 点进去是 [SettingsPageScreen]。原先六组一屏平铺时，二十多行里找「改深浅」
 * 要滚两屏，而设置页最常干的就是这一件事。
 *
 * ## 分工
 *
 * 页面只负责**画**。哪些行该出现、显示什么值、副标题说什么，全在 [SettingsMapper]
 * 里算好 —— 那是纯函数，能在 JVM 单测里跑。设置页最容易出的错不是画错，而是
 * **说错话**：开关开着但系统不让发通知、教务活着而统一身份已过期却只写「已登录」。
 * 这类判断必须可测，所以不能留在 Composable 里。
 *
 * ## 编辑动作（昵称、网盘配置）为什么在 sheet 里
 *
 * 列表行高 52dp，输入框要 60dp 以上。塞进列表会把整组的等高节奏打乱
 * （Mochi 的分组卡片是「一行一行等高」排的）。所以行只显示当前值，点开用 sheet 编辑。
 */

/**
 * 设置首页：只列分组入口。
 *
 * 一屏平铺六组、二十多行的话，最常见的两个操作（改深浅、重登）会被淹掉；
 * 分组之后首页只有五行，每组右侧还带一句现状摘要，扫一眼就知道有没有不对的。
 */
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

/**
 * 一个分组页：账户 / 外观 / 提醒 / 网盘 / 关于。
 *
 * 与首页共用 [SettingsRowView] 与 [SettingsMapper]，只是数据来源换成
 * `SettingsMapper.sectionsFor`。编辑类动作（昵称、网盘配置、退出确认）在两边都要能弹，
 * 所以这些 sheet 的宿主放在 [SettingsScaffold] 这一层，页面本身保持无状态。
 */
@Composable
fun SettingsPageScreen(
    page: SettingsPage,
    state: SettingsUiState,
    actions: SettingsActions,
    modifier: Modifier = Modifier,
    nowMillis: Long = System.currentTimeMillis(),
) {
    // 诊断页的日志在磁盘上，进来才读一次。`key` 用 page：
    // 从别的分组页切过来、或者退出再进，都会重读 —— 否则看到的是上次那份。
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

/**
 * 设置页：账户、外观、提醒、网盘同步、关于、退出（一屏平铺版）。
 *
 * 保留给 `@Preview` 和「一次性看全」的场景；真正的一级入口是 [SettingsHomeScreen]
 * 加 [SettingsPageScreen] 的二级结构。
 */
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

/**
 * 把 Gitee Release 的 Markdown 更新说明清洗成可读的纯文本段落，
 * 去掉 `##`、`**`、`` ` `` 与分割线等原始标记，方便在更新弹窗里直接阅读。
 */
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



/* ---------------- 预览 ---------------- */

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
    override fun setEduRefreshOn(on: Boolean) = Unit
    override fun setEduRefreshMinutes(minutes: Int) = Unit
    override fun setCardRefreshOn(on: Boolean) = Unit
    override fun setCardRefreshMinutes(minutes: Int) = Unit
    override fun moveOverviewSection(section: com.luolit.app.feature.overview.OverviewSection, up: Boolean) = Unit
    override fun setOverviewSectionVisible(
        section: com.luolit.app.feature.overview.OverviewSection,
        visible: Boolean,
    ) = Unit

    override fun resetOverview() = Unit
    override fun setPageVisible(page: com.luolit.app.model.NavPage, visible: Boolean) = Unit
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
    override fun setDavFile(value: String) = Unit
    override fun setDavAutoUpload(on: Boolean) = Unit
    override fun setSyncItem(item: com.luolit.app.core.data.sync.SyncItem, on: Boolean) = Unit
    override fun toggleDavScopeExpanded() = Unit
    override fun inspectRemote() = Unit
    override fun dismissRemoteStats() = Unit
    override fun openDavEditor() = Unit
    override fun davTest() = Unit
    override fun davConfigDone() = Unit
    override fun davUpload() = Unit
    override fun davDownload() = Unit
    override fun davUseLocal() = Unit
    override fun davUseRemote() = Unit
    override fun davOpenMerge() = Unit
    override fun davCancelPending() = Unit
    override fun davCloseMerge() = Unit
    override fun davMergeWithLocalPrefs() = Unit
    override fun davMergeWithRemotePrefs() = Unit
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
    override fun dismissUpdate() = Unit
    override fun requestLogin() = Unit
    override fun bindCard() = Unit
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