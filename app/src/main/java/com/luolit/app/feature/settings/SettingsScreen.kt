package com.luolit.app.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIconTile
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.model.DavPreset
import com.luolit.app.model.NameMode
import com.luolit.app.model.ThemeMode
import com.luolit.app.model.UpdateUiState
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
import ui.feice.mochi.theme.MochiTheme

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

/**
 * 设置页的公共骨架：标题栏 + 分组列表 + 三个 sheet / 两个确认框。
 *
 * [buildSections] 拿到的是**已经截获了页面意图**的 `actions`：mapper 只会说
 * 「要打开昵称编辑」，页面在这里把它翻成真正的 sheet。
 */
@Composable
private fun SettingsScaffold(
    title: String,
    state: SettingsUiState,
    actions: SettingsActions,
    modifier: Modifier,
    nowMillis: Long,
    buildSections: (SettingsActions) -> List<SettingsSectionUi>,
) {
    var nicknameEdit by remember { mutableStateOf<String?>(null) }
    var davEdit by remember { mutableStateOf(false) }
    var ssoEdit by remember { mutableStateOf(false) }
    var eduEdit by remember { mutableStateOf(false) }
    var diagOpen by remember { mutableStateOf(false) }
    var confirmLogoutEdu by remember { mutableStateOf(false) }
    var confirmLogoutSso by remember { mutableStateOf(false) }
    var confirmFullLogout by remember { mutableStateOf(false) }

    // mapper 拿不到页面自己的状态（它必须是纯函数），所以「打开 sheet」这类意图
    // 由页面截下来处理，其余原样转发给 ViewModel。
    val pageActions = remember(actions) {
        PageActions(
            delegate = actions,
            openNickname = { nicknameEdit = it },
            openDav = { davEdit = true },
            openSso = { ssoEdit = true },
            openEdu = { eduEdit = true },
            openDiag = { diagOpen = true },
            askLogoutEdu = { confirmLogoutEdu = true },
            askLogoutSso = { confirmLogoutSso = true },
            askFullLogout = { confirmFullLogout = true },
        )
    }

    val sections = remember(state, nowMillis, pageActions) { buildSections(pageActions) }

    // 用户可能刚从系统设置页回来（开了通知权限、把应用加进白名单）。不重读的话页脚
    // 还写着「还差通知权限」—— 那是新的谎话，和 D16 原本的问题一样糟。
    // ON_RESUME 在首次进入时也会触发一次，正好把冷启动后的状态对平。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { actions.refreshNotifyHealth() }

    MochiLazyCompactTitleScaffold(
        title = title,
        modifier = modifier,
        navigationIcon = { MochiBackButton() },
    ) {
        sectionsItems(sections)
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
                MochiListSection {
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
        // 密码框必须是**受控且会累积**的输入：以前这里写死 `value = ""`，
        // 结果每敲一个字符就被重置回空 —— 界面上连圆点都不出现，落盘的只有最后一个字符。
        // 「不回显明文」要的是「关掉这张 sheet 后不留在屏幕上」，不是「输入时看不见自己打的字」。
        var davPassDraft by remember { mutableStateOf("") }
        MochiSheet(state = sheetState, onDismiss = { davEdit = false }) {
            MochiSheetHeader(
                title = "WebDAV 配置",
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
                    footer = "使用应用密码，不是登录密码。",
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
                    // 密码输入过程中显示圆点，关掉 sheet 后草稿随 composition 一起丢弃，
                    // 屏幕上不会留下明文；是否已保存只看 placeholder（hasPassword）。
                    MochiListTextFieldRow(
                        value = davPassDraft,
                        onValueChange = {
                            davPassDraft = it
                            actions.setDavPassword(it)
                        },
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

    /* ---------------- 教务凭证 ---------------- */
    // 与下面统一身份那张 sheet 是**两张、两个 Scope**。合成一张会让人以为填一次
    // 两个账户都存上了 —— 而它们连账号都不一定是同一个。
    //
    // 这张 sheet 与统一身份那张有一处实质差别：**保存时会当场登录验证**。
    // 教务是图片验证码，本地 OCR 能跑完，所以密码错了这里立刻会红；统一身份只能
    // 存着等掉线那天才知道。`busy` 覆盖的就是这一两秒。
    if (eduEdit) {
        val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Medium))
        LaunchedEffect(eduEdit) { sheetState.show() }
        var account by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        // 只有**点过保存**才考虑自动关窗。不能用「enabled && 没报错」判断：
        // 本来就有凭证时 enabled 一直是 true，用户一开窗、刚输入学号就会被判定
        // 「保存成功」而关掉，看起来像是输入框自己跑了。
        //
        // 还要先见过 `busy = true`：点击之后 StateFlow 的更新是异步的，LaunchedEffect
        // 可能先跑一次那时 busy 仍是 false，于是当场就把窗关了。
        var submitting by remember { mutableStateOf(false) }
        var sawBusy by remember { mutableStateOf(false) }
        LaunchedEffect(state.account.edu.busy, state.account.edu.error) {
            if (!submitting) return@LaunchedEffect
            if (state.account.edu.busy) {
                sawBusy = true
                return@LaunchedEffect
            }
            if (!sawBusy) return@LaunchedEffect
            if (state.account.edu.error == null) eduEdit = false
            submitting = false
            sawBusy = false
        }
        MochiSheet(state = sheetState, onDismiss = { eduEdit = false }) {
            MochiSheetHeader(
                title = "教务凭证",
                actions = {
                    MochiButton(
                        onClick = {
                            submitting = true
                            actions.saveEduCredentials(account, password)
                        },
                        style = MochiButtonStyle.Text,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        enabled = account.isNotBlank() && password.isNotBlank() && !state.account.edu.busy,
                    ) {
                        Text(if (state.account.edu.busy) "验证中…" else "保存")
                    }
                },
            )
            MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MochiListSection(
                    footer = "用 Android Keystore 加密存在本机，不上传、不同步到网盘。",
                ) {
                    MochiListTextFieldRow(
                        value = account,
                        onValueChange = { account = it },
                        label = "学号",
                        placeholder = "教务系统的账号",
                    )
                    MochiListTextFieldRow(
                        value = password,
                        onValueChange = { password = it },
                        label = "密码",
                        placeholder = "教务系统的密码",
                        secure = true,
                    )
                }
                // 失败原因（密码错、验证码没过、网络不通）直接摊在这里：
                // 列表页那一行只在一屏之下，用户在 sheet 里看不到
                state.account.edu.error?.takeIf { it.isNotBlank() }?.let { message ->
                    Text(
                        text = message,
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                Text(
                    text = "保存时会先登录一次验证密码。",
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }

    /* ---------------- 统一身份凭证 ---------------- */
    // 为什么这两格要存在：保活能续住「TGC 2 小时闲置」那道窗，但 `TGC` 有
    // **8 小时绝对上限**，换票延长不了。隔天打开必然失效，那时只有重新输密码。
    // 存了凭证，`CasAutoAuth` 才能自己填表过滑块把它捞回来。
    if (ssoEdit) {
        val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Medium))
        LaunchedEffect(ssoEdit) { sheetState.show() }
        // 账号密码只在这次 sheet 里，关掉即弃。密码永远不回显 ——
        // 「有没有存过」看上面那行的 value，「明文不出现在屏幕上」是另一件事。
        var account by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        MochiSheet(state = sheetState, onDismiss = { ssoEdit = false }) {
            MochiSheetHeader(
                title = "统一身份凭证",
                actions = {
                    MochiButton(
                        onClick = {
                            actions.saveSsoCredentials(account, password)
                            ssoEdit = false
                        },
                        style = MochiButtonStyle.Text,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        enabled = account.isNotBlank() && password.isNotBlank(),
                    ) {
                        Text("保存")
                    }
                },
            )
            MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MochiListSection(
                    footer = "用 Android Keystore 加密存在本机，不上传、不同步到网盘。",
                ) {
                    MochiListTextFieldRow(
                        value = account,
                        onValueChange = { account = it },
                        label = "学号",
                        placeholder = "统一身份认证的账号",
                    )
                    MochiListTextFieldRow(
                        value = password,
                        onValueChange = { password = it },
                        label = "密码",
                        placeholder = "统一身份认证的密码",
                        secure = true,
                    )
                }
                // 保存成功不会自动关窗之外再提示（`SsoController` 自己会 toast），
                // 失败信息由 account.sso.error 走列表里那一行
                Text(
                    text = "遇到动态码会自动停手，需要手动登录。",
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }

    /* ---------------- 诊断日志 ---------------- */
    // 日志可能有几千行，整份塞进列表会把设置页撑爆；这里只给最近 200 行，
    // 而且是**新的在上** —— 用户打开这一页是为了看「刚才那一下怎么了」。
    // 想拿完整那份用「复制全部日志」，那个走剪贴板。
    if (diagOpen) {
        val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
        LaunchedEffect(diagOpen) { sheetState.show() }
        val tail = state.diagnostic.logTail
        MochiSheet(state = sheetState, onDismiss = { diagOpen = false }) {
            MochiSheetHeader(
                title = "诊断日志",
                actions = {
                    MochiButton(
                        onClick = { actions.copyDiagnosticLog() },
                        style = MochiButtonStyle.Text,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Text("复制全部")
                    }
                },
            )
            MochiSheetContent(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tail.isEmpty()) {
                    Text(
                        text = "还没有记录。",
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                } else {
                    Text(
                        text = "最近 ${tail.size} 行，新的在上",
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    // 等宽字体：日志的对齐靠空格，用正文字体会读成一片
                    Text(
                        text = tail.joinToString("\n"),
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }

    /* ---------------- 退出确认 ---------------- */
    // 两个账号分开退，各自确认一次：只退教务不该把统一身份也一起带走。
    // 都保留本机缓存与 WebDAV 配置，破坏性比「完全退出」小得多。
    MochiConfirmationDialog(
        visible = confirmLogoutEdu,
        onDismissRequest = { confirmLogoutEdu = false },
        title = "退出教务账户？",
        message = "将清除教务登录信息并关闭教务自动登录。本机缓存的课表与成绩仍可浏览，" +
            "统一身份与校园卡不受影响。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "取消",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmLogoutEdu = false },
            ),
            MochiDialogAction(
                label = "退出",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmLogoutEdu = false
                    actions.logoutEdu()
                },
            ),
        ),
    )
    MochiConfirmationDialog(
        visible = confirmLogoutSso,
        onDismissRequest = { confirmLogoutSso = false },
        title = "退出统一身份账户？",
        message = "将清除统一身份登录信息、密码与校园卡、寝室电费、澡堂、查寝数据。" +
            "教务账号不受影响。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "取消",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmLogoutSso = false },
            ),
            MochiDialogAction(
                label = "退出",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmLogoutSso = false
                    actions.logoutSso()
                },
            ),
        ),
    )
    MochiConfirmationDialog(
        visible = confirmFullLogout,
        onDismissRequest = { confirmFullLogout = false },
        title = "完全退出？",
        message = "将清除本机的课表、成绩、校园卡数据与 WebDAV 配置，恢复为初始状态。此操作无法撤销。",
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

    /* ---------------- 网盘导入确认 ---------------- */
    // 这一层是迁移时丢的：download() 一直会把 pendingImport 挂上，而「确认」的入口
    // 一个都没有（接口、ViewModel 实现、预览空实现都在，就是没人调），于是
    // 「从网盘取回」永远停在「已准备好导入」——数据不落盘，用户还以为已经取回了。
    // 弹层放在 Scaffold 这一层，是为了让首页和二级页都能弹出来。
    val importPlan = state.dav.pendingImport
    MochiConfirmationDialog(
        visible = importPlan != null,
        onDismissRequest = { actions.davCancelImport() },
        title = "导入网盘数据？",
        message = state.dav.pendingImportMessage,
        actions = persistentListOf(
            MochiDialogAction(
                label = "取消",
                role = MochiDialogActionRole.Cancel,
                onClick = { actions.davCancelImport() },
            ),
            MochiDialogAction(
                label = "导入",
                role = MochiDialogActionRole.Destructive,
                onClick = { actions.davConfirmImport() },
            ),
        ),
    )

    /* ---------------- 发现新版本确认 ---------------- */
    // 检查到新版本时弹出详情并给出直接下载按钮；关掉对话框不清空 update 状态，
    // 列表里的「有新版本」行仍然保留，点它同样可以直接跳转下载页面。
    val availableUpdate = (state.update as? UpdateUiState.Available)?.info
    var dismissedUpdateVersion by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(availableUpdate?.version) {
        if (availableUpdate == null) dismissedUpdateVersion = null
    }
    MochiConfirmationDialog(
        visible = availableUpdate != null && dismissedUpdateVersion != availableUpdate.version,
        onDismissRequest = {
            availableUpdate?.let { dismissedUpdateVersion = it.version }
        },
        title = availableUpdate?.let { "发现新版本 ${it.version}" } ?: "发现新版本",
        message = availableUpdate?.notes?.ifBlank { null } ?: "将通过系统浏览器打开新版本下载页面。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "暂不更新",
                role = MochiDialogActionRole.Cancel,
                onClick = {
                    availableUpdate?.let { dismissedUpdateVersion = it.version }
                    actions.dismissUpdate()
                },
            ),
            MochiDialogAction(
                label = "前往下载",
                role = MochiDialogActionRole.Primary,
                onClick = {
                    availableUpdate?.let { dismissedUpdateVersion = it.version }
                    actions.downloadUpdate()
                },
            ),
        ),
    )
}

/**
 * 把分组画成 `LazyListScope` 里的一串 item。
 *
 * 抽出来是因为**首页和五个分组页用的是同一套渲染**（`MochiLazyCompactTitleScaffold`
 * 的正文是 `LazyListScope`，不是 `ColumnScope`，没法拿普通 Composable 复用）。
 */
private fun LazyListScope.sectionsItems(sections: List<SettingsSectionUi>) {
    sections.forEach { section ->
        item(key = "section-${section.key}") {
            MochiListSection(header = section.header, footer = section.footer) {
                section.rows.forEach { row -> SettingsRowView(row) }
            }
        }
    }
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
    private val openSso: () -> Unit,
    private val openEdu: () -> Unit,
    private val openDiag: () -> Unit,
    private val askLogoutEdu: () -> Unit,
    private val askLogoutSso: () -> Unit,
    private val askFullLogout: () -> Unit,
) : SettingsActions by delegate {

    override fun editNickname(current: String) = openNickname(current)

    override fun openDavEditor() = openDav()

    override fun openSsoCredentialEditor() = openSso()

    override fun openEduCredentialEditor() = openEdu()

    override fun openDiagnosticLog() = openDiag()

    // 退出必须确认：直接转给 delegate 会一点就退，用户没机会后悔
    override fun logoutEdu() = askLogoutEdu()
    override fun logoutSso() = askLogoutSso()

    override fun fullLogout() = askFullLogout()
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
    // 自动登录只有两个开关：脉搏表示「掉线了会自己再登」。
    "account-edu-auto" -> LitIcons.Heartbeat
    "account-sso-auto" -> LitIcons.Heartbeat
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
    "overview-semester" -> LitIcons.Grades
    "overview-thisweek" -> LitIcons.Schedule
    "overview-reset" -> LitIcons.Refresh
    "notify-class" -> LitIcons.Bell
    "notify-power" -> LitIcons.Power
    "notify-checkin" -> LitIcons.Moon
    "notify-keepalive" -> LitIcons.Heartbeat
    "notify-probe" -> LitIcons.Refresh
    // 自动刷新：教务用学校图标，校园卡用卡图标 —— 与账户组同一套语义，
    // 免得「教务」在两处是两个形状
    "refresh-edu" -> LitIcons.School
    "refresh-edu-interval" -> LitIcons.Clock
    "refresh-card" -> LitIcons.Card
    "refresh-card-interval" -> LitIcons.Clock
    "dav-config" -> LitIcons.Cloud
    "dav-test" -> LitIcons.Link
    // 「自动」两条用方向箭头，手动两条用云+箭头，取回那对不跟上上传撞形状。
    "dav-auto-upload" -> LitIcons.AutoUpload
    "dav-auto-download" -> LitIcons.AutoDownload
    "dav-upload" -> LitIcons.Upload
    "dav-download" -> LitIcons.Download
    "about-update" -> LitIcons.Update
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
    "signout-edu" -> LitIcons.SignOut
    "signout-sso" -> LitIcons.SignOut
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

    override fun setThemeSeed(argb: Long) = Unit
    override fun setGlass(on: Boolean) = Unit
    override fun setNameMode(mode: NameMode) = Unit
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
    override fun setDavAutoDownload(on: Boolean) = Unit
    override fun openDavEditor() = Unit
    override fun davTest() = Unit
    override fun davUpload() = Unit
    override fun davDownload() = Unit
    override fun davConfirmImport() = Unit
    override fun davCancelImport() = Unit
    override fun checkUpdate() = Unit
    override fun downloadUpdate() = Unit
    override fun dismissUpdate() = Unit
    override fun requestLogin() = Unit
    override fun bindCard() = Unit
    override fun openSsoCredentialEditor() = Unit
    override fun saveSsoCredentials(account: String, password: String) = Unit
    override fun setSsoAutoLogin(on: Boolean) = Unit
    override fun openEduCredentialEditor() = Unit
    override fun saveEduCredentials(account: String, password: String) = Unit
    override fun setEduAutoLogin(on: Boolean) = Unit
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