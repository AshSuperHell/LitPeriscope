package com.luolit.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.data.ImportPlan
import com.luolit.app.data.SyncMerge
import com.luolit.app.data.WebDav
import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.FontScale
import com.luolit.app.ui.theme.LocalExtraColors
import com.luolit.app.ui.theme.ThemeId
import com.luolit.app.ui.theme.ThemeMode
import com.luolit.app.ui.theme.cardBackground
import com.luolit.app.ui.theme.swatchColor
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val APP_VERSION: String = "v" + com.luolit.app.BuildConfig.VERSION_NAME
private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * 设置页：**一级菜单点击整页跳转到二级页**（二级页不带返回按钮，用系统返回）。
 *
 * | 一级入口 | 点击后 |
 * |---|---|
 * | 账户管理 / 界面 / WebDAV 配置 / 帮助 / 关于 | **整页跳转**到二级页 |
 *
 * | 二级页里的控件 | 交互 |
 * |---|---|
 * | 主题模式（跟随系统/浅色/深色） | **左右滑动**切换 |
 * | 亮色配色 / 深色配色 | **点击原地向下伸展**出所有色卡 |
 * | Dock 栏 / 字号 | **点击原地向下伸展** |
 *
 * 展开 ≠ 二级菜单跳转。展开是二级页里的**局部交互**。
 */
/**
 * 设置类页面（含二级页）共用的列宽。
 *
 * 平板上把表单铺满 1200dp 有三个坏处：一行字太长要摆头、右侧的开关离左边文字一米远、
 * 输入框像一条横幅。Material 对表单类内容给的建议是 ≤ 840dp，这里取令牌里的 860dp。
 * **顺序不能反**：先 widthIn 夹上限，再 fillMaxWidth 顶到上限。
 */
private val SettingsColumn = Modifier.widthIn(max = Dim.contentMax).fillMaxWidth()

@Composable
fun SettingsScreen(
    state: UiState,
    vm: TaskViewModel,
    onLogin: () -> Unit,
    wide: Boolean,
    /** 设置页是否当前可见。离开后置 false，回来时从一级菜单开始。 */
    isCurrent: Boolean = true,
) {
    // 所有二级页共用同一列宽：平板上铺满整屏的输入框与菜单行既难读也难看。
    // 先 widthIn 夹上限、再 fillMaxWidth 顶到上限（顺序反了 fillMaxWidth 会把
    // 最小宽度也写成整屏，widthIn 就没作用了）。
    val widthModifier = SettingsColumn
    var detail by remember { mutableStateOf<SettingsDetail?>(null) }
    val context = LocalContext.current

    // **不记忆位置**：切到别的页面再回来，一律从一级菜单开始。
    // 五个页面常驻组合（HorizontalPager beyondViewportPageCount = 页数），
    // remember 不会因切走而销毁，所以离开时显式清掉 detail。
    androidx.compose.runtime.LaunchedEffect(isCurrent) {
        if (!isCurrent) detail = null
    }

    /**
     * 二级页**返回到上一级菜单**（一级菜单），不是退出到桌面。
     *
     * 用 `BackHandler` 拦截系统返回：详情页打开时返回 = 关详情，一级菜单时返回 =
     * 退出 App（让系统自然处理）。这与「二级菜单」的直觉一致 —— 用户从一级菜单
     * 点进来，返回就该回到一级菜单。
     */
    androidx.activity.compose.BackHandler(enabled = detail != null) {
        detail = null
    }

    when (val d = detail) {
        SettingsDetail.Accounts -> AccountsSection(state, vm, onLogin, wide) { detail = null }
        SettingsDetail.Interface -> InterfaceSection(state, vm, wide) { detail = null }
        SettingsDetail.WebDav -> WebDavSection(state, vm, wide) { detail = null }
        SettingsDetail.UpdateTime -> UpdateTimeSection(state, vm, wide) { detail = null }
        // 帮助页内容来自 Gitee（见 HelpDoc），不再是写死的四段话
        SettingsDetail.Help -> HelpScreen(wide = wide, widthModifier = widthModifier) { detail = null }
        SettingsDetail.Version -> VersionSection(state, vm, wide, context = context) { detail = null }
        null -> SettingsHome(state, wide, widthModifier) { detail = it }
    }
}

private enum class SettingsDetail {
    Accounts, Interface, WebDav, UpdateTime, Help, Version,
}

@Composable
private fun SettingsHome(
    state: UiState,
    wide: Boolean,
    widthModifier: Modifier = SettingsColumn,
    onDetail: (SettingsDetail) -> Unit,
) {
    // 每次进入「设置」都从一级菜单开始，不记住上一次停在哪个二级页。
    // detail 状态在 SettingsScreen 里用 remember 持有，切走再回来会重组 → 归零。
    PageScaffold(title = "设置", wide = wide) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = Dim.gap, bottom = Dim.listBottom + LocalDockSpace.current),
            // 分组之间 24dp（原来是 16dp）：行本身加高后，组与组挨着看还是连成一片
            verticalArrangement = Arrangement.spacedBy(Dim.xl),
        ) {
            // ── 第一组：同步状态（灰色字标题 + 白色衬托，保持原样）──
            item {
                SettingsSection("同步状态", widthModifier) {
                    // 三种「看不到数据」的原因分开写，不再统一叫「已失效」：
                    //  - 登录已失效 = 服务端把 cookie 判掉了（故障，红色）
                    //  - 未登录 = 本机没有登录数据（主动退出 / 从没登录，灰色）
                    //  - 已登录 = 正常
                    // 之前把 readOnly 一律说成「已失效」，用户退出登录后看到这四个字，
                    // 以为自己被踢下线了。
                    StatusLine("教务账户", when {
                        state.readOnly && state.everExpired -> "登录已失效"
                        state.readOnly -> "未登录"
                        state.phase == Phase.NeedLogin -> "未登录"
                        else -> state.snapshot?.user?.name?.ifBlank { "已登录" } ?: "已登录"
                    }, when {
                        state.readOnly && state.everExpired -> Level.Bad
                        state.readOnly -> Level.None
                        else -> Level.Ok
                    })
                    HLine()
                    StatusLine("智慧洛理账户", when {
                        state.card.bound -> "已绑定"
                        state.card.hasBalance -> "登录已失效"
                        else -> "未绑定"
                    }, when {
                        state.card.bound -> Level.Ok
                        state.card.hasBalance -> Level.Bad
                        else -> Level.None
                    })
                    HLine()
                    StatusLine("WebDAV", when {
                        state.dav.busy -> "同步中…"
                        state.dav.lastAt > 0L -> "上次 ${formatTime(state.dav.lastAt)}"
                        state.dav.configured -> "已配置"
                        else -> "未配置"
                    }, if (state.dav.configured) Level.Ok else Level.None)
                }
            }

            // ── 第二组：数据管理（灰色字标题）──
            // 4 个连续白色块，无额外解释文字，点击跳转二级页
            item {
                GroupLabel("数据管理")
                Column(
                    modifier = widthModifier
                        .clip(Dim.cardShape)
                        .background(cardBackground())
                        .border(1.dp, LocalExtraColors.current.hairline, Dim.cardShape),
                ) {
                    NavRow("账户管理", "") { onDetail(SettingsDetail.Accounts) }
                    HLine()
                    NavRow("界面设置", "") { onDetail(SettingsDetail.Interface) }
                    HLine()
                    NavRow("WebDAV 配置", "") { onDetail(SettingsDetail.WebDav) }
                    HLine()
                    NavRow("更新时间", "") { onDetail(SettingsDetail.UpdateTime) }
                }
            }

            // ── 第三组：关于（灰色字标题）──
            item {
                GroupLabel("关于")
                Column(
                    modifier = widthModifier
                        .clip(Dim.cardShape)
                        .background(cardBackground())
                        .border(1.dp, LocalExtraColors.current.hairline, Dim.cardShape),
                ) {
                    NavRow("帮助文档", "来自 Gitee · 在线更新") { onDetail(SettingsDetail.Help) }
                    HLine()
                    NavRow("版本信息", "") { onDetail(SettingsDetail.Version) }
                }
            }
        }
    }
}

/** 分组的灰色小标题（在白色衬托卡片之外）。 */
@Composable
private fun GroupLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = Dim.xs, bottom = Dim.md),
    )
}

/* ------------------------------------------------------------------ */
/* 二级页：账户管理                                                    */
/* ------------------------------------------------------------------ */

@Composable
private fun AccountsSection(
    state: UiState,
    vm: TaskViewModel,
    onLogin: () -> Unit,
    wide: Boolean,
    widthModifier: Modifier = SettingsColumn,
    onBack: () -> Unit,
) {
    DetailScaffold("账户管理", wide, onBack) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = Dim.md, bottom = Dim.listBottom + LocalDockSpace.current),
            verticalArrangement = Arrangement.spacedBy(Dim.gap),
        ) {
            item {
                SettingsSection("教务账户", widthModifier) {
                    val user = state.snapshot?.user
                    // 与「智慧洛理账户」同构：SettingRow（主信息 + 右侧动作）+ 底部状态行。
                    // 之前教务用「头像行 + 一排按钮」、一卡通用 SettingRow，两个卡片长得不一样。
                    SettingRow(
                        title = user?.name?.ifBlank { "未登录" } ?: "未登录",
                        description = user?.id?.ifBlank { "—" } ?: "—",
                    ) {
                        // 右侧动作只有一个：没登录（或只读）时是「登录」；登录着且有效时
                        // **不放按钮** —— 退出登录在下面的状态行里，和「解绑」同构。
                        if (state.readOnly || state.phase == Phase.NeedLogin) {
                            CompactAction(text = "登录", tone = ButtonTone.Solid, onClick = onLogin)
                        }
                    }
                    HLine()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = Dim.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            when {
                                state.readOnly && state.everExpired -> "登录已失效 · 只读浏览"
                                state.readOnly -> "未登录 · 正在浏览缓存"
                                state.phase == Phase.NeedLogin -> "未登录"
                                else -> "已登录"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.readOnly && state.everExpired) MaterialTheme.colorScheme.error else LocalExtraColors.current.muted,
                        )
                        Spacer(Modifier.weight(1f))
                        // 「退出登录」只在真的登录着时出现。退出后 cookie 已清、readOnly=true，
                        // 这个按钮就消失 —— 不该出现「已退出还显示退出按钮」的逻辑破绽。
                        if (state.phase != Phase.NeedLogin && !state.readOnly) {
                            CompactAction(text = "退出登录", tone = ButtonTone.Danger, onClick = { vm.logout() })
                        }
                    }
                }
            }
            item {
                SettingsSection("智慧洛理账户", widthModifier) {
                    val card = state.card
                    SettingRow(
                        title = if (card.hasBalance) "余额 ${card.balance} 元" else "未绑定",
                        description = if (card.hasBalance) cardDetailLabel(card) else "校园卡余额、卡号、有效期",
                    ) {
                        when {
                            card.busy -> CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            !card.bound -> CompactAction(text = if (card.hasBalance) "重新绑定" else "绑定", onClick = { vm.requestCardBind() })
                            else -> CompactAction(text = "刷新", onClick = { vm.refreshCard() })
                        }
                    }
                    if (card.bound || card.hasBalance) {
                        HLine()
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = Dim.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(cardTimeLabel(card), style = MaterialTheme.typography.labelSmall, color = LocalExtraColors.current.muted)
                            Spacer(Modifier.weight(1f))
                            CompactAction(text = "解绑", tone = ButtonTone.Danger, onClick = { vm.unbindCard() })
                        }
                    }
                }
            }
            // 最下面：完全退出（清登录信息 + 本地数据 + 网盘配置，回初始登录页）
            item {
                Spacer(Modifier.height(Dim.section))
                Column(
                    modifier = widthModifier
                        .clip(Dim.cardShape)
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.06f))
                        .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.22f), Dim.cardShape)
                        .padding(horizontal = Dim.cardPad, vertical = Dim.md),
                ) {
                    Text(
                        "完全退出",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(Dim.xs))
                    Text(
                        "清除登录信息和本地数据，并回到初始登录页面",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Dim.md))
                    // 右对齐的紧凑按钮：满宽的红色实心块在这张卡里就是一条「红横幅」，
                    // 看着像警告色块而不是按钮，也和上面两处形态不统一
                    CompactAction(
                        text = "完全退出",
                        tone = ButtonTone.Danger,
                        onClick = { vm.fullLogout() },
                        modifier = Modifier.align(Alignment.End),
                    )
                }
            }
        }
    }
}

/**
 * 紧凑的文字操作按钮：比 [ActionButton] 矮一截、字号小一号，用在账户卡片里。
 *
 * 账户管理页之前用两个 `ActionButton` 平分整行（`weight(1f)` + `controlMinHeight`），
 * 在 115% 字号下被撑成两大块色块，很笨重。这个版本只包内容、留细圆角和细边。
 */
@Composable
private fun CompactAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: ButtonTone = ButtonTone.Neutral,
) {
    val extra = LocalExtraColors.current
    val (bg, fg, stroke) = when (tone) {
        ButtonTone.Solid -> Triple(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, Color.Transparent)
        ButtonTone.Danger -> Triple(MaterialTheme.colorScheme.error.copy(alpha = 0.12f), MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.error.copy(alpha = 0.28f))
        ButtonTone.Neutral -> Triple(extra.cardAlt, MaterialTheme.colorScheme.onSurface, extra.hairline)
    }
    Box(
        modifier = modifier
            .clip(Dim.innerShape)
            .background(bg)
            .border(1.dp, stroke, Dim.innerShape)
            .hapticClickable(onClick = onClick)
            .padding(horizontal = Dim.md, vertical = Dim.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
        )
    }
}

/* ------------------------------------------------------------------ */
/* 二级页：界面（个性化 + 页面设置）                                   */
/* ------------------------------------------------------------------ */

@Composable
private fun InterfaceSection(
    state: UiState,
    vm: TaskViewModel,
    wide: Boolean,
    widthModifier: Modifier = SettingsColumn,
    onBack: () -> Unit,
) {
    DetailScaffold("界面", wide, onBack) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = Dim.md, bottom = Dim.listBottom + LocalDockSpace.current),
            verticalArrangement = Arrangement.spacedBy(Dim.gap),
        ) {
            item {
                SettingsSection("个性化", widthModifier) {
                    // 主题模式：**左右滑动切换**
                    FieldLabel("主题模式")
                    SwipeableSelector(
                        options = ThemeMode.entries.map { it.label },
                        selectedIndex = ThemeMode.entries.indexOf(state.theme.mode),
                        onSelect = { vm.setThemeMode(ThemeMode.entries[it]) },
                    )
                    Spacer(Modifier.height(Dim.gap))

                    // 亮色配色：**点击原地向下伸展**
                    ExpandableRow(
                        title = "亮色配色",
                        detail = state.theme.light.label,
                    ) {
                        ThemePicker(
                            themes = ThemeId.lightThemes,
                            selected = state.theme.light,
                            onPick = { vm.pickTheme(it) },
                        )
                    }
                    Spacer(Modifier.height(Dim.gap))

                    // 深色配色：**点击原地向下伸展**
                    ExpandableRow(
                        title = "深色配色",
                        detail = state.theme.dark.label,
                    ) {
                        ThemePicker(
                            themes = ThemeId.darkThemes,
                            selected = state.theme.dark,
                            onPick = { vm.pickTheme(it) },
                        )
                    }
                    Spacer(Modifier.height(Dim.gap))

                    // Dock 栏：**点击原地向下伸展**
                    ExpandableRow(
                        title = "Dock 栏样式",
                        detail = state.dockStyle.label,
                    ) {
                        DockPicker(
                            style = state.dockStyle,
                            onPick = { vm.setDockStyle(it) },
                        )
                    }
                    Spacer(Modifier.height(Dim.gap))

                    // 字号：**点击原地向下伸展**
                    ExpandableRow(
                        title = "字号",
                        detail = "${(state.fontScale.scale * 100).toInt()}%",
                    ) {
                        FontPicker(
                            scale = state.fontScale,
                            onPick = { vm.setFontScale(it) },
                        )
                    }
                    Spacer(Modifier.height(Dim.gap))
                    SyncSwitchRow(title = "震动反馈", description = "", checked = state.haptics, onCheckedChange = vm::setHaptics)
                }
            }

            item {
                SettingsSection("概览", widthModifier) {
                    // 首行大字的称呼：真实姓名 / 昵称。
                    // 放在「界面」里而不是「账户管理」：它改的是显示方式，不是账号数据 ——
                    // 退出登录后昵称仍然留着，换个人登录也不会被改掉。
                    FieldLabel("称呼")
                    SwipeableSelector(
                        options = NameMode.entries.map { it.label },
                        selectedIndex = NameMode.entries.indexOf(state.nameMode),
                        onSelect = { vm.setNameMode(NameMode.entries[it]) },
                    )
                    if (state.nameMode == NameMode.Nick) {
                        Spacer(Modifier.height(Dim.gap))
                        FieldLabel("昵称")
                        NicknameField(value = state.nickname, onValue = vm::setNickname)
                        Text(
                            "留空时显示「同学」；只影响概览首行，不改教务里的姓名",
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalExtraColors.current.muted,
                            modifier = Modifier.padding(start = Dim.hair, top = Dim.sm),
                        )
                    }
                }
            }

            item {
                SettingsSection("页面设置", widthModifier) {
                    FieldLabel("导航栏")
                    state.nav.order.forEachIndexed { i, route ->
                        if (i > 0) HLine()
                        NavRowOrdered(
                            icon = navItemOf(route).icon,
                            label = route.label,
                            visible = state.nav.isVisible(route),
                            canMoveUp = i > 0,
                            canMoveDown = i < state.nav.order.lastIndex,
                            canHide = state.nav.canHide(route),
                            onMoveUp = { vm.moveRoute(route, true) },
                            onMoveDown = { vm.moveRoute(route, false) },
                            onToggle = { vm.setRouteVisible(route, it) },
                        )
                    }
                    HLine()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = Dim.controlPadV),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${state.nav.visible.size} 页在导航中", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        ActionButton(text = "恢复默认", onClick = { vm.resetNav() })
                    }

                    Spacer(Modifier.height(Dim.gap))
                    FieldLabel("概览卡片")
                    state.overview.order.forEachIndexed { i, section ->
                        if (i > 0) HLine()
                        NavRowOrdered(
                            icon = sectionIcon(section),
                            label = section.label,
                            visible = state.overview.isVisible(section),
                            canMoveUp = i > 0,
                            canMoveDown = i < state.overview.order.lastIndex,
                            canHide = state.overview.canHide(section),
                            onMoveUp = { vm.moveOverviewSection(section, true) },
                            onMoveDown = { vm.moveOverviewSection(section, false) },
                            onToggle = { vm.setOverviewSectionVisible(section, it) },
                        )
                    }
                    HLine()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = Dim.controlPadV),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${state.overview.visible.size} 张卡在概览中", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        ActionButton(text = "恢复默认", onClick = { vm.resetOverview() })
                    }
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/* 二级页：WebDAV 配置                                                 */
/* ------------------------------------------------------------------ */

@Composable
private fun WebDavSection(
    state: UiState,
    vm: TaskViewModel,
    wide: Boolean,
    widthModifier: Modifier = SettingsColumn,
    onBack: () -> Unit,
) {
    val dav = state.dav
    DetailScaffold("WebDAV 配置", wide, onBack) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = Dim.md, bottom = Dim.listBottom + LocalDockSpace.current),
            verticalArrangement = Arrangement.spacedBy(Dim.gap),
        ) {
            item {
                SettingsSection("连接", widthModifier) {
                    // PresetRow 自带「预设」二字，外面再挂一个 FieldLabel 就是同一行印两遍
                    PresetRow(onPick = vm::applyDavPreset)
                    Spacer(Modifier.height(Dim.gap))
                    FieldLabel("服务器地址")
                    DavField(value = dav.server, placeholder = WebDav.JIANGUOYUN_URL, onValue = vm::setDavServer)
                    Spacer(Modifier.height(Dim.gap))
                    FieldLabel("远程目录")
                    DavField(value = dav.directory, placeholder = "/luolit", onValue = vm::setDavDirectory)
                    Spacer(Modifier.height(Dim.gap))
                    FieldLabel("用户名")
                    DavField(value = dav.user, placeholder = "坚果云填登录邮箱", onValue = vm::setDavUser)
                    Spacer(Modifier.height(Dim.gap))
                    FieldLabel("应用密码")
                    DavPasswordField(hasPassword = dav.hasPassword, onCommit = vm::setDavPassword, hint = "")
                    Spacer(Modifier.height(Dim.gap))
                    // 按钮按内容宽度走（上限 260dp）：平板上整卡宽 1200dp，
                    // 铺满的「测试连接」会变成一条 40dp 高的色带
                    ActionButton(
                        text = if (dav.busy) dav.busyLabel.ifBlank { "正在连接…" } else "测试连接",
                        enabled = !dav.busy,
                        onClick = { vm.testDav() },
                        modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth(),
                    )
                    dav.message?.let { m ->
                        Text(m, style = MaterialTheme.typography.labelSmall, color = if (dav.messageOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = Dim.md))
                    }
                }
            }
            item {
                SettingsSection("同步", widthModifier) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Dim.md),
                        modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth().padding(vertical = Dim.md),
                    ) {
                        ActionButton(text = "上传本机", tone = ButtonTone.Solid, enabled = !dav.busy && dav.configured, onClick = { vm.davUpload() }, modifier = Modifier.weight(1f))
                        ActionButton(text = "从云端下载", enabled = !dav.busy && dav.configured, onClick = { vm.davDownload() }, modifier = Modifier.weight(1f))
                    }
                    HLine()
                    SyncSwitchRow(title = "刷新后自动上传", description = "每次刷新成功后把本机数据推到网盘；关掉后只在上面手动上传", checked = dav.autoUpload, onCheckedChange = vm::setDavAutoUpload)
                    HLine()
                    SyncSwitchRow(title = "启动时自动取回", description = "本机没有数据时，打开 App 自动从网盘拉一份", checked = dav.autoDownload, onCheckedChange = vm::setDavAutoDownload)
                }
            }
        }
    }

    dav.pendingImport?.let { plan ->
        ImportConfirmDialog(plan = plan, onConfirm = { vm.davConfirmImport() }, onDismiss = { vm.davCancelImport() })
    }
}

/* ------------------------------------------------------------------ */
/* 二级页：帮助 / 关于                                                 */
/* ------------------------------------------------------------------ */

@Composable
private fun VersionSection(
    state: UiState,
    vm: TaskViewModel,
    wide: Boolean,
    widthModifier: Modifier = SettingsColumn,
    context: Context,
    onBack: () -> Unit,
) {
    DetailScaffold("版本信息", wide, onBack) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = Dim.md, bottom = Dim.listBottom + LocalDockSpace.current),
            verticalArrangement = Arrangement.spacedBy(Dim.gap),
        ) {
            item {
                SettingsSection("版本", widthModifier) {
                    SettingRow(
                        title = "洛理Lite $APP_VERSION",
                        description = when (val u = state.updateState) {
                            is UpdateState.Checking -> "正在连接 Gitee…"
                            is UpdateState.UpToDate -> "已是最新版本"
                            is UpdateState.Available -> "发现新版本 ${u.info.version}"
                            is UpdateState.Failed -> u.message
                            else -> "洛阳理工学院教务查询"
                        },
                    ) {
                        when (val u = state.updateState) {
                            is UpdateState.Available -> ActionButton(text = "下载", tone = ButtonTone.Solid, onClick = { openUrl(context, u.info.apkUrl ?: u.info.pageUrl) })
                            else -> ActionButton(text = "检查更新", onClick = { vm.checkUpdate(com.luolit.app.BuildConfig.VERSION_NAME) })
                        }
                    }
                    HLine()
                    StatusLine("数据来源", "lljw.lit.edu.cn 官方接口", Level.None)
                    HLine()
                    NavRow("Gitee 源码", "点击跳转仓库") { openUrl(context, "https://gitee.com/ashsuperhell/lit_-periscope") }
                }
            }
        }
    }
}

/** 「更新时间」二级页：只交代数据是什么时候来的，外加一个立即刷新。 */
@Composable
private fun UpdateTimeSection(
    state: UiState,
    vm: TaskViewModel,
    wide: Boolean,
    widthModifier: Modifier = SettingsColumn,
    onBack: () -> Unit,
) {
    DetailScaffold("更新时间", wide, onBack) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = Dim.md, bottom = Dim.listBottom + LocalDockSpace.current),
            verticalArrangement = Arrangement.spacedBy(Dim.gap),
        ) {
            item {
                SettingsSection("教务数据", widthModifier) {
                    SettingRow(
                        title = "上次更新",
                        description = state.lastSyncAt.takeIf { it > 0 }?.let { formatTime(it) } ?: "还没有取到数据",
                    ) {
                        ActionButton(
                            text = if (state.refreshing) "更新中…" else "立即刷新",
                            enabled = !state.refreshing,
                            onClick = { vm.refresh() },
                        )
                    }
                }
            }
            item {
                SettingsSection("WebDAV", widthModifier) {
                    StatusLine(
                        "上次同步",
                        state.dav.lastAt.takeIf { it > 0 }?.let { formatTime(it) } ?: "还没有同步过",
                        Level.None,
                    )
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/* 局部交互零件                                                        */
/* ------------------------------------------------------------------ */

/**
 * 可展开行：点标题行**原地向下伸展**出内容。
 *
 * 用在「亮色配色 / 深色配色 / Dock 栏 / 字号」这种**选项多**的设置项，
 * 取代弹出式下拉框。视觉上像概览时间轴卡片的展开：内容从标题行里自然生长出来。
 */
@Composable
private fun ExpandableRow(
    title: String,
    detail: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy),
        label = "expandArrow",
    )

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Dim.innerShape)
                .clickable { expanded = !expanded }
                .padding(vertical = Dim.controlPadV),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) "收起" else "展开",
                modifier = Modifier.size(20.dp).rotate(arrowRotation),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ) + fadeIn(),
            exit = shrinkVertically(
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
            ) + fadeOut(),
        ) {
            Column(Modifier.fillMaxWidth().padding(vertical = Dim.sm), content = content)
        }
    }
}

/**
 * 左右滑动切换选择器（用在**选项少**的主题模式上）。
 *
 * 一排胶囊按钮横向排列，点击即选中。**不加手势滑动**：2-3 个选项时并排按钮
 * 比「滑动手势」更直观 —— 用户看到并排就想到「点一个」，不需要学新交互。
 */
@Composable
private fun SwipeableSelector(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    // 上限 380dp：平板上「跟随系统 / 浅色 / 深色」不该各占 400dp，
    // 手机（<380）仍然铺满整行
    Row(
        horizontalArrangement = Arrangement.spacedBy(Dim.md),
        modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth(),
    ) {
        options.forEachIndexed { i, label ->
            ActionButton(
                text = label,
                tone = if (i == selectedIndex) ButtonTone.Solid else ButtonTone.Neutral,
                onClick = { onSelect(i) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ThemePicker(themes: List<ThemeId>, selected: ThemeId, onPick: (ThemeId) -> Unit) {
    // **纵向列举**：一行一个配色，色点 + 名称 + 完整描述（full），选中项高亮。
    // 横向色块在深色 4 套 / 浅色 2 套时挤成一排，名字会被截断；纵列能完整显示。
    Column(verticalArrangement = Arrangement.spacedBy(Dim.xs)) {
        themes.forEach { theme ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(Dim.innerShape)
                    .background(if (theme == selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else LocalExtraColors.current.cardAlt)
                    .clickable { onPick(theme) }
                    .padding(horizontal = Dim.md, vertical = Dim.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.size(20.dp).clip(CircleShape).background(theme.swatchColor()))
                Spacer(Modifier.width(Dim.md))
                Column(Modifier.weight(1f)) {
                    Text(
                        theme.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (theme == selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (theme == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        theme.full,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (theme == selected) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun DockPicker(style: DockStyle, onPick: (DockStyle) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Dim.md)) {
        DockStyle.entries.forEach { s ->
            ActionButton(
                text = s.label,
                tone = if (s == style) ButtonTone.Solid else ButtonTone.Neutral,
                onClick = { onPick(s) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun FontPicker(scale: FontScale, onPick: (FontScale) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Dim.sm)) {
        FontScale.entries.forEach { s ->
            ActionButton(
                text = "${(s.scale * 100).toInt()}%",
                tone = if (s == scale) ButtonTone.Solid else ButtonTone.Neutral,
                onClick = { onPick(s) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/* ------------------------------------------------------------------ */
/* 版式零件                                                            */
/* ------------------------------------------------------------------ */

/**
 * 二级页外壳。
 *
 * **不带返回按钮**：Android 系统返回（手势或按键）会自动回到上一页，
 * 页面里再放一个「返回」按钮是重复的视觉噪音。
 */
@Composable
private fun DetailScaffold(title: String, wide: Boolean, onBack: () -> Unit, content: @Composable () -> Unit) {
    PageScaffold(title = title, wide = wide, content = content)
}

@Composable
private fun SettingsSection(
    title: String,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        Text(
            title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = Dim.xs, bottom = Dim.sm),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Dim.cardShape)
                .background(cardBackground())
                .border(1.dp, LocalExtraColors.current.hairline, Dim.cardShape)
                // 纵向 6dp：行自己还带着上下留白，2dp 时首末行会贴到圆角边上
                .padding(horizontal = Dim.cardPad, vertical = Dim.sm),
            content = content,
        )
    }
}

/**
 * 卡片内的浅分隔线。
 *
 * **不再加水平内缩**：卡片的左右留白由 `SettingsSection` 统一给（cardPad）。
 * 之前这里又缩进了 8dp，于是分隔线比上面那行字短一截、左端对不齐，
 * 一列行文看上去像「错版」。
 */
@Composable
private fun HLine() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(LocalExtraColors.current.hairline.copy(alpha = 0.7f)),
    )
}

private enum class Level { Ok, Bad, None }

@Composable
private fun StatusLine(label: String, value: String, level: Level) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = Dim.controlPadV),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Pill(
            text = value,
            color = when (level) {
                Level.Ok -> LocalExtraColors.current.success
                Level.Bad -> MaterialTheme.colorScheme.error
                Level.None -> LocalExtraColors.current.muted
            },
        )
    }
}

/**
 * 一级菜单的一行：标题（可带一行说明）+ 右侧箭头。
 *
 * 纵向留白 14dp（不是控件那档 9dp）：这是「菜单项」，不是「卡片里的一行字」。
 * 9dp 时一行只有 38dp 高，五六个菜单挤在一起像一张表格；14dp 后每行约 48dp，
 * 手指点得准，分组之间也就自然有了呼吸。
 *
 * 箭头是**唯一的可点性提示**：原来这行只有文字，长着和「状态行」一模一样，
 * 却一个能点一个不能点。
 */
@Composable
private fun NavRow(title: String, detail: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Dim.innerShape)
            .clickable(onClick = onClick)
            // 左右留白：文字不顶到圆角，免得被 clip 裁掉左半边
            .padding(horizontal = Dim.md, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (detail.isNotBlank()) {
                Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(
            Icons.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = LocalExtraColors.current.muted.copy(alpha = 0.55f),
        )
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = Dim.hair, bottom = Dim.sm))
}

/**
 * 昵称输入框。
 *
 * 单独写而不复用 WebDAV 的 [DavField]：那个把键盘类型写死成 URI，昵称里全是中文，
 * 弹一个「/ .com」键盘出来很别扭。这里限 12 个字——概览首行是 displaySmall，
 * 再长就会被截成省略号，不如当场拦住。
 */
@Composable
private fun NicknameField(value: String, onValue: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValue(it.take(12)) },
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("同学", style = MaterialTheme.typography.bodySmall) },
        singleLine = true,
        shape = Dim.innerShape,
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    )
}

@Composable
private fun NavRowOrdered(
    icon: ImageVector,
    label: String,
    visible: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canHide: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val muted = LocalExtraColors.current.muted
    val haptics = LocalHaptics.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = Dim.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = if (visible) MaterialTheme.colorScheme.onSurfaceVariant else muted.copy(alpha = 0.6f))
        Spacer(Modifier.width(Dim.md))
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (visible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.weight(1f),
        )
        StepButton(icon = Icons.Filled.KeyboardArrowUp, contentDescription = "上移 $label", enabled = canMoveUp, onClick = onMoveUp)
        Spacer(Modifier.width(Dim.sm))
        StepButton(icon = Icons.Filled.KeyboardArrowDown, contentDescription = "下移 $label", enabled = canMoveDown, onClick = onMoveDown)
        Spacer(Modifier.width(Dim.md))
        Box(Modifier.width(60.dp), contentAlignment = Alignment.CenterEnd) {
            if (canHide) {
                Switch(checked = visible, onCheckedChange = { haptics.toggle(it); onToggle(it) }, modifier = Modifier.scale(0.85f))
            } else {
                Pill("固定", muted)
            }
        }
    }
}

private fun sectionIcon(section: OverviewSection): ImageVector = when (section) {
    OverviewSection.Timeline -> Icons.Filled.Schedule
    OverviewSection.Exams -> AppIcons.Exam
    OverviewSection.Card -> Icons.Filled.CreditCard
    OverviewSection.Semester -> Icons.AutoMirrored.Filled.ShowChart
    OverviewSection.ThisWeek -> AppIcons.Timetable
    OverviewSection.Grades -> Icons.Filled.School
}

private fun formatTime(millis: Long): String =
    TIME_FMT.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
    }
}
