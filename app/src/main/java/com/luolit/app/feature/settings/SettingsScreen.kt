package com.luolit.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.icon.LitIconTile
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.model.DavPreset
import com.luolit.app.model.NameMode
import com.luolit.app.model.ThemeMode
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListDisclosure
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold

/**
 * 设置页：账户、外观、提醒、网盘同步、关于、退出。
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
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    actions: SettingsActions,
    modifier: Modifier = Modifier,
    nowMillis: Long = System.currentTimeMillis(),
) {
    var nicknameEdit by remember { mutableStateOf<String?>(null) }
    var davEdit by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmFullLogout by remember { mutableStateOf(false) }

    // mapper 拿不到页面自己的状态（它必须是纯函数），所以「打开 sheet」这类意图
    // 由页面截下来处理，其余原样转发给 ViewModel。
    val pageActions = remember(actions) {
        PageActions(
            delegate = actions,
            openNickname = { nicknameEdit = it },
            openDav = { davEdit = true },
            askLogout = { confirmLogout = true },
            askFullLogout = { confirmFullLogout = true },
        )
    }

    val sections = remember(state, nowMillis, pageActions) {
        SettingsMapper.sections(
            account = state.account,
            appearance = state.appearance,
            notify = state.notify,
            dav = state.dav,
            update = state.update,
            versionName = state.versionName,
            nowMillis = nowMillis,
            actions = pageActions,
        )
    }

    MochiLazyCompactTitleScaffold(
        title = "设置",
        modifier = modifier,
        navigationIcon = { MochiBackButton() },
    ) {
        sections.forEach { section ->
            item(key = "section-${section.key}") {
                MochiListSection(header = section.header, footer = section.footer) {
                    section.rows.forEach { row -> SettingsRowView(row) }
                }
            }
        }
    }

    /* ---------------- 昵称编辑 ---------------- */
    val editingNick = nicknameEdit
    if (editingNick != null) {
        val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Medium))
        LaunchedEffect(editingNick) { sheetState.show() }
        var draft by remember(editingNick) { mutableStateOf(editingNick) }
        MochiSheet(state = sheetState, onDismiss = { nicknameEdit = null }) {
            MochiSheetHeader(
                title = "昵称",
                actions = {
                    MochiButton(
                        onClick = {
                            actions.setNickname(draft)
                            nicknameEdit = null
                        },
                        style = MochiButtonStyle.Text,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Text("保存")
                    }
                },
            )
            MochiSheetContent {
                MochiListSection(footer = "留空则概览显示「同学」。") {
                    MochiListTextFieldRow(
                        value = draft,
                        onValueChange = { draft = it },
                        label = "昵称",
                        placeholder = "例如 小洛",
                    )
                }
            }
        }
    }

    /* ---------------- 网盘配置 ---------------- */
    if (davEdit) {
        val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
        LaunchedEffect(davEdit) { sheetState.show() }
        MochiSheet(state = sheetState, onDismiss = { davEdit = false }) {
            MochiSheetHeader(
                title = "网盘配置",
                actions = {
                    MochiButton(
                        onClick = { davEdit = false },
                        style = MochiButtonStyle.Text,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Text("完成")
                    }
                },
            )
            MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MochiListSection(header = "预设") {
                    MochiChipGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                        DavPreset.entries.forEach { preset ->
                            MochiChip(
                                label = preset.label,
                                selected = state.dav.server == preset.server,
                                onClick = { actions.setDavPreset(preset) },
                            )
                        }
                    }
                }
                MochiListSection(
                    footer = "坚果云的应用密码在「账户信息 → 安全选项」里单独生成，不是登录密码。",
                ) {
                    MochiListTextFieldRow(
                        value = state.dav.server,
                        onValueChange = actions::setDavServer,
                        label = "服务器",
                        placeholder = "https://dav.jianguoyun.com/dav",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    MochiListTextFieldRow(
                        value = state.dav.directory,
                        onValueChange = actions::setDavDirectory,
                        label = "目录",
                        placeholder = "/luolit",
                    )
                    MochiListTextFieldRow(
                        value = state.dav.user,
                        onValueChange = actions::setDavUser,
                        label = "账号",
                        placeholder = "邮箱",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    )
                    // 密码永远不回显：输入框永远是空的，只有 placeholder 提示「已保存」。
                    // 这样「有没有设过」看得见，明文不出现在屏幕上，也不会被截图带走。
                    MochiListTextFieldRow(
                        value = "",
                        onValueChange = actions::setDavPassword,
                        label = "应用密码",
                        placeholder = if (state.dav.hasPassword) "已保存，改了才覆盖" else "在坚果云生成",
                        secure = true,
                    )
                    MochiListTextFieldRow(
                        value = state.dav.file,
                        onValueChange = actions::setDavFile,
                        label = "文件名",
                        placeholder = "luolit-sync.json",
                    )
                }
            }
        }
    }

    /* ---------------- 退出确认 ---------------- */
    // 「退出登录」只退账号、保留缓存，破坏性比「完全退出」小得多，但仍然确认一次：
    // 凭证会被清掉，要重新输密码，是不可撤销的。
    MochiConfirmationDialog(
        visible = confirmLogout,
        onDismissRequest = { confirmLogout = false },
        title = "退出登录？",
        message = "会清掉两个账号的登录信息。本机缓存的课表与成绩仍可浏览，网盘配置保留。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "取消",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmLogout = false },
            ),
            MochiDialogAction(
                label = "退出",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmLogout = false
                    actions.logout()
                },
            ),
        ),
    )
    MochiConfirmationDialog(
        visible = confirmFullLogout,
        onDismissRequest = { confirmFullLogout = false },
        title = "完全退出？",
        message = "会清空本机的课表、成绩、校园卡数据与网盘配置，回到刚装好的样子。这个操作无法撤销。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "取消",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmFullLogout = false },
            ),
            MochiDialogAction(
                label = "完全退出",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmFullLogout = false
                    actions.fullLogout()
                },
            ),
        ),
    )
}

/**
 * 把「打开页面自己的 sheet / 弹确认框」与「转发到 ViewModel」并在一起。
 *
 * mapper 是纯函数、不持有界面状态，但它需要表达「点这一行打开昵称编辑」。
 * 于是页面实现一个 [SettingsActions]，把这类意图截下来自己处理，其余原样转发。
 */
private class PageActions(
    private val delegate: SettingsActions,
    private val openNickname: (String) -> Unit,
    private val openDav: () -> Unit,
    private val askLogout: () -> Unit,
    private val askFullLogout: () -> Unit,
) : SettingsActions by delegate {

    override fun editNickname(current: String) = openNickname(current)

    override fun openDavEditor() = openDav()

    // 退出必须确认：直接转给 delegate 会一点就退，用户没机会后悔
    override fun logout() = askLogout()

    override fun fullLogout() = askFullLogout()
}

/**
 * 一行。
 *
 * 四种行对应 Mochi 的四种写法，直接映射过去，不自己拼卡片。
 */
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
            chevron = true,
        )

        is SettingsRowUi.Info -> MochiListRow(
            title = row.title,
            subtitle = row.subtitle,
            value = row.value,
            leading = { LitIconTile(row.leadingIcon()) },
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
 * 每行左边那个图标块。
 *
 * 按**具体 key** 给，不按分组前缀：账户组里「教务账户」「统一身份」「上次读到数据」
 * 语义不同，都挂一个人像图标等于没给信息（第一版就是按前缀给的，真机上五行同图标）。
 * 图标是**画法**，属于页面；mapper 只决定「有哪些行、说什么话」。
 */
private fun SettingsRowUi.leadingIcon(): String = when (key) {
    "account-who" -> LitIcons.Account
    "account-edu" -> LitIcons.School
    "account-card" -> LitIcons.Card
    "account-last-sync" -> LitIcons.Clock
    "account-login" -> LitIcons.Login
    "appearance-theme" -> LitIcons.Contrast
    "appearance-dynamic" -> LitIcons.Palette
    "appearance-name" -> LitIcons.Badge
    "appearance-nickname" -> LitIcons.Edit
    "notify-class" -> LitIcons.Bell
    "notify-power" -> LitIcons.Power
    "notify-checkin" -> LitIcons.Moon
    "notify-keepalive" -> LitIcons.Heartbeat
    "notify-probe" -> LitIcons.Refresh
    "dav-config" -> LitIcons.Cloud
    "dav-test" -> LitIcons.Link
    // 「自动」两条用方向箭头，手动两条用云+箭头，取回那对不跟上上传撞形状。
    "dav-auto-upload" -> LitIcons.AutoUpload
    "dav-auto-download" -> LitIcons.AutoDownload
    "dav-upload" -> LitIcons.Upload
    "dav-download" -> LitIcons.Download
    "about-update" -> LitIcons.Update
    "about-app" -> LitIcons.Info
    "signout-account" -> LitIcons.SignOut
    "signout-all" -> LitIcons.Warning
    else -> LitIcons.Info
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
    override fun setNameMode(mode: NameMode) = Unit
    override fun editNickname(current: String) = Unit
    override fun setNickname(value: String) = Unit
    override fun setClassReminder(on: Boolean) = Unit
    override fun setPowerLowAlert(on: Boolean) = Unit
    override fun setCheckinReminder(on: Boolean) = Unit
    override fun setKeepAlive(on: Boolean) = Unit
    override fun runProbeNow() = Unit
    override fun refreshNotifyHealth() = Unit
    override fun setDavPreset(preset: DavPreset) = Unit
    override fun setDavServer(value: String) = Unit
    override fun setDavDirectory(value: String) = Unit
    override fun setDavUser(value: String) = Unit
    override fun setDavPassword(value: String) = Unit
    override fun setDavFile(value: String) = Unit
    override fun setDavAutoUpload(on: Boolean) = Unit
    override fun setDavAutoDownload(on: Boolean) = Unit
    override fun openDavEditor() = Unit
    override fun davTest() = Unit
    override fun davUpload() = Unit
    override fun davDownload() = Unit
    override fun davConfirmImport() = Unit
    override fun davCancelImport() = Unit
    override fun davDismissMessage() = Unit
    override fun checkUpdate() = Unit
    override fun dismissUpdate() = Unit
    override fun requestLogin() = Unit
    override fun logout() = Unit
    override fun fullLogout() = Unit
}

@Preview(name = "设置 · 浅色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun SettingsScreenPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        SettingsScreen(state = previewState, actions = PreviewActions)
    }
}

@Preview(name = "设置 · 深色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun SettingsScreenDarkPreview() {
    LitTheme(darkTheme = true, dynamicColor = false) {
        SettingsScreen(state = previewState, actions = PreviewActions)
    }
}