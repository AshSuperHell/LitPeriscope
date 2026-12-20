package com.luolit.app.feature.bath

import androidx.compose.foundation.layout.Arrangement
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
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.theme.LitTheme
import java.time.LocalTime
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiPopoverButton
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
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

/**
 * 澡堂预约页：用水码、选浴室选时段、看空位、下单退订、历史。
 *
 * 页面只负责画。哪些时段能选、还剩几分钟、哪句提示说得对，全在 [BathMapper] ——
 * 纯函数，能在 JVM 单测里跑。这个页面最容易骗人的地方是**用水码过期了还摆着**，
 * 用户拿着一个刷不开的码去澡堂，比页面什么都不显示更糟。
 *
 * 用水码单独占一块大字号：这是全 App 少数「要对着机器念出来」的数字。
 */
@Composable
fun BathScreen(
    state: BathUiState,
    actions: BathActions,
    modifier: Modifier = Modifier,
    nowMinute: Int = BathMapper.nowMinuteOf(LocalTime.now()),
) {
    var confirmRevoke by remember { mutableStateOf(false) }
    var confirmOpenCode by remember { mutableStateOf<String?>(null) }
    var confirmCloseValve by remember { mutableStateOf(false) }
    var confirmUnbindCode by remember { mutableStateOf<String?>(null) }
    var showManageDevices by remember { mutableStateOf(false) }
    // 浴室列表、预约记录默认收起：这两块一展开就是十几行，压得上面的用水码看不见
    var roomsOpen by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    val refreshing = rememberUpdatedState(state.busy)

    MochiLazyCompactTitleScaffold(
        title = "澡堂",
        modifier = modifier,
        navigationIcon = { MochiBackButton() },
        onRefresh = {
            actions.refresh()
            // 让下拉指示器等真实请求结束，而不是调用后立刻收起（与概览页同一套桥接）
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
            nowMinute = nowMinute,
            roomsOpen = roomsOpen,
            historyOpen = historyOpen,
            onRoomsOpenChange = { roomsOpen = it },
            onHistoryOpenChange = { historyOpen = it },
            onAskRevoke = { confirmRevoke = true },
            onAskOpenValve = { code -> confirmOpenCode = code },
            onAskCloseValve = { confirmCloseValve = true },
            onOpenManageDevices = { showManageDevices = true },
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
    nowMinute: Int,
    roomsOpen: Boolean,
    historyOpen: Boolean,
    onRoomsOpenChange: (Boolean) -> Unit,
    onHistoryOpenChange: (Boolean) -> Unit,
    onAskRevoke: () -> Unit,
    onAskOpenValve: (String) -> Unit,
    onAskCloseValve: () -> Unit,
    onOpenManageDevices: () -> Unit,
) {
    // 结果横幅放在最上面：下单成功后要能一眼看到用水码变化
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

    // 没绑定：只能去绑卡，摆一堆选不动的控件没有意义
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
                    // 校园网把用水服务改写成「请使用微信客户端访问」，原地重试一百次也一样，
                    // 得换网络才有用（实测切移动数据立刻恢复）
                    subtitle = if (err.contains("校园网")) "切换移动数据后再下拉刷新" else "下拉可以重试",
                    leading = { LitIcon(LitIcons.Warning) },
                )
            }
        }
    }

    // 接口偶尔会以 Noauthentication 拒绝，而同一份会话读余额正常 ——
    // 这时只能让用户去官方页操作一次，所以入口常驻在这里。
    // 引导语放进 footer：原来它单独占一张卡，等于白吃一整行高度，
    // 而它本来就是「一句提示」，缩成小字反而更醒目。
    item(key = "bath-official") {
        MochiListSection(
            footer = BathMapper.summaryOf(state, nowMinute).ifBlank { null },
        ) {
            MochiListRow(
                title = "官方澡堂页",
                leading = { LitIcon(LitIcons.Bath) },
                chevron = true,
                onClick = actions::openOfficial,
            )
        }
    }

    // 用水码：有订单时唱主角
    val active = state.active
    if (active != null) {
        item(key = "bath-code") {
            MochiListSection(header = "当前用水码", footer = active.remaining.ifBlank { "这一场已经结束了" }) {
                CodeCard(active)
                MochiListButton(
                    text = if (state.revoking) "正在退订…" else "取消这次预约",
                    onClick = onAskRevoke,
                    destructive = true,
                    centered = true,
                )
            }
        }
    }

    // 当前开阀设备：大多数人会在机器端直接关水，因此这里同时提供「远程关阀」与「已在机器上关水」
    val activeValve = state.activeValve
    if (activeValve != null) {
        item(key = "bath-active-valve-header") { SectionSpacer() }
        item(key = "bath-active-valve") {
            val footerText = if (activeValve.staleHint) {
                "若已在机器上直接关水，点「已在机器上关水」清除即可"
            } else {
                "用完后可直接按机器关水，也可以在此远程关阀"
            }
            MochiListSection(header = "正在使用水阀", footer = footerText) {
                MochiListRow(
                    title = "设备号：${activeValve.poscode}",
                    subtitle = activeValve.elapsedLabel.ifBlank { null },
                    leading = { LitIcon(LitIcons.Bath) },
                    trailing = {
                        if (state.valveClosing) {
                            MochiActivityIndicator(size = 16.dp)
                        }
                    },
                )
                MochiListButton(
                    text = if (state.valveClosing) "正在关阀…" else "远程关阀",
                    onClick = onAskCloseValve,
                    destructive = true,
                    centered = true,
                )
                MochiListButton(
                    text = "已在机器上关水",
                    onClick = actions::dismissActiveValve,
                    centered = true,
                )
            }
        }
    }

    // 使用绑定设备：快捷远程开阀，并支持管理设备与临时 6 位码开阀
    item(key = "bath-bound-devices-header") { SectionSpacer() }
    item(key = "bath-bound-devices") {
        MochiListSection(
            header = "使用绑定设备",
            footer = "点选设备号确认后即可远程开阀",
        ) {
            if (state.boundDevices.isEmpty()) {
                MochiListRow(
                    title = if (state.boundDevicesLoaded) "暂无绑定设备" else "下拉刷新读取绑定设备",
                    subtitle = "可在下方绑定或直接输入 6 位设备号开阀",
                    leading = { LitIcon(LitIcons.Bath) },
                )
            } else {
                state.boundDevices.forEach { device ->
                    val isOpening = state.valveOpeningCode == device.poscode
                    MochiListRow(
                        title = "设备号：${device.poscode}",
                        subtitle = if (device.isActive) "本地记录为开启中，点此可重新开阀" else "点击远程开阀",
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

    // 选浴室：不再把整列铺在页面里，改成右侧胶囊弹出选（和考试页日期/周次同一套控件），
    // 收起时只有一行，用水码不会被十几间浴室挤到看不见。
    if (state.bathrooms.isNotEmpty()) {
        item(key = "bath-rooms-header") { SectionSpacer() }
        item(key = "bath-rooms") {
            MochiListSection(header = "浴室") {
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
                                            // 弹出层里只有一列胶囊，放不下副标题：
                                            // 约完的浴室直接把结论缀在名字后面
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
                            // 颜色照抄日期胶囊：不透明 container 底 + content 字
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
        }
    }

    // 选时段
    val selected = state.selectedBathroom
    if (selected != null && selected.slots.isNotEmpty() && active == null) {
        item(key = "bath-slots-header") { SectionSpacer() }
        item(key = "bath-slots") {
            MochiListSection(header = "时段 · ${selected.name}") {
                selected.slots.forEach { slot ->
                    val isSelected = slot == state.selectedSlot
                    MochiListRow(
                        title = BathMapper.slotLabelOf(slot),
                        // 空位数只挂在选中那一行。每行都查一次接口太浪费，
                        // 而「哪一场还有位」正是选了才知道的事。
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
                MochiListButton(
                    text = when {
                        state.ordering -> "正在预约…"
                        state.selectedSlot.isBlank() -> "先选一个时段"
                        else -> "预约这个时段"
                    },
                    onClick = actions::order,
                    centered = true,
                )
            }
        }
    }

    // 历史：默认只留一行「最近预约 · N 条」，点开才铺记录
    if (state.history.isNotEmpty()) {
        item(key = "bath-history-header") { SectionSpacer() }
        item(key = "bath-history") {
            MochiListSection {
                MochiListRow(
                    title = "最近预约",
                    subtitle = "${state.history.size} 条",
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

    // 什么可操作的都没有时，说清为什么
    if (state.loaded && state.bathrooms.isEmpty()) {
        item(key = "bath-empty") {
            MochiEmptyState(
                title = "今天没有开放的浴室",
                message = "可能是维护或者还没到开放时间。下拉可以再查一次。",
                icon = { LitIcon(LitIcons.Bath, size = 40.dp) },
            )
        }
    }
}

/**
 * 用水码卡。
 *
 * 码单独占一行、字距拉开：这是要对着澡堂机器念的数字，字形挤在一起容易念错一位。
 * 下面的浴室、时段、日期排成一行小字，够确认「这是哪一场」。
 */
@Composable
private fun CodeCard(order: ActiveOrderUi) {
    val scheme = MochiTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(
                horizontal = MochiListDefaults.RowPadding,
                vertical = 18.dp,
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

/** 折叠指示：展开朝上、收起朝下 —— 和列表右侧的 chevron 区分开，不表示跳转。 */
@Composable
private fun ExpandIcon(open: Boolean) {
    LitIcon(
        name = if (open) LitIcons.ChevronUp else LitIcons.ChevronDown,
        size = 16.dp,
        tint = MochiTheme.colorScheme.onSurfaceVariant,
        contentDescription = if (open) "收起" else "展开",
    )
}

/** 绑定设备管理与临时 6 位设备号开阀弹层。 */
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

/** 分组之间的空档。Mochi 的分组卡片自带上下留白，这里只补一点点。 */
@Composable
private fun SectionSpacer() {
    Spacer(Modifier.height(4.dp))
}

/* ---------------- 预览 ---------------- */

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
}

@Preview(name = "澡堂 · 有用水码", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun BathPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        BathScreen(state = previewBath, actions = PreviewBathActions)
    }
}

@Preview(name = "澡堂 · 深色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun BathDarkPreview() {
    LitTheme(darkTheme = true, dynamicColor = false) {
        BathScreen(state = previewBath, actions = PreviewBathActions)
    }
}

@Preview(name = "澡堂 · 大字号", showBackground = true, widthDp = 411, heightDp = 891, fontScale = 1.6f)
@Composable
private fun BathLargeFontPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        BathScreen(state = previewBath, actions = PreviewBathActions)
    }
}

@Preview(name = "澡堂 · 未绑定", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun BathUnboundPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        BathScreen(state = BathUiState(bound = false), actions = PreviewBathActions)
    }
}