package com.openlit.litkoi.feature.bath

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlit.litkoi.core.data.campus.BathAutoCancelPolicy
import com.openlit.litkoi.core.designsystem.icon.LitIcon
import com.openlit.litkoi.core.designsystem.icon.LitIcons
import com.openlit.litkoi.core.designsystem.theme.LitTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogScrollContent
import ui.feice.mochi.basic.MochiDialogScrollContentDefaults
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiPopoverButton
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.picker.MochiDateFieldDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
fun BathScreen(
    state: BathUiState,
    actions: BathActions,
    modifier: Modifier = Modifier,
    onOpenKeepAliveSettings: () -> Unit = {},
) {
    var confirmRevoke by remember { mutableStateOf(false) }
    var confirmOpenCode by remember { mutableStateOf<String?>(null) }
    var confirmCloseValve by remember { mutableStateOf(false) }
    var confirmUnbindCode by remember { mutableStateOf<String?>(null) }
    var confirmKeepAlive by remember { mutableStateOf(false) }
    var showModeGuide by remember { mutableStateOf(false) }
    var showManageDevices by remember { mutableStateOf(false) }
    var showCustomCountdown by remember { mutableStateOf(false) }
    var roomsOpen by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var modeOpen by remember { mutableStateOf(false) }
    var countdownOpen by remember { mutableStateOf(false) }
    val refreshing = rememberUpdatedState(state.busy)

    MochiLazyCompactTitleScaffold(
        title = "用水服务",
        modifier = modifier,
        navigationIcon = { MochiBackButton() },
        onRefresh = {
            actions.refresh()
            val started = withTimeoutOrNull(1_500) {
                snapshotFlow { refreshing.value }.first { it }
            }
            if (started == true) {
                withTimeoutOrNull(20_000) {
                    snapshotFlow { refreshing.value }.first { !it }
                }
            }
        },
    ) {
        bathItems(
            state = state,
            actions = actions,
            roomsOpen = roomsOpen,
            historyOpen = historyOpen,
            modeOpen = modeOpen,
            countdownOpen = countdownOpen,
            onRoomsOpenChange = { roomsOpen = it },
            onHistoryOpenChange = { historyOpen = it },
            onModeOpenChange = { modeOpen = it },
            onCountdownOpenChange = { countdownOpen = it },
            onOpenCustomCountdown = { showCustomCountdown = true },
            onOpenModeGuide = { showModeGuide = true },
            onAskRevoke = { confirmRevoke = true },
            onAskOpenValve = { code -> confirmOpenCode = code },
            onAskCloseValve = { confirmCloseValve = true },
            onAskKeepAlive = { confirmKeepAlive = true },
            onOpenManageDevices = { showManageDevices = true },
            onOpenKeepAliveSettings = onOpenKeepAliveSettings,
        )
    }

    if (showManageDevices) {
        ManageWaterDevicesSheet(
            state = state,
            onBind = actions::bindDevice,
            onAskOpenValve = { code ->
                showManageDevices = false
                confirmOpenCode = code
            },
            onAskUnbind = { code -> confirmUnbindCode = code },
            onDismiss = { showManageDevices = false },
        )
    }

    if (showCustomCountdown) {
        CustomCountdownSheet(
            mode = state.autoCancelMode,
            currentMinutes = state.autoCancelMinutes,
            onSave = { minutes ->
                actions.setAutoCancelMinutes(minutes)
                showCustomCountdown = false
                countdownOpen = false
            },
            onDismiss = { showCustomCountdown = false },
        )
    }

    AutoCancelGuideDialog(
        visible = showModeGuide,
        requireCountdown = !state.autoCancelGuideSeen,
        onConfirm = {
            showModeGuide = false
            actions.markAutoCancelGuideSeen()
        },
    )

    MochiConfirmationDialog(
        visible = confirmRevoke,
        onDismissRequest = { confirmRevoke = false },
        title = "取消这次预约？",
        message = "若学校端仍有效会尝试同步退订；已使用或接口异常时仅从本地清除。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "留着",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmRevoke = false },
            ),
            MochiDialogAction(
                label = "确认取消",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmRevoke = false
                    actions.revoke()
                },
            ),
        ),
    )

    val pendingOpen = confirmOpenCode
    MochiConfirmationDialog(
        visible = pendingOpen != null,
        onDismissRequest = { confirmOpenCode = null },
        title = "开启设备 ${pendingOpen.orEmpty()}？",
        message = "确认后将立即远程打开水阀开始计费。用完后可在机器上直接关水，也可在本页远程关阀。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "取消",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmOpenCode = null },
            ),
            MochiDialogAction(
                label = "确认开阀",
                onClick = {
                    val code = confirmOpenCode
                    confirmOpenCode = null
                    if (code != null) actions.openValve(code)
                },
            ),
        ),
    )

    MochiConfirmationDialog(
        visible = confirmCloseValve,
        onDismissRequest = { confirmCloseValve = false },
        title = "远程关闭水阀？",
        message = "设备号 ${state.activeValve?.poscode.orEmpty()}。若你已在机器上手动关水，系统会自动同步并清除本地状态。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "取消",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmCloseValve = false },
            ),
            MochiDialogAction(
                label = "确认关阀",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmCloseValve = false
                    actions.closeValve()
                },
            ),
        ),
    )

    MochiConfirmationDialog(
        visible = confirmKeepAlive,
        onDismissRequest = { confirmKeepAlive = false },
        title = "需开启后台保活",
        message = "自动取消需要后台保活维持校园卡会话，是否同时开启？",
        actions = persistentListOf(
            MochiDialogAction(
                label = "暂不开启",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmKeepAlive = false },
            ),
            MochiDialogAction(
                label = "去设置",
                onClick = {
                    confirmKeepAlive = false
                    onOpenKeepAliveSettings()
                },
            ),
            MochiDialogAction(
                label = "开启并启用",
                onClick = {
                    confirmKeepAlive = false
                    actions.enableKeepAliveAndAutoCancel()
                    if (!state.autoCancelGuideSeen) {
                        showModeGuide = true
                    }
                },
            ),
        ),
    )

    val pendingUnbind = confirmUnbindCode
    MochiConfirmationDialog(
        visible = pendingUnbind != null,
        onDismissRequest = { confirmUnbindCode = null },
        title = "解绑设备 ${pendingUnbind.orEmpty()}？",
        message = "解绑后不再出现在快捷列表里，随时可以重新绑定。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "保留",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmUnbindCode = null },
            ),
            MochiDialogAction(
                label = "确认解绑",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    val code = confirmUnbindCode
                    confirmUnbindCode = null
                    if (code != null) actions.unbindDevice(code)
                },
            ),
        ),
    )
}

private fun LazyListScope.bathItems(
    state: BathUiState,
    actions: BathActions,
    roomsOpen: Boolean,
    historyOpen: Boolean,
    modeOpen: Boolean,
    countdownOpen: Boolean,
    onRoomsOpenChange: (Boolean) -> Unit,
    onHistoryOpenChange: (Boolean) -> Unit,
    onModeOpenChange: (Boolean) -> Unit,
    onCountdownOpenChange: (Boolean) -> Unit,
    onOpenCustomCountdown: () -> Unit,
    onOpenModeGuide: () -> Unit,
    onAskRevoke: () -> Unit,
    onAskOpenValve: (String) -> Unit,
    onAskCloseValve: () -> Unit,
    onAskKeepAlive: () -> Unit,
    onOpenManageDevices: () -> Unit,
    onOpenKeepAliveSettings: () -> Unit,
) {
    val message = state.message
    if (message != null) {
        item(key = "bath-message") {
            MochiListSection {
                MochiListRow(
                    title = message,
                    subtitle = if (state.messageErr) "再试一次，或者下拉刷新看看现在的状态" else null,
                    leading = {
                        LitIcon(
                            when {
                                state.messageErr -> LitIcons.Warning
                                else -> LitIcons.Success
                            },
                        )
                    },
                    onClick = actions::dismissMessage,
                )
            }
        }
    }

    if (!state.bound) {
        item(key = "bath-unbound") {
            MochiEmptyState(
                title = "还没绑定统一身份",
                message = "用水服务用的是校园卡那份登录。到「设置 → 账户 → 统一身份」绑一次就行。",
                icon = { LitIcon(LitIcons.Card, size = 40.dp) },
            )
        }
        return
    }

    state.error?.let { err ->
        item(key = "bath-error") {
            MochiListSection {
                MochiListRow(
                    title = err,
                    subtitle = if (err.contains("校园网")) "切换移动数据后再下拉刷新" else "下拉可以重试",
                    leading = { LitIcon(LitIcons.Warning) },
                )
            }
        }
    }

    item(key = "bath-devices") {
        val activeValve = state.activeValve
        MochiListSection(
            header = "绑定设备",
            footer = when {
                state.boundDevices.isNotEmpty() -> "点设备号确认后开阀"
                else -> null
            },
        ) {
            if (activeValve != null) {
                val valveHint = listOfNotNull(
                    activeValve.elapsedLabel.takeIf { it.isNotBlank() },
                    if (activeValve.staleHint) "若已在机器上关水请清除" else null,
                ).joinToString(" · ").ifBlank { null }
                MochiListRow(
                    title = "使用中：${activeValve.poscode}",
                    subtitle = valveHint,
                    leading = { LitIcon(LitIcons.Bath) },
                    trailing = {
                        if (state.valveClosing) {
                            MochiActivityIndicator(size = 16.dp)
                        } else {
                            MochiButton(
                                onClick = onAskCloseValve,
                                style = MochiButtonStyle.Text,
                                minHeight = 32.dp,
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) {
                                Text("关阀", color = MochiTheme.colorScheme.error)
                            }
                        }
                    },
                )
                MochiListRow(
                    title = "已在机器上关水",
                    leading = { LitIcon(LitIcons.Success) },
                    onClick = actions::dismissActiveValve,
                )
            }
            if (state.boundDevices.isEmpty()) {
                MochiListRow(
                    title = if (state.boundDevicesLoaded) "暂无绑定设备" else "下拉刷新读取绑定设备",
                    subtitle = "可在下方输码绑定或临时开阀",
                    leading = { LitIcon(LitIcons.Bath) },
                )
            } else {
                state.boundDevices.forEach { device ->
                    val isOpening = state.valveOpeningCode == device.poscode
                    MochiListRow(
                        title = "设备号：${device.poscode}",
                        subtitle = if (device.isActive) "使用中 · 点此重新开阀" else "点击开阀",
                        leading = { LitIcon(LitIcons.Bath) },
                        trailing = {
                            if (isOpening) {
                                MochiActivityIndicator(size = 16.dp)
                            }
                        },
                        onClick = { if (state.valveOpeningCode == null) onAskOpenValve(device.poscode) },
                    )
                }
            }
            MochiListRow(
                title = "管理设备 / 输码开阀",
                leading = { LitIcon(LitIcons.Edit) },
                chevron = true,
                onClick = onOpenManageDevices,
            )
        }
    }

    item(key = "bath-booking") {
        val active = state.active
        MochiListSection(
            header = "浴室预约",
            footer = if (active != null && active.remaining.isBlank()) "这一场已经结束了" else null,
        ) {
            if (active != null) {
                CodeCard(active)
                MochiListButton(
                    text = if (state.revoking) "正在退订…" else "取消这次预约",
                    onClick = onAskRevoke,
                    destructive = true,
                    centered = true,
                )
            } else {
                if (state.bathrooms.isNotEmpty()) {
                    MochiListRow(
                        title = "选择浴室",
                        trailing = {
                            val fieldColors = MochiDateFieldDefaults.colors()
                            MochiPopoverButton(
                                expanded = roomsOpen,
                                onExpandedChange = onRoomsOpenChange,
                                popover = {
                                    LazyColumn(
                                        modifier = Modifier.heightIn(max = 260.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        items(state.bathrooms) { room ->
                                            MochiChip(
                                                label = if (room.slots.isEmpty()) {
                                                    "${room.name}（今天约完了）"
                                                } else {
                                                    room.name
                                                },
                                                selected = room.code == state.selectedCode,
                                                onClick = {
                                                    actions.selectBathroom(room.code)
                                                    onRoomsOpenChange(false)
                                                },
                                            )
                                        }
                                    }
                                },
                                colors = MochiDropdownDefaults.dropdownColors(
                                    buttonColor = fieldColors.container,
                                    buttonContentColor = fieldColors.content,
                                ),
                                buttonMinHeight = 34.dp,
                                buttonContent = {
                                    Text(
                                        text = state.selectedBathroom?.name ?: "未选择",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    ExpandIcon(roomsOpen)
                                },
                            )
                        },
                    )
                }

                val selected = state.selectedBathroom
                if (selected != null && selected.slots.isNotEmpty()) {
                    selected.slots.forEach { slot ->
                        val isSelected = slot == state.selectedSlot
                        MochiListRow(
                            title = BathMapper.slotLabelOf(slot),
                            subtitle = if (isSelected) {
                                BathMapper.emptyStateOf(state).ifBlank { null }
                            } else {
                                null
                            },
                            checked = isSelected,
                            onClick = { actions.selectSlot(slot) },
                            leading = { LitIcon(LitIcons.Clock) },
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        MochiButton(
                            onClick = actions::order,
                            modifier = Modifier.fillMaxWidth(),
                            style = MochiButtonStyle.Filled,
                        ) {
                            Text(
                                text = when {
                                    state.ordering -> "正在预约…"
                                    state.selectedSlot.isBlank() -> "先选一个时段"
                                    else -> "预约这个时段"
                                },
                            )
                        }
                    }
                }

                if (state.loaded && state.bathrooms.isEmpty()) {
                    MochiListRow(
                        title = "今天没有开放的浴室",
                        subtitle = "维护或未到开放时间，下拉再查",
                        leading = { LitIcon(LitIcons.Bath) },
                    )
                }
            }

            if (state.history.isNotEmpty()) {
                MochiListRow(
                    title = "最近预约",
                    value = "${state.history.size} 条",
                    trailing = { ExpandIcon(historyOpen) },
                    onClick = { onHistoryOpenChange(!historyOpen) },
                )
                if (historyOpen) {
                    state.history.forEach { order ->
                        MochiListRow(
                            title = order.roomName,
                            subtitle = listOf(order.dateLabel, order.timeRange, order.status)
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                            value = order.code.ifBlank { null },
                            leading = {
                                LitIcon(
                                    if (order.canceled) LitIcons.Cancel else LitIcons.Success,
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    item(key = "bath-auto-cancel") {
        MochiListSection(header = "自动取消") {
            MochiListRow(
                title = "预约码自动取消",
                subtitle = state.autoCancelStatusLabel.ifBlank { null },
                leading = { LitIcon(LitIcons.Clock) },
                trailing = {
                    MochiSwitch(
                        checked = state.autoCancelOn,
                        onCheckedChange = { checked ->
                            if (checked && !state.keepAliveOn) {
                                onAskKeepAlive()
                            } else {
                                actions.setAutoCancelEnabled(checked)
                                if (checked && !state.autoCancelGuideSeen) {
                                    onOpenModeGuide()
                                }
                            }
                        },
                    )
                },
            )
            MochiListRow(
                title = "方式说明",
                leading = { LitIcon(LitIcons.Info) },
                chevron = true,
                onClick = onOpenModeGuide,
            )
            if (state.autoCancelOn) {
                if (!state.keepAliveOn) {
                    MochiListRow(
                        title = "去开启后台保活",
                        leading = { LitIcon(LitIcons.Warning) },
                        chevron = true,
                        onClick = onOpenKeepAliveSettings,
                    )
                }
                MochiListRow(
                    title = "触发方式",
                    value = state.autoCancelMode.label,
                    leading = { LitIcon(LitIcons.Settings) },
                    trailing = { ExpandIcon(modeOpen) },
                    onClick = { onModeOpenChange(!modeOpen) },
                )
                if (modeOpen) {
                    BathAutoCancelPolicy.Mode.entries.forEach { mode ->
                        MochiListRow(
                            title = mode.label,
                            checked = state.autoCancelMode == mode,
                            onClick = {
                                actions.setAutoCancelMode(mode)
                                onModeOpenChange(false)
                                onCountdownOpenChange(false)
                            },
                        )
                    }
                }
                val presets = BathAutoCancelPolicy.presetMinutesFor(state.autoCancelMode)
                val isCustom = state.autoCancelMinutes !in presets
                MochiListRow(
                    title = "倒计时时长",
                    value = "${state.autoCancelMinutes} 分钟",
                    leading = { LitIcon(LitIcons.Clock) },
                    trailing = { ExpandIcon(countdownOpen) },
                    onClick = { onCountdownOpenChange(!countdownOpen) },
                )
                if (countdownOpen) {
                    presets.forEach { min ->
                        MochiListRow(
                            title = "$min 分钟",
                            checked = state.autoCancelMinutes == min,
                            onClick = {
                                actions.setAutoCancelMinutes(min)
                                onCountdownOpenChange(false)
                            },
                        )
                    }
                    MochiListRow(
                        title = "自定义时长",
                        value = if (isCustom) "${state.autoCancelMinutes} 分钟" else null,
                        checked = isCustom,
                        chevron = true,
                        onClick = onOpenCustomCountdown,
                    )
                }
                if (state.autoCancelCanCheckTrades) {
                    MochiListRow(
                        title = if (state.autoCancelChecking) "正在检查流水…" else "立即检查一次流水",
                        subtitle = state.autoCancelLastCheckLabel.ifBlank { null },
                        leading = { LitIcon(LitIcons.Refresh) },
                        trailing = {
                            if (state.autoCancelChecking) {
                                MochiActivityIndicator(size = 16.dp)
                            }
                        },
                        onClick = {
                            if (!state.autoCancelChecking) {
                                actions.checkAutoCancelNow()
                            }
                        },
                    )
                } else if (state.autoCancelCanRetry) {
                    MochiListRow(
                        title = if (state.autoCancelChecking) "正在重试取消…" else "立即重试取消",
                        subtitle = state.autoCancelLastCheckLabel.ifBlank { null },
                        leading = { LitIcon(LitIcons.Refresh) },
                        trailing = {
                            if (state.autoCancelChecking) {
                                MochiActivityIndicator(size = 16.dp)
                            }
                        },
                        onClick = {
                            if (!state.autoCancelChecking) {
                                actions.checkAutoCancelNow()
                            }
                        },
                    )
                }
            }
        }
    }

    item(key = "bath-official") {
        MochiListSection {
            MochiListRow(
                title = "官方澡堂页面",
                leading = { LitIcon(LitIcons.Bath) },
                chevron = true,
                onClick = actions::openOfficial,
            )
        }
    }
}

@Composable
private fun CodeCard(order: ActiveOrderUi) {
    val scheme = MochiTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(
                horizontal = MochiListDefaults.RowPadding,
                vertical = 12.dp,
            ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = order.code.ifBlank { "—" },
                style = MochiTheme.textStyles.largeTitle.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 6.sp,
                ),
                color = scheme.primary,
            )
            Spacer(Modifier.weight(1f))
            if (order.remaining.isNotBlank()) {
                Text(
                    text = order.remaining,
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.primary,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = listOf(order.roomName, order.dateLabel, order.timeRange)
                .filter { it.isNotBlank() }
                .joinToString(" · "),
            style = MochiTheme.textStyles.body,
            color = scheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ExpandIcon(open: Boolean) {
    LitIcon(
        name = if (open) LitIcons.ChevronUp else LitIcons.ChevronDown,
        size = 16.dp,
        tint = MochiTheme.colorScheme.onSurfaceVariant,
        contentDescription = if (open) "收起" else "展开",
    )
}

@Composable
private fun ManageWaterDevicesSheet(
    state: BathUiState,
    onBind: (String) -> Unit,
    onAskOpenValve: (String) -> Unit,
    onAskUnbind: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberMochiSheetState(
        detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
        initial = MochiSheetDetent.Medium,
    )
    LaunchedEffect(Unit) { sheetState.show() }

    var codeDraft by remember { mutableStateOf("") }
    val valid = codeDraft.length == 6 && codeDraft.all(Char::isDigit)

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = "管理水控设备",
            actions = {
                MochiButton(
                    onClick = onDismiss,
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("完成")
                }
            },
        )
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MochiListSection(
                header = "输入 6 位设备号",
                footer = "设备号位于水控机器二维码右侧",
            ) {
                MochiListTextFieldRow(
                    value = codeDraft,
                    onValueChange = { input ->
                        codeDraft = input.filter(Char::isDigit).take(6)
                    },
                    label = "设备号",
                    placeholder = "例如 123456",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MochiButton(
                    onClick = {
                        onBind(codeDraft)
                        codeDraft = ""
                    },
                    modifier = Modifier.weight(1f),
                    style = MochiButtonStyle.Tonal,
                    enabled = valid && !state.deviceManaging,
                    minHeight = 44.dp,
                ) {
                    Text(if (state.deviceManaging) "处理中…" else "绑定设备")
                }
                MochiButton(
                    onClick = { onAskOpenValve(codeDraft) },
                    modifier = Modifier.weight(1f),
                    style = MochiButtonStyle.Filled,
                    enabled = valid && state.valveOpeningCode == null,
                    minHeight = 44.dp,
                ) {
                    Text("临时开阀")
                }
            }

            MochiListSection(header = "已绑定设备") {
                if (state.boundDevices.isEmpty()) {
                    MochiListRow(
                        title = "暂无已绑定设备",
                        leading = { LitIcon(LitIcons.Bath) },
                    )
                } else {
                    state.boundDevices.forEach { device ->
                        MochiListRow(
                            title = "设备号：${device.poscode}",
                            leading = { LitIcon(LitIcons.Bath) },
                            trailing = {
                                MochiButton(
                                    onClick = { onAskUnbind(device.poscode) },
                                    style = MochiButtonStyle.Text,
                                    enabled = !state.deviceManaging,
                                    minHeight = 32.dp,
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                ) {
                                    Text(
                                        text = "解绑",
                                        color = MochiTheme.colorScheme.error,
                                    )
                                }
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}


@Composable
private fun AutoCancelGuideDialog(
    visible: Boolean,
    requireCountdown: Boolean,
    onConfirm: () -> Unit,
) {
    var secondsLeft by remember(visible) {
        mutableStateOf(if (visible && requireCountdown) 2 else 0)
    }
    LaunchedEffect(visible) {
        if (!visible || !requireCountdown) {
            secondsLeft = 0
            return@LaunchedEffect
        }
        secondsLeft = 2
        while (secondsLeft > 0) {
            delay(1_000L)
            secondsLeft--
        }
    }
    MochiDialog(
        visible = visible,
        onDismissRequest = { if (secondsLeft == 0) onConfirm() },
        title = "自动取消方式说明",
        dismissOnBack = secondsLeft == 0,
        dismissOnOutsideTap = secondsLeft == 0,
        actions = persistentListOf(
            MochiDialogAction(
                label = if (secondsLeft > 0) "确认 (${secondsLeft}s)" else "确认",
                role = MochiDialogActionRole.Primary,
                enabled = secondsLeft == 0,
                onClick = onConfirm,
            ),
        ),
    ) {
        MochiDialogScrollContent(maxHeight = MochiDialogScrollContentDefaults.MaxHeight) {
            Text(
                text = "自动取消用于在洗漱结束后自动退订预约码，可以降低忘关设备被他人恶意消费的损失和风险\n" +
                    "1.预约后倒计时（默认） 从预约成功起开始计时，到期自动取消。不依赖消费流水，忘记关淋浴或吹风机都能兜底，适合洗漱时长较固定的情况。\n" +
                    "2.洗完澡后倒计时 淋浴结束并产生第 1 笔浴室流水后才开始计时，更贴合吹头发耗时；但若忘记关淋浴不会产生第 1 笔流水，自动取消将无法触发。\n\n" +
                    "提醒：请合理预估自己的洗浴时间以产生更好的效果",
                style = MochiTheme.textStyles.bodyLarge.copy(
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    letterSpacing = 0.sp,
                ),
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CustomCountdownSheet(
    mode: BathAutoCancelPolicy.Mode,
    currentMinutes: Int,
    onSave: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberMochiSheetState(
        detents = listOf(MochiSheetDetent.Medium),
        initial = MochiSheetDetent.Medium,
    )
    LaunchedEffect(Unit) { sheetState.show() }

    var draft by remember { mutableStateOf(currentMinutes.toString()) }
    val parsed = draft.toIntOrNull()
    val valid = BathAutoCancelPolicy.isValidCustomMinutes(parsed)

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = "自定义倒计时",
            actions = {
                MochiButton(
                    onClick = onDismiss,
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("取消")
                }
            },
        )
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MochiListSection(
                header = "输入 ${BathAutoCancelPolicy.MIN_COUNTDOWN_MINUTES}–${BathAutoCancelPolicy.MAX_COUNTDOWN_MINUTES} 分钟",
            ) {
                MochiListTextFieldRow(
                    value = draft,
                    onValueChange = { input ->
                        draft = input.filter(Char::isDigit).take(3)
                    },
                    label = "分钟",
                    placeholder = "例如 ${BathAutoCancelPolicy.defaultMinutesFor(mode)}",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                MochiButton(
                    onClick = { if (parsed != null) onSave(parsed) },
                    modifier = Modifier.fillMaxWidth(),
                    style = MochiButtonStyle.Filled,
                    enabled = valid,
                    minHeight = 44.dp,
                ) {
                    Text("确定")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private val previewBath = BathUiState(
    bound = true,
    loaded = true,
    selectedCode = "BH01",
    selectedSlot = "18:00-18:30",
    defaultCode = "BH01",
    freeTerminals = 6,
    active = ActiveOrderUi(
        code = "482913",
        roomName = "第一浴室",
        timeRange = "18:00 – 18:30",
        remaining = "还剩 22 分钟",
        dateLabel = "今天",
        orderNo = "20261204001",
    ),
    boundDevices = listOf(
        BoundDeviceUi(poscode = "123456", isActive = true),
        BoundDeviceUi(poscode = "654321", isActive = false),
    ),
    boundDevicesLoaded = true,
    activeValve = ActiveValveUi(
        poscode = "123456",
        elapsedLabel = "已开启 6 分钟",
        staleHint = true,
    ),
    bathrooms = listOf(
        BathroomUi("BH01", "第一浴室", "14:00 – 22:00", listOf("18:00-18:30", "18:30-19:00"), isDefault = true),
        BathroomUi("BH02", "第二浴室", "14:00 – 22:00", listOf("18:00-18:30"), isDefault = false),
    ),
    history = listOf(
        HistoryOrderUi("第一浴室", "已完成", "昨天", "19:00 – 19:30", "302188", canceled = false),
    ),
    autoCancelOn = true,
    autoCancelMode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
    keepAliveOn = true,
    autoCancelMinutes = BathAutoCancelPolicy.DEFAULT_ORDER_MINUTES,
    autoCancelGuideSeen = true,
    autoCancelStatusLabel = "约 30 分钟后自动取消",
    autoCancelLastCheckLabel = "",
)

private object PreviewBathActions : BathActions {
    override fun selectBathroom(code: String) = Unit
    override fun setDefaultBathroom(code: String) = Unit
    override fun selectSlot(slot: String) = Unit
    override fun order() = Unit
    override fun revoke() = Unit
    override fun refresh() = Unit
    override fun openOfficial() = Unit
    override fun dismissMessage() = Unit
    override fun openValve(poscode: String) = Unit
    override fun closeValve() = Unit
    override fun dismissActiveValve() = Unit
    override fun bindDevice(poscode: String) = Unit
    override fun unbindDevice(poscode: String) = Unit
    override fun setAutoCancelEnabled(on: Boolean) = Unit
    override fun setAutoCancelMode(mode: BathAutoCancelPolicy.Mode) = Unit
    override fun enableKeepAliveAndAutoCancel() = Unit
    override fun setAutoCancelMinutes(minutes: Int) = Unit
    override fun checkAutoCancelNow() = Unit
    override fun markAutoCancelGuideSeen() = Unit
}

@Preview(name = "用水服务 · 有用水码", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun BathPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        BathScreen(state = previewBath, actions = PreviewBathActions)
    }
}

@Preview(name = "用水服务 · 深色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun BathDarkPreview() {
    LitTheme(darkTheme = true, dynamicColor = false) {
        BathScreen(state = previewBath, actions = PreviewBathActions)
    }
}

@Preview(name = "用水服务 · 大字号", showBackground = true, widthDp = 411, heightDp = 891, fontScale = 1.6f)
@Composable
private fun BathLargeFontPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        BathScreen(state = previewBath, actions = PreviewBathActions)
    }
}

@Preview(name = "用水服务 · 未绑定", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun BathUnboundPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        BathScreen(state = BathUiState(bound = false), actions = PreviewBathActions)
    }
}