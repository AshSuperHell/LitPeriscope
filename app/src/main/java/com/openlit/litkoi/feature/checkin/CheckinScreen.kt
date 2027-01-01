package com.openlit.litkoi.feature.checkin

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.openlit.litkoi.core.designsystem.icon.LitIcon
import com.openlit.litkoi.core.designsystem.icon.LitIcons
import com.openlit.litkoi.core.designsystem.theme.LitTheme
import com.openlit.litkoi.feature.attendance.AttendanceActions
import com.openlit.litkoi.feature.attendance.AttendanceUiState
import com.openlit.litkoi.feature.attendance.attendanceItems
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

//不能签的原因要逐条说清：等时段、去现场扫码、本来就不用签。
@Composable
fun CheckinScreen(
    state: CheckinUiState,
    actions: CheckinActions,
    attendanceState: AttendanceUiState = AttendanceUiState(),
    attendanceActions: AttendanceActions? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val attendance = attendanceActions ?: PreviewAttendanceActions
    val busy = rememberUpdatedState(
        state.busy || state.signing || attendanceState.busy || attendanceState.signingTask != null,
    )
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        //授权则立即定位，拒绝也交由 Controller 给出明确提示，避免静默无反应
        actions.locateNow()
    }
    val attendanceLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        attendance.locateNow()
    }
    val onLocateClick: () -> Unit = {
        if (hasLocationPermission(context)) {
            actions.locateNow()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }
    val onAttendanceLocateClick: () -> Unit = {
        if (hasLocationPermission(context)) {
            attendance.locateNow()
        } else {
            attendanceLocationLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }

    MochiLazyCompactTitleScaffold(
        title = "签到",
        modifier = modifier,
        navigationIcon = { MochiBackButton() },
        onRefresh = {
            attendance.refresh()
            actions.refresh()
            val started = withTimeoutOrNull(1_500) {
                snapshotFlow { busy.value }.first { it }
            }
            if (started == true) {
                withTimeoutOrNull(20_000) {
                    snapshotFlow { busy.value }.first { !it }
                }
            }
        },
    ) {
        if (!state.bound && !attendanceState.bound) {
            item(key = "checkin-unbound") {
                MochiEmptyState(
                    title = "还没登录统一身份",
                    message = "到「设置 → 账户 → 统一身份认证」登录一次就行。",
                    icon = { LitIcon(LitIcons.Card, size = 40.dp) },
                )
            }
        } else {
            attendanceItems(
                state = attendanceState,
                actions = attendance,
                onLocateClick = onAttendanceLocateClick,
            )
            if (state.bound) {
                checkinItems(state = state, actions = actions, onLocateClick = onLocateClick)
            }
            officialItems(
                checkinBound = state.bound,
                attendanceBound = attendanceState.bound,
                actions = actions,
                attendance = attendance,
            )
        }
    }
}

private fun hasLocationPermission(context: Context): Boolean {
    val fine = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED
    return fine || coarse
}

private fun LazyListScope.checkinItems(
    state: CheckinUiState,
    actions: CheckinActions,
    onLocateClick: () -> Unit,
) {
    val message = state.message

    if (!state.bound) return

    item(key = "checkin-status") {
        MochiListSection(header = "晚间查寝", footer = CheckinMapper.footerOf(state)) {
            if (message != null && state.messageErr) {
                MochiListRow(
                    title = message,
                    subtitle = "再试一次，或者下拉刷新看看现在的状态",
                    leading = { LitIcon(LitIcons.Warning) },
                    onClick = actions::dismissMessage,
                )
            }
            state.error?.let { err ->
                MochiListRow(
                    title = err,
                    subtitle = "下拉可以重试",
                    leading = { LitIcon(LitIcons.Warning) },
                )
            }
            StatusRow(state)
            if (state.canSign && !state.signed && state.mode == SignMode.Location) {
                if (state.distanceMeters != null) {
                    MochiListRow(
                        title = state.nearestName.ifBlank { "最近签到点" },
                        subtitle = locationSubtitle(state),
                        leading = {
                            LitIcon(
                                name = LitIcons.Pin,
                                tint = when (state.inRange) {
                                    true -> MochiTheme.colorScheme.primary
                                    false -> MochiTheme.colorScheme.error
                                    null -> MochiTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        },
                        value = when (state.inRange) {
                            true -> "在范围内"
                            false -> "超出范围"
                            null -> null
                        },
                    )
                }
                MochiListButton(
                    text = when {
                        state.locating -> "正在定位…"
                        state.distanceMeters != null -> "重新获取当前位置"
                        else -> "获取当前位置"
                    },
                    onClick = onLocateClick,
                    centered = true,
                )
                if (state.inRange == true) {
                    ActionButton(state, actions)
                }
            } else if (!state.signed && state.loaded && CheckinMapper.buttonOpensOfficial(state)) {
                ActionButton(state, actions)
            }
        }
    }
}

private fun LazyListScope.officialItems(
    checkinBound: Boolean,
    attendanceBound: Boolean,
    actions: CheckinActions,
    attendance: AttendanceActions,
) {
    if (!checkinBound && !attendanceBound) return
    item(key = "sign-official") {
        MochiListSection(header = "官方入口") {
            if (attendanceBound) {
                MochiListRow(
                    title = "官方签到页",
                    leading = { LitIcon(LitIcons.CheckinOfficial) },
                    chevron = true,
                    onClick = { attendance.openOfficial(null) },
                )
            }
            if (checkinBound) {
                MochiListRow(
                    title = "官方查寝页",
                    leading = { LitIcon(LitIcons.CheckinOfficial) },
                    chevron = true,
                    onClick = actions::openOfficial,
                )
            }
        }
    }
}

@Composable
private fun StatusRow(state: CheckinUiState) {
    val scheme = MochiTheme.colorScheme
    val tint = if (state.signed || state.canSign) scheme.primary else scheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MochiListDefaults.RowPadding, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LitIcon(
            name = if (state.signed) LitIcons.Checkmark else LitIcons.Pending,
            size = 26.dp,
            tint = tint,
            filled = state.signed,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = state.statusText.ifBlank { "还没读到状态" },
                style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold),
                color = if (state.signed) tint else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.statusDetail.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = state.statusDetail,
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun locationSubtitle(state: CheckinUiState): String? {
    val dist = state.distanceMeters ?: return null
    val allow = state.allowMeters
    val parts = buildList {
        add(
            when (state.inRange) {
                true -> if (allow != null) "距此 $dist 米，允许 $allow 米内" else "距此 $dist 米"
                false -> if (allow != null) "距此 $dist 米，超出 $allow 米" else "距此 $dist 米"
                null -> "距此 $dist 米"
            },
        )
        state.accuracyMeters?.let { add("定位精度 $it 米") }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun ActionButton(state: CheckinUiState, actions: CheckinActions) {
    val opensOfficial = CheckinMapper.buttonOpensOfficial(state)
    MochiButton(
        onClick = { if (opensOfficial) actions.openOfficial() else actions.sign() },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MochiListDefaults.RowPadding, vertical = 12.dp),
        enabled = CheckinMapper.buttonEnabledOf(state),
        style = MochiButtonStyle.Filled,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LitIcon(
                name = when {
                    state.signed -> LitIcons.Checkmark
                    opensOfficial -> LitIcons.CheckinOfficial
                    else -> LitIcons.Pin
                },
                size = 18.dp,
                filled = state.signed,
            )
            Text(
                text = CheckinMapper.buttonLabelOf(state),
                style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}


private object PreviewCheckinActions : CheckinActions {
    override fun sign() = Unit
    override fun locateNow() = Unit
    override fun refresh() = Unit
    override fun openOfficial() = Unit
    override fun dismissMessage() = Unit
}

private object PreviewAttendanceActions : AttendanceActions {
    override fun refresh() = Unit
    override fun locateNow() = Unit
    override fun sign(rwbh: String) = Unit
    override fun openOfficial(rwbh: String?) = Unit
    override fun dismissMessage() = Unit
}

private val previewCheckin = CheckinUiState(
    bound = true,
    loaded = true,
    statusText = "可立即签到",
    statusDetail = "在签到时段内，核对下面的位置后点签到",
    canSign = true,
    mode = SignMode.Location,
    nearestName = "1 号宿舍楼",
    distanceMeters = 12,
    allowMeters = 100,
    inRange = true,
    accuracyMeters = 8,
)

@Preview(name = "查寝 · 可签到", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun CheckinPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        CheckinScreen(state = previewCheckin, actions = PreviewCheckinActions)
    }
}

@Preview(name = "查寝 · 已签到", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun CheckinSignedPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        CheckinScreen(
            state = CheckinUiState(
                bound = true,
                loaded = true,
                signed = true,
                signedAt = "21:03",
                statusText = "已签到",
                statusDetail = "今天 21:03 签到成功",
                mode = SignMode.Location,
            ),
            actions = PreviewCheckinActions,
        )
    }
}

@Preview(name = "查寝 · 扫码签到", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun CheckinQrPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        CheckinScreen(
            state = CheckinUiState(
                bound = true,
                loaded = true,
                statusText = "未到时段",
                statusDetail = "这学期用的是扫码签到，要到现场用官方页扫",
                mode = SignMode.QrCode,
            ),
            actions = PreviewCheckinActions,
        )
    }
}

@Preview(name = "查寝 · 未绑定", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun CheckinUnboundPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        CheckinScreen(state = CheckinUiState(bound = false), actions = PreviewCheckinActions)
    }
}