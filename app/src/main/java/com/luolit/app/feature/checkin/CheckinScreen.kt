package com.luolit.app.feature.checkin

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
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.theme.LitTheme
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

/**
 * 智能查寝页：今日状态、当前位置距离、一键签到。
 *
 * 页面只负责画。**能不能签、为什么不能签、按钮该写什么字**全在 [CheckinMapper] ——
 * 纯函数，能在 JVM 单测里跑。这里最容易骗人的地方是把「不能签」笼统说成
 * 「暂不可签到」：用户看不出是该等时段、该去现场扫码，还是本来就什么都不用做。
 *
 * 「一键签到」与「打开官方页」是同一个按钮位的**两种行为**，不是并排两个按钮：
 * 定位签到写「一键签到」，扫码签到写「打开官方查寝页扫码」。分开摆两个的话，
 * 扫码学校的用户会一直点那个永远失败的那个。
 */
@Composable
fun CheckinScreen(
    state: CheckinUiState,
    actions: CheckinActions,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val busy = rememberUpdatedState(state.busy || state.signing)
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        // 授权则立即定位，拒绝也交由 Controller 给出明确提示，避免静默无反应
        actions.locateNow()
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

    MochiLazyCompactTitleScaffold(
        title = "查寝",
        modifier = modifier,
        navigationIcon = { MochiBackButton() },
        onRefresh = {
            actions.refresh()
            // 让下拉指示器等真实请求结束，而不是调用后立刻收起（与概览页同一套桥接）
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
        checkinItems(state = state, actions = actions, onLocateClick = onLocateClick)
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

    // 没绑定：查寝用的是校园卡那份会话，摆按钮也点不动
    if (!state.bound) {
        if (message != null) {
            item(key = "checkin-message") {
                MochiListSection {
                    MochiListRow(
                        title = message,
                        subtitle = if (state.messageErr) "再试一次，或者下拉刷新看看现在的状态" else null,
                        leading = { LitIcon(if (state.messageErr) LitIcons.Warning else LitIcons.Success) },
                        onClick = actions::dismissMessage,
                    )
                }
            }
        }
        item(key = "checkin-unbound") {
            MochiEmptyState(
                title = "还没绑定统一身份",
                message = "查寝用的是校园卡那份登录。到「设置 → 账户 → 统一身份」绑一次就行。",
                icon = { LitIcon(LitIcons.Card, size = 40.dp) },
            )
        }
        return
    }

    // ---- 第 1 块：今日状态（操作回执 / 错误 / 状态合并在一张卡） ----
    item(key = "checkin-status") {
        MochiListSection(header = "今日状态") {
            if (message != null) {
                MochiListRow(
                    title = message,
                    subtitle = if (state.messageErr) "再试一次，或者下拉刷新看看现在的状态" else null,
                    leading = { LitIcon(if (state.messageErr) LitIcons.Warning else LitIcons.Success) },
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
        }
    }

    // ---- 第 2 块：签到位置 + 签到按钮 ----
    item(key = "checkin-location") {
        MochiListSection(header = "签到位置", footer = CheckinMapper.footerOf(state)) {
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
            // 未定位时也必须暴露定位入口：否则主按钮写着「先获取当前位置」却因未定位保持禁用，页面死锁
            if (state.distanceMeters != null || (state.mode == SignMode.Location && !state.signed)) {
                MochiListButton(
                    text = when {
                        state.locating -> "正在定位…"
                        state.distanceMeters != null -> "重新获取当前位置"
                        else -> "获取当前位置"
                    },
                    onClick = onLocateClick,
                    centered = true,
                )
            }
            ActionButton(state, actions)
        }
    }

    // ---- 第 3 块：打开官方查寝页 ----
    if (!CheckinMapper.buttonOpensOfficial(state)) {
        item(key = "checkin-official") {
            MochiListSection {
                MochiListRow(
                    title = "打开官方查寝页",
                    leading = { LitIcon(LitIcons.CheckinOfficial) },
                    chevron = true,
                    onClick = actions::openOfficial,
                )
            }
        }
    }
}

/**
 * 今日状态那一行。
 *
 * 图标只有三态：已签（实心勾）、现在能签（空心圈）、其它（灰色空心圈）。
 * 「其它」底下还有六种不同原因，那些写在副标题里 —— 硬挤成六个图标反而认不出来。
 */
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

/** 「距此 12 米，允许 100 米内 · 定位精度 8 米」。 */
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

/**
 * 主按钮。
 *
 * 只用 [MochiListSection] 包一层的原因：同一块区域里它已经有卡片的留白与圆角，
 * 再叠 [MochiButton] 自己的外边距会缩进两截。
 */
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

/* ---------------- 预览 ---------------- */

private object PreviewCheckinActions : CheckinActions {
    override fun sign() = Unit
    override fun locateNow() = Unit
    override fun refresh() = Unit
    override fun openOfficial() = Unit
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