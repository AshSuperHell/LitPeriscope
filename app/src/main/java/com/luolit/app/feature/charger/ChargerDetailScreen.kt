package com.luolit.app.feature.charger

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.LitStatusPill
import com.luolit.app.core.designsystem.component.emph
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/** 充电桩详情：设备编号、站点位置、每个插座的序号与实时状态。 */
@Composable
fun ChargerDetailScreen(
    state: ChargerDetailUiState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val loading = rememberUpdatedState(state.loading)
    val context = LocalContext.current

    MochiLazyCompactTitleScaffold(
        title = state.name.ifBlank { "充电桩" },
        modifier = modifier,
        navigationIcon = { MochiBackButton() },
        onRefresh = {
            onRefresh()
            val started = withTimeoutOrNull(1_500) {
                snapshotFlow { loading.value }.first { it }
            }
            if (started == true) {
                withTimeoutOrNull(20_000) {
                    snapshotFlow { loading.value }.first { !it }
                }
            }
        },
    ) {
        if (!state.loaded && state.loading) {
            item(key = "detail-loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 96.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MochiActivityIndicator(size = 32.dp)
                }
            }
            return@MochiLazyCompactTitleScaffold
        }

        val fatalError = state.error?.takeIf { !state.loaded }
        if (fatalError != null) {
            item(key = "detail-error") {
                MochiEmptyState(
                    title = "读取充电桩详情失败",
                    message = fatalError,
                    icon = { LitIcon(LitIcons.Warning, size = 44.dp) },
                    action = {
                        MochiButton(
                            onClick = onRefresh,
                            style = MochiButtonStyle.Tonal,
                        ) {
                            Text("重试")
                        }
                    },
                )
            }
            return@MochiLazyCompactTitleScaffold
        }

        if (state.loaded) {
            state.error?.let { error ->
                item(key = "detail-refresh-error") {
                    MochiListSection {
                        MochiListRow(
                            title = error,
                            subtitle = "下拉可以重试",
                            leading = { LitIcon(LitIcons.Warning) },
                        )
                    }
                }
            }

            item(key = "detail-ports") {
                MochiListSection(header = "插座状态") {
                    PortsCard(state)
                }
            }

            item(key = "detail-info") {
                MochiListSection(header = "设备信息") {
                    MochiListRow(
                        title = "设备编号",
                        value = state.sn.ifBlank { "—" },
                        leading = { LitIcon(LitIcons.Charging) },
                    )
                    if (state.stationName.isNotBlank()) {
                        MochiListRow(title = "所属站点", subtitle = state.stationName)
                    }
                    if (state.address.isNotBlank()) {
                        val canNavigate = state.lat != null && state.lng != null
                        MochiListRow(
                            title = "位置",
                            subtitle = state.address,
                            trailing = if (canNavigate) {
                                {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = "导航",
                                            style = MochiTheme.textStyles.body,
                                            color = MochiTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                        LitIcon(
                                            name = "chevron-forward",
                                            size = 16.dp,
                                            tint = MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                            onClick = if (canNavigate) {
                                {
                                    if (!openNavigation(context, state)) {
                                        Toast.makeText(
                                            context,
                                            "未找到可用的地图应用",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }
                            } else {
                                null
                            },
                        )
                    }
                    if (state.serviceTel.isNotBlank()) {
                        MochiListRow(title = "客服电话", value = state.serviceTel)
                    }
                }
            }

            if (state.priceLines.isNotEmpty()) {
                item(key = "detail-price") {
                    MochiListSection(header = "计费规则") {
                        state.priceLines.forEach { line ->
                            MochiListRow(title = line)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 拉起地图导航：优先系统 geo 协议，找不到地图应用时退回高德网页导航。
 * 坐标来自接口/目录，与距离计算共用同一坐标系（GCJ-02）。
 */
private fun openNavigation(context: Context, state: ChargerDetailUiState): Boolean {
    val lat = state.lat ?: return false
    val lng = state.lng ?: return false
    val label = state.stationName.ifBlank { state.name }.ifBlank { "充电站" }
    val point = "$lat,$lng"
    // geo 的 q 名称直接传中文：部分地图 App 不会对括号里的名称做 URL 解码，预先编码会显示成 %E6...
    val geo = Uri.parse("geo:$point?q=$point($label)")
    // 网页兜底只传坐标，名称交给高德按坐标反查 POI，避免二次编码/乱码
    val web = Uri.parse(
        "https://uri.amap.com/navigation?to=$lng,$lat&mode=car&coordinate=gaode&callnative=1",
    )
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, geo))
        true
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, web))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}

@Composable
private fun PortsCard(state: ChargerDetailUiState) {
    val scheme = MochiTheme.colorScheme
    val idleColor = if (scheme.isDark) IdleGreenDark else IdleGreenLight
    MochiListCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = state.summary,
                    style = emph(MochiTheme.textStyles.subhead, FontWeight.SemiBold),
                    color = when {
                        state.ports.isEmpty() -> scheme.onSurfaceVariant
                        state.offlineCount == state.ports.size -> scheme.error
                        state.freeCount > 0 -> idleColor
                        else -> scheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "共 ${state.totalPorts} 个",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.size(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.freeCount > 0) {
                    LitStatusPill("空闲 ${state.freeCount}", idleColor)
                }
                if (state.busyCount > 0) {
                    LitStatusPill(
                        "占用 ${state.busyCount}",
                        scheme.onSurfaceVariant,
                        container = scheme.surfaceContainerHigh,
                    )
                }
                if (state.errorCount > 0) {
                    LitStatusPill("故障 ${state.errorCount}", scheme.error)
                }
                if (state.offlineCount > 0) {
                    LitStatusPill("离线 ${state.offlineCount}", scheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.size(14.dp))
            if (state.ports.isEmpty()) {
                Text(
                    text = "该设备暂时没有插座数据",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            } else {
                state.ports.chunked(PORTS_PER_ROW).forEachIndexed { rowIndex, chunk ->
                    if (rowIndex > 0) Spacer(Modifier.size(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) {
                        for (column in 0 until PORTS_PER_ROW) {
                            val port = chunk.getOrNull(column)
                            if (port == null) {
                                Spacer(Modifier.weight(1f))
                            } else {
                                PortCell(port, Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PortCell(port: ChargerPortItem, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    val idleColor = if (scheme.isDark) IdleGreenDark else IdleGreenLight
    val isIdle = port.status == "IDLE"
    val isBusy = port.status == "CHARGING"
    val isError = port.status == "ERROR"
    val shape: Shape = if (isIdle) RoundedCornerShape(12.dp) else CircleShape
    val fill: Color = when {
        isIdle -> idleColor
        isBusy -> scheme.surfaceContainerHigh
        isError -> scheme.error
        else -> Color.Transparent
    }
    val contentColor: Color = when {
        isIdle -> if (scheme.isDark) IdleContentDark else Color.White
        isBusy -> scheme.onSurfaceVariant
        isError -> scheme.onError
        else -> scheme.onSurfaceVariant
    }
    val labelColor: Color = when {
        isIdle -> idleColor
        isBusy -> scheme.onSurfaceVariant
        isError -> scheme.error
        else -> scheme.onSurfaceVariant
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(shape)
                .then(
                    if (fill == Color.Transparent) {
                        Modifier.border(1.5.dp, scheme.outline, shape)
                    } else {
                        Modifier.background(fill, shape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = port.number.toString(),
                style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
            )
        }
        Spacer(Modifier.size(4.dp))
        Text(
            text = port.label,
            style = MochiTheme.textStyles.footnote,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val IdleGreenLight = Color(0xFF16A34A)
private val IdleGreenDark = Color(0xFF22C55E)
private val IdleContentDark = Color(0xFF052E16)
private const val PORTS_PER_ROW = 5
