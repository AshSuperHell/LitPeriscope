package com.luolit.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

// 版本号统一从 BuildConfig 读，避免和 build.gradle.kts 里的 versionName 不同步
private val APP_VERSION: String = "v" + com.luolit.app.BuildConfig.VERSION_NAME

private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * 设置页。
 *
 * 重排的几条原则：
 *  - 分组标题放到卡片外（卡片内只放内容），层级更清楚，卡片也不必再塞一个 title
 *  - 行高从 10dp 收到 8dp，卡片内边距 16→14，段间距 12→16（组间松、组内紧）
 *  - 同一类信息合并成一行：账号三行并成「头像 + 姓名 + 状态」，自动刷新那句
 *    变成一句脚注，不再单独占一行
 *  - 主题按亮色/暗色分组，跟随系统时分别指定两套，不再是 7 个平铺选项
 */
@Composable
fun SettingsScreen(
    state: UiState,
    vm: TaskViewModel,
    onLogin: () -> Unit,
    onScan: () -> Unit,
    wide: Boolean,
    widthModifier: Modifier,
) {
    val snapshot = state.snapshot
    val data = snapshot?.data
    val user = snapshot?.user
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmUnbind by remember { mutableStateOf(false) }
    var showSyncConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current

    PageScaffold(
        title = "设置",
        subtitle = "洛理Lite $APP_VERSION · 洛阳理工学院教务查询",
        wide = wide,
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        // 顶部留 10dp：否则第一个分组标题「账户」会紧贴页面副标题
        contentPadding = PaddingValues(top = Dim.md, bottom = Dim.listBottom + LocalDockSpace.current),
        verticalArrangement = Arrangement.spacedBy(Dim.section),
    ) {

        // ---- 账户 ----
        item {
            SettingsSection("账户", widthModifier) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Dim.controlPadV),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            user?.name?.take(1)?.ifBlank { "?" } ?: "?",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.width(Dim.gap))
                    Column(Modifier.weight(1f)) {
                        Text(
                            user?.name?.ifBlank { "未登录" } ?: "未登录",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            user?.id?.ifBlank { "登录后显示学号" } ?: "登录后显示学号",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    val loggedIn = state.phase != Phase.NeedLogin
                    Pill(
                        // 只读态别写「已登录」：登录态其实已经失效，只是数据还留着
                        text = when {
                            state.readOnly -> "只读"
                            loggedIn -> "已登录"
                            else -> "未登录"
                        },
                        color = when {
                            state.readOnly -> MaterialTheme.colorScheme.error
                            loggedIn -> LocalExtraColors.current.success
                            else -> LocalExtraColors.current.muted
                        },
                    )
                }
                HLine()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Dim.md),
                    horizontalArrangement = Arrangement.spacedBy(Dim.md),
                ) {
                    ActionButton(
                        text = when {
                            state.readOnly -> "重新登录"
                            state.phase == Phase.NeedLogin -> "登录"
                            else -> "重新登录"
                        },
                        tone = ButtonTone.Solid,
                        onClick = onLogin,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.phase != Phase.NeedLogin) {
                        ActionButton(
                            text = "退出登录",
                            tone = ButtonTone.Danger,
                            onClick = { confirmLogout = true },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Footnote(
                    if (state.readOnly) {
                        "登录态已失效：现在看的是本地缓存，重新登录后才能刷新"
                    } else {
                        "登录态只保存在本机私有存储，卸载即清除"
                    },
                )
            }
        }

        // ---- 校园卡 ----
        // 放在账户之后：它也是「登录态」，只是另一套账号，紧挨着才说得清两者的区别
        item {
            SettingsSection("校园卡", widthModifier) {
                val card = state.card
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Dim.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (card.hasBalance) "余额 ${card.balance} 元" else "未绑定校园卡",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            when {
                                card.error != null -> card.error
                                card.hasBalance -> cardDetailLabel(card)
                                else -> "绑定后可在概览直接看饭卡余额"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (card.error != null) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                    }
                    Spacer(Modifier.width(Dim.md))
                    when {
                        card.busy -> CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        !card.bound -> ActionButton(
                            text = if (card.hasBalance) "重新绑定" else "绑定",
                            onClick = { vm.requestCardBind() },
                        )
                        else -> ActionButton(
                            text = "刷新",
                            onClick = { vm.refreshCard() },
                        )
                    }
                }
                // 只要还有数字就给解绑入口：登录失效后想清掉那个旧数字，也得有条路走
                if (card.hasBalance || card.bound) {
                    HLine()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = Dim.md, bottom = Dim.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            cardTimeLabel(card),
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalExtraColors.current.muted,
                        )
                        Spacer(Modifier.weight(1f))
                        ActionButton(
                            text = "解绑",
                            tone = ButtonTone.Danger,
                            onClick = { confirmUnbind = true },
                        )
                    }
                }
                Footnote("余额来自一校通，用学号单独登录一次；只存登录态、不存密码。与教务是两套账号，互不影响")
            }
        }

        // ---- 外观 ----
        // 主题、字号、dock 样式全部收成下拉。
        //
        // 原来是三段「一排胶囊」：选项个数不同 → 每格宽度不同 → 三段的视觉节奏全不一样；
        // 配色还是两列色块，一行里挤四个小方块，光看不知道点没点中。改成下拉之后，
        // 整页只剩一种控件语言，和课表周次、考试/成绩学期完全一致。
        item {
            SettingsSection("外观", widthModifier) {
                Spacer(Modifier.height(Dim.md))
                FieldLabel("主题模式")
                DropdownSelect(
                    options = ThemeMode.entries.map { SelectOption(it.name, it.label) },
                    selectedKey = state.theme.mode.name,
                    onPick = { vm.setThemeMode(ThemeMode.of(it)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Dim.gap))
                FieldLabel("亮色配色")
                DropdownSelect(
                    options = ThemeId.lightThemes.map { theme ->
                        SelectOption(theme.name, theme.label, detail = theme.full, swatch = theme.swatchColor())
                    },
                    selectedKey = state.theme.light.name,
                    onPick = { vm.pickTheme(ThemeId.ofLight(it)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Dim.gap))
                FieldLabel("深色配色")
                DropdownSelect(
                    options = ThemeId.darkThemes.map { theme ->
                        SelectOption(theme.name, theme.label, detail = theme.full, swatch = theme.swatchColor())
                    },
                    selectedKey = state.theme.dark.name,
                    onPick = { vm.pickTheme(ThemeId.ofDark(it)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Dim.gap))
                HLine()
                Spacer(Modifier.height(Dim.gap))
                FieldLabel("字号")
                DropdownSelect(
                    options = FontScale.entries.map { scale ->
                        SelectOption(scale.name, scale.label, detail = "${(scale.scale * 100).toInt()}%")
                    },
                    selectedKey = state.fontScale.name,
                    onPick = { vm.setFontScale(FontScale.of(it)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Dim.gap))
                HLine()
                Spacer(Modifier.height(Dim.gap))
                FieldLabel("Dock 栏样式")
                DropdownSelect(
                    options = DockStyle.entries.map {
                        SelectOption(
                            it.name,
                            it.label,
                            detail = when (it) {
                                DockStyle.Classic -> "通栏底栏，占自己的位置"
                                DockStyle.Capsule -> "悬浮胶囊，不占内容高度"
                            },
                        )
                    },
                    selectedKey = state.dockStyle.name,
                    onPick = { vm.setDockStyle(DockStyle.of(it)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Footnote("配色分亮/暗两组，固定模式下点另一组的配色会同时切到对应深浅；Dock 样式只影响竖屏")
            }
        }

        // ---- 触感 ----
        // 单独一组而不是塞进「外观」：外观那组是配色与字号，眼睛能看见；触感是摸出来的，
        // 混在一起会让「这里改的是画面还是手感」说不清。
        item {
            SettingsSection("触感", widthModifier) {
                val haptics = LocalHaptics.current
                // 关着的时候 LocalHaptics 是静音的那个，「打开」这一下就得借一个强制开启的实例：
                // 否则刚打开开关时毫无反馈，用户只能靠再瞄一眼开关判断到底生效没有
                val preview = rememberHaptics(enabled = true)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Dim.controlPadV),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "震动反馈",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            "按钮、下拉、开关与长按拖动时轻震一下",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(Dim.md))
                    Switch(
                        checked = state.haptics,
                        // 先震再改状态：关掉的那一下也要有「关掉了」的手感，
                        // 等状态写回再震就已经静音了
                        onCheckedChange = {
                            if (it) preview.toggle(true) else haptics.toggle(false)
                            vm.setHaptics(it)
                        },
                        modifier = Modifier.scale(0.85f),
                    )
                }
                Footnote("关掉后所有操作都不震；系统设置里关了「触感反馈」时同样不生效")
            }
        }

        // ---- 页面 ----
        // 顺序与显隐放在「外观」后面：两者都是「界面长什么样」，一组管配色，一组管有哪些页。
        item {
            SettingsSection("页面", widthModifier) {
                Spacer(Modifier.height(Dim.xs))
                state.nav.order.forEachIndexed { i, route ->
                    if (i > 0) HLine()
                    NavRow(
                        route = route,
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
                    Text(
                        "${state.nav.visible.size} 页在导航中",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    ActionButton(text = "恢复默认", onClick = { vm.resetNav() })
                }
                Footnote("从上到下就是导航的顺序；设置页是界面出问题时唯一的入口，固定显示、不能隐藏")
            }
        }

        // ---- 概览 ----
        // 卡片排布紧跟在「页面」后面：先决定有哪些页，再决定首页那张上摆什么。
        item {
            SettingsSection("概览", widthModifier) {
                Spacer(Modifier.height(Dim.xs))
                state.overview.order.forEachIndexed { i, section ->
                    if (i > 0) HLine()
                    OrderRow(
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
                    Text(
                        "${state.overview.visible.size} 张卡在概览中",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    ActionButton(text = "恢复默认", onClick = { vm.resetOverview() })
                }
                Footnote("从上到下就是首页卡片的顺序；考试倒计时与学期进度在没有数据时自动隐藏，最后一张卡固定显示，免得首页空成白纸")
            }
        }

        // ---- 数据 ----
        item {
            SettingsSection("数据", widthModifier) {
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
                HLine()
                SettingRow(
                    title = "当前学期",
                    description = data?.term?.label?.ifBlank { "—" } ?: "—",
                ) {
                    Text(
                        if (data != null && data.currentWeek > 0) "第 ${data.currentWeek} 周" else "—",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                HLine()
                SettingRow(
                    title = "覆盖范围",
                    description = data?.let { "${it.weeks.size} 周课表 · ${it.grades.stat.courses} 门成绩" } ?: "—",
                ) {
                    Text(
                        data?.let { "${mdSafe(it.span.start)} – ${mdSafe(it.span.end)}" } ?: "—",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Footnote("数据超过 5 分钟时，打开或切回 App 会自动更新")
            }
        }

        // ---- 账号同步 ----
        item {
            SettingsSection("账号同步", widthModifier) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = Dim.md),
                    horizontalArrangement = Arrangement.spacedBy(Dim.md),
                ) {
                    ActionButton(
                        text = "生成二维码",
                        tone = ButtonTone.Solid,
                        enabled = state.phase != Phase.NeedLogin,
                        onClick = { showSyncConfirm = true },
                        modifier = Modifier.weight(1f),
                    )
                    ActionButton(
                        text = if (state.scanning) "识别中…" else "扫码导入",
                        enabled = !state.scanning,
                        onClick = onScan,
                        modifier = Modifier.weight(1f),
                    )
                }
                val note = state.scanMessage ?: "扫码后另一台设备直接沿用本机登录态，不会把本机顶下线"
                Text(
                    note,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.scanMessage != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(top = Dim.md, bottom = Dim.md),
                )
            }
        }

        // ---- 关于 ----
        item {
            SettingsSection("关于", widthModifier) {
                val update = state.updateState
                SettingRow(
                    title = "版本",
                    description = when (update) {
                        is UpdateState.Checking -> "正在连接 Gitee…"
                        is UpdateState.UpToDate -> "已经是最新版本"
                        is UpdateState.Available -> "发现新版本 ${update.info.version}"
                        is UpdateState.Failed -> update.message
                        else -> "洛理Lite $APP_VERSION"
                    },
                ) {
                    when (update) {
                        is UpdateState.Checking -> Text(
                            "检查中…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        is UpdateState.Available -> ActionButton(
                            text = "下载",
                            tone = ButtonTone.Solid,
                            onClick = { openUrl(context, update.info.apkUrl ?: update.info.pageUrl) },
                        )
                        else -> ActionButton(
                            text = "检查更新",
                            // 传裸版本号（不带 v）：Gitee tag 有的带 v、有的不带
                            onClick = { vm.checkUpdate(com.luolit.app.BuildConfig.VERSION_NAME) },
                        )
                    }
                }
                HLine()
                SettingRow(title = "数据来源", description = "lljw.lit.edu.cn 官方接口")
                Footnote("只读查询，不改动任何教务数据")
            }
        }
    }
    }

    if (showSyncConfirm) {
        SyncConfirmDialog(
            onConfirm = {
                showSyncConfirm = false
                vm.requestSyncQr()
            },
            onDismiss = { showSyncConfirm = false },
        )
    }

    if (state.syncPayload != null) {
        SyncQrDialog(payload = state.syncPayload!!, onDismiss = { vm.dismissSyncQr() })
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出登录？") },
            text = { Text("会删除应用内保存的登录态，下次使用需要重新登录。") },
            confirmButton = {
                ActionButton(
                    text = "退出登录",
                    tone = ButtonTone.Danger,
                    onClick = {
                        confirmLogout = false
                        vm.logout()
                    },
                )
            },
            dismissButton = {
                ActionButton(text = "取消", onClick = { confirmLogout = false })
            },
        )
    }

    if (confirmUnbind) {
        AlertDialog(
            onDismissRequest = { confirmUnbind = false },
            title = { Text("解绑校园卡？") },
            text = { Text("会清掉本机保存的校园卡登录态和余额，概览上的余额卡片回到未绑定状态。不影响教务登录。") },
            confirmButton = {
                ActionButton(
                    text = "解绑",
                    tone = ButtonTone.Danger,
                    onClick = {
                        confirmUnbind = false
                        vm.unbindCard()
                    },
                )
            },
            dismissButton = {
                ActionButton(text = "取消", onClick = { confirmUnbind = false })
            },
        )
    }
}

/* ------------------------------------------------------------------ */
/* 版式零件                                                            */
/* ------------------------------------------------------------------ */

/** 一个设置分组：标题在卡片外，内容在卡片里。 */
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
                // 与其它卡片同一个内边距（[Dim.cardPad]）；纵向只留 [hair]，
                // 行高由每一行自己的 padding 决定
                .padding(horizontal = Dim.cardPad, vertical = Dim.hair),
            content = content,
        )
    }
}

@Composable
private fun HLine() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(LocalExtraColors.current.hairline.copy(alpha = 0.7f)))
}

/** 分组末尾的一句说明，替掉原来一整行「说明性设置项」。 */
@Composable
private fun Footnote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = LocalExtraColors.current.muted,
        modifier = Modifier.padding(top = Dim.hair, bottom = Dim.md),
    )
}

/** 下拉框上方的小标题：和框左对齐，压一档颜色，不跟当前值抢。 */
@Composable
private fun FieldLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = Dim.hair, bottom = Dim.sm),
    )
}

/**
 * 「页面」与「概览」两个分组共用的一行：图标 + 名称 + 上移/下移 + 显示开关。
 *
 * 顺序用两个方向键而不是拖拽：这一行本身在可滚动的设置列表里，长按拖拽会和
 * 「上下滚动」抢手势 —— 想拖第 4 项时经常演变成把整页滚走了。方向键一步一格，
 * 虽然要点几下，但每一次的结果都是确定的。
 *
 * 不可隐藏的项没有开关，换成「固定」标：页面里的设置页是自救入口，
 * 概览里的最后一张卡则防止首页空成白纸——两种情况都不该给一个能关的开关。
 */
@Composable
private fun OrderRow(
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
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = if (visible) MaterialTheme.colorScheme.onSurfaceVariant else muted.copy(alpha = 0.6f),
        )
        Spacer(Modifier.width(Dim.md))
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (visible) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            },
            modifier = Modifier.weight(1f),
        )
        StepButton(
            icon = Icons.Filled.KeyboardArrowUp,
            contentDescription = "上移 $label",
            enabled = canMoveUp,
            onClick = onMoveUp,
        )
        Spacer(Modifier.width(Dim.sm))
        StepButton(
            icon = Icons.Filled.KeyboardArrowDown,
            contentDescription = "下移 $label",
            enabled = canMoveDown,
            onClick = onMoveDown,
        )
        Spacer(Modifier.width(Dim.md))
        // 开关与「固定」标同一宽度、同一右边缘：两者交替出现时页名不会左右跳动
        Box(Modifier.width(60.dp), contentAlignment = Alignment.CenterEnd) {
            if (canHide) {
                Switch(
                    checked = visible,
                    onCheckedChange = {
                        haptics.toggle(it)
                        onToggle(it)
                    },
                    modifier = Modifier.scale(0.85f),
                )
            } else {
                Pill("固定", muted)
            }
        }
    }
}

/** 「页面」分组的一行：图标取自 dock 上的同一套，保证「设置里叫什么、底栏上长什么样」对得上。 */
@Composable
private fun NavRow(
    route: Route,
    visible: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canHide: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggle: (Boolean) -> Unit,
) = OrderRow(
    icon = navItemOf(route).icon,
    label = route.label,
    visible = visible,
    canMoveUp = canMoveUp,
    canMoveDown = canMoveDown,
    canHide = canHide,
    onMoveUp = onMoveUp,
    onMoveDown = onMoveDown,
    onToggle = onToggle,
)

/** 概览区块的图标：每张卡在页面上都有辨识度，设置里用同一套隐喻，不用再读字。 */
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

/** 用系统浏览器/下载器打开链接。APK 由用户手动确认安装，不申请安装权限。 */
private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }
}

private fun mdSafe(iso: String): String =
    runCatching { java.time.LocalDate.parse(iso).mdLabel() }.getOrDefault("—")

