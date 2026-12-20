package com.luolit.app.feature.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.luolit.app.core.data.support.GithubContributor
import com.luolit.app.core.data.support.GithubContributors
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.model.DavPreset
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * 设置页的公共骨架：标题栏 + 分组列表 + 三个 sheet / 两个确认框。
 *
 * [buildSections] 拿到的是**已经截获了页面意图**的 `actions`：mapper 只会说
 * 「要打开昵称编辑」，页面在这里把它翻成真正的 sheet。
 */
@Composable
internal fun SettingsScaffold(
    title: String,
    state: SettingsUiState,
    actions: SettingsActions,
    modifier: Modifier,
    nowMillis: Long,
    buildSections: (SettingsActions) -> List<SettingsSectionUi>,
) {
    var nicknameEdit by remember { mutableStateOf<String?>(null) }
    var davEdit by remember { mutableStateOf(false) }
    var diagOpen by remember { mutableStateOf(false) }
    var devsOpen by remember { mutableStateOf(false) }
    var licensesOpen by remember { mutableStateOf(false) }
    var announcementOpen by remember { mutableStateOf(false) }
    var confirmLogoutEdu by remember { mutableStateOf(false) }
    var confirmLogoutSso by remember { mutableStateOf(false) }
    var confirmFullLogout by remember { mutableStateOf(false) }
    var confirmDisableKeepAlive by remember { mutableStateOf(false) }

    val context = LocalContext.current
    var pendingEnableReminder by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        // 不论允许还是拒绝都按用户意图开启提醒开关（非强制），并在设置页同步最新权限状态
        val task = pendingEnableReminder
        pendingEnableReminder = null
        task?.invoke()
        actions.refreshNotifyHealth()
    }
    val enableReminderWithOptionalPermission: (() -> Unit) -> Unit = remember(context, notificationPermissionLauncher) {
        { enable ->
            val needsPrompt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            if (needsPrompt) {
                pendingEnableReminder = enable
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                enable()
            }
        }
    }

    // mapper 拿不到页面自己的状态（它必须是纯函数），所以「打开 sheet」这类意图
    // 由页面截下来处理，其余原样转发给 ViewModel。
    val pageActions = remember(actions, enableReminderWithOptionalPermission) {
        PageActions(
            delegate = actions,
            openNickname = { nicknameEdit = it },
            openDav = { davEdit = true },
            openDiag = { diagOpen = true },
            openDevs = { devsOpen = true },
            showLicenses = { licensesOpen = true },
            showAnnouncement = { announcementOpen = true },
            askLogoutEdu = { confirmLogoutEdu = true },
            askLogoutSso = { confirmLogoutSso = true },
            askFullLogout = { confirmFullLogout = true },
            askDisableKeepAlive = { confirmDisableKeepAlive = true },
            enableReminder = enableReminderWithOptionalPermission,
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
        /*
         * 关表 = 只是关掉。
         *
         * 以前这里会调 `davConfigDone()` 顺手触发一次同步，用户只是进去看了眼账号，
         * 云端就被动了。同步只该由「自动同步」（刷新 / 改考试）或手动覆盖触发。
         */
        val closeEditor = { davEdit = false }
        MochiSheet(state = sheetState, onDismiss = closeEditor) {
            MochiSheetHeader(
                title = "WebDAV 配置",
                actions = {
                    MochiButton(
                        onClick = closeEditor,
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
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
                }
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
        message = "将清除教务登录信息与本机已保存的教务凭证。本机缓存的课表与成绩仍可浏览，" +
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
        message = "将清除本机的课表、成绩、校园卡、手动考试数据，以及 WebDAV 配置，" +
            "恢复为初始状态。此操作无法撤销。",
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

    /* ---------------- 保活关闭确认 ---------------- */
    // 默认开着，关闭等于主动放弃自动续会话；再确认一次，避免误触后以为还保活着
    MochiConfirmationDialog(
        visible = confirmDisableKeepAlive,
        onDismissRequest = { confirmDisableKeepAlive = false },
        title = "关闭后台保活？",
        message = "关闭后不再每 15 分钟自动续统一身份会话，校园卡、电费可能更快掉线。确定关闭吗？",
        actions = persistentListOf(
            MochiDialogAction(
                label = "保持开启",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmDisableKeepAlive = false },
            ),
            MochiDialogAction(
                label = "确认关闭",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmDisableKeepAlive = false
                    actions.setKeepAlive(false)
                },
            ),
        ),
    )

    /* ---------------- 网盘数据 ---------------- */
    val remoteStats = state.dav.remoteStats
    MochiConfirmationDialog(
        visible = remoteStats != null,
        onDismissRequest = { actions.dismissRemoteStats() },
        title = "网盘数据",
        message = remoteStats?.joinToString("\n") { "${it.label}  ${it.value}" }.orEmpty(),
        actions = persistentListOf(
            MochiDialogAction(
                label = "关闭",
                role = MochiDialogActionRole.Cancel,
                onClick = { actions.dismissRemoteStats() },
            ),
        ),
    )

    /* ---------------- 开发者 ---------------- */
    if (devsOpen) {
        DevelopersSheet(onDismiss = { devsOpen = false })
    }

    /* ---------------- 开源许可 ---------------- */
    if (licensesOpen) {
        LicensesSheet(onDismiss = { licensesOpen = false })
    }

    /* ---------------- 公告 ---------------- */
    if (announcementOpen) {
        AnnouncementSheet(onDismiss = { announcementOpen = false })
    }

    /*
     * 「发现新版本」的弹层不在这里：它已经统一搬到 `UpdateDialogHost`（挂在外壳层，
     * 与 `DavConflictHost` 同级）。这里原来那份是底部 sheet，点「前往下载」只会跳浏览器，
     * 和新流程（确认 → 应用内下载 → 安装）并存时还会两个弹层一起抢着显示。
     */
}

private sealed interface DeveloperLoad {
    data object Loading : DeveloperLoad
    data class Ready(
        val items: List<GithubContributor>,
        val staleReason: String? = null,
    ) : DeveloperLoad
    data class Failed(val message: String) : DeveloperLoad
}

/**
 * 开发者列表：直接读 GitHub contributors，头像与 login 都从项目数据来。
 *
 * 只有提交邮箱关联了 GitHub 账号的人会出现在这里；Gitee 邮箱的历史作者不会。
 */
@Composable
private fun DevelopersSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cacheDir = remember(context) { context.applicationContext?.cacheDir ?: context.cacheDir }
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Medium))
    LaunchedEffect(Unit) { sheetState.show() }
    var reload by remember { mutableIntStateOf(0) }
    val load by produceState<DeveloperLoad>(DeveloperLoad.Loading, reload) {
        value = DeveloperLoad.Loading
        value = try {
            val result = GithubContributors.load(force = reload > 0, cacheDir = cacheDir)
            DeveloperLoad.Ready(result.items, staleReason = result.staleReason)
        } catch (e: Exception) {
            DeveloperLoad.Failed(e.message ?: "读取失败")
        }
    }

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = "开发者",
            actions = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MochiButton(
                        onClick = { reload++ },
                        enabled = load !is DeveloperLoad.Loading,
                        style = MochiButtonStyle.Text,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Text("刷新")
                    }
                    MochiButton(
                        onClick = onDismiss,
                        style = MochiButtonStyle.Text,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Text("关闭")
                    }
                }
            },
        )
        MochiSheetContent {
            when (val current = load) {
                DeveloperLoad.Loading -> MochiListSection {
                    MochiListRow(title = "正在从 GitHub 读取…")
                }

                is DeveloperLoad.Failed -> MochiListSection {
                    MochiListRow(
                        title = "读取失败",
                        subtitle = current.message,
                        leading = { LitIcon(LitIcons.Warning) },
                    )
                    MochiListRow(
                        title = "重试",
                        leading = { LitIcon(LitIcons.Refresh) },
                        chevron = true,
                        onClick = { reload++ },
                    )
                }

                is DeveloperLoad.Ready -> {
                    if (current.items.isEmpty()) {
                        MochiListSection {
                            MochiListRow(title = "还没有读到贡献者")
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (current.staleReason != null) {
                                MochiListSection {
                                    MochiListRow(
                                        title = "当前显示上次缓存",
                                        subtitle = current.staleReason,
                                        leading = { LitIcon(LitIcons.Warning) },
                                    )
                                }
                            }
                            MochiListSection(header = "按提交数排序") {
                                current.items.forEach { contributor ->
                                    MochiListRow(
                                        title = contributor.login,
                                        subtitle = "${contributor.contributions} 次提交",
                                        leading = { GithubAvatar(contributor, cacheDir) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val avatarCache = LruCache<String, ImageBitmap>(12)

@Composable
private fun GithubAvatar(contributor: GithubContributor, cacheDir: java.io.File?) {
    val bitmap by produceState(
        initialValue = avatarCache.get(contributor.avatarUrl),
        key1 = contributor.avatarUrl,
    ) {
        if (value != null) return@produceState
        val bytes = GithubContributors.fetchAvatarBytes(contributor.avatarUrl, cacheDir = cacheDir)
            ?: return@produceState
        value = withContext(Dispatchers.Default) {
            runCatching {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }?.also { avatarCache.put(contributor.avatarUrl, it) }
    }

    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(MochiTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = contributor.login,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = contributor.login.take(1).uppercase(),
                style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.Bold),
                color = MochiTheme.colorScheme.onPrimaryContainer,
            )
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
    private val openDiag: () -> Unit,
    private val openDevs: () -> Unit,
    private val showLicenses: () -> Unit,
    private val showAnnouncement: () -> Unit,
    private val askLogoutEdu: () -> Unit,
    private val askLogoutSso: () -> Unit,
    private val askFullLogout: () -> Unit,
    private val askDisableKeepAlive: () -> Unit,
    private val enableReminder: (() -> Unit) -> Unit,
) : SettingsActions by delegate {

    override fun editNickname(current: String) = openNickname(current)

    override fun openDavEditor() = openDav()

    override fun openDiagnosticLog() = openDiag()

    override fun openDevelopers() = openDevs()

    override fun openLicenses() = showLicenses()

    override fun openAnnouncement() = showAnnouncement()

    // 退出必须确认：直接转给 delegate 会一点就退，用户没机会后悔
    override fun logoutEdu() = askLogoutEdu()
    override fun logoutSso() = askLogoutSso()

    override fun fullLogout() = askFullLogout()

    // 默认开启的保活，关闭前再确认一次；开启直接生效
    override fun setKeepAlive(on: Boolean) {
        if (on) delegate.setKeepAlive(true) else askDisableKeepAlive()
    }

    // 提醒开启时顺手申请一次通知权限（Android 13+），拒绝也不强制阻断开关
    override fun setClassReminder(on: Boolean) {
        if (on) enableReminder { delegate.setClassReminder(true) } else delegate.setClassReminder(false)
    }

    override fun setPowerLowAlert(on: Boolean) {
        if (on) enableReminder { delegate.setPowerLowAlert(true) } else delegate.setPowerLowAlert(false)
    }

    override fun setCheckinReminder(on: Boolean) {
        if (on) enableReminder { delegate.setCheckinReminder(true) } else delegate.setCheckinReminder(false)
    }
}