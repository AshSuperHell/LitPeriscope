package com.luolit.app.feature.charger

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.luolit.app.core.designsystem.component.LitStatusPill
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.model.ChargerArea
import com.luolit.app.model.ChargerSort
import com.luolit.app.model.ChargerUiState
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiPopoverButton
import ui.feice.mochi.basic.MochiSearchToolbar
import ui.feice.mochi.basic.MochiToolbarScaffold
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.MochiTheme

/**
 * 充电桩页：顶部一排控制项（位置、搜索、排序筛选），下面是当前区域的设备列表。
 *
 * 列表按距离递增；筛选器切到「空闲最多」时按可用插座数倒序，再看距离。
 * 右下角定位按钮请求系统定位权限并读取真实位置，没权限时退回开元校区坐标。
 */
@Composable
fun ChargerScreen(
    state: ChargerListUiState,
    actions: ChargerActions,
    onOpenCharger: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val refreshing = rememberUpdatedState(state.refreshing || state.loading)
    val listState = rememberLazyListState()
    var areaOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var priceOpen by remember { mutableStateOf(false) }

    val visibleIds = state.items.map { it.id }
    // 兜底补拉当前可见但尚未拿到状态的设备（进入/切校区已一次拉齐当前校区全部设备，缓存命中的不重复请求）
    LaunchedEffect(visibleIds, state.loaded, state.loading, state.refreshing, state.error) {
        if (state.loaded && !state.loading && !state.refreshing && state.error == null && visibleIds.isNotEmpty()) {
            actions.ensureStatuses(visibleIds)
        }
    }
    val areaItems = remember {
        persistentListOf(
            MochiItem(ChargerArea.Kaiyuan.label),
            MochiItem(ChargerArea.Wangcheng.label),
            MochiItem(ChargerArea.Jiudu.label),
        )
    }
    val sortItems = remember {
        persistentListOf(
            MochiItem(ChargerSort.Distance.label),
            MochiItem(ChargerSort.Available.label),
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            hasLocationPermission(context)
        actions.onLocationPermissionResult(granted)
    }
    val requestLocation: () -> Unit = {
        if (hasLocationPermission(context)) {
            actions.locateNow()
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }

    MochiToolbarScaffold(
        modifier = modifier,
        toolbar = {
            MochiSearchToolbar(
                query = state.query,
                onQueryChange = actions::updateQuery,
                placeholder = "搜索名称或编号",
                // 不要底部实色渐隐：否则玻璃只会取样到页面底色，看起来像纯色胶囊
                edgeColor = Color.Transparent,
                modifier = Modifier.align(Alignment.BottomCenter),
                trailing = {
                    MochiBarIconButton(
                        onClick = requestLocation,
                        contentKey = "locate",
                        navId = "charger.locate",
                    ) {
                        LocatingPin(
                            locating = state.locating,
                            contentDescription = if (state.hasLocationPermission) {
                                "重新定位当前位置"
                            } else {
                                "开启定位"
                            },
                        )
                    }
                },
            )
        },
    ) {
        MochiLazyCompactTitleScaffold(
            title = "充电桩",
            listState = listState,
            navigationIcon = { MochiBackButton() },
            onRefresh = {
                actions.refresh()
                // 等真实刷新结束，下拉指示器才收起（与澡堂、查寝同一套桥接）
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
            item(key = "charger-filters") {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MochiDropdown(
                            expanded = areaOpen,
                            onExpandedChange = { areaOpen = it },
                            items = areaItems,
                            selectedIndex = state.area.ordinal,
                            onItemClick = { index ->
                                ChargerArea.entries.getOrNull(index)?.let(actions::selectArea)
                            },
                            buttonMinHeight = 40.dp,
                            buttonPadding = PaddingValues(horizontal = 14.dp),
                            menuWidth = 200.dp,
                            buttonContent = {
                                Text(
                                    text = state.area.label,
                                    maxLines = 1,
                                )
                            },
                        )
                        MochiDropdown(
                            expanded = sortOpen,
                            onExpandedChange = { sortOpen = it },
                            items = sortItems,
                            selectedIndex = state.sort.ordinal,
                            onItemClick = { index ->
                                ChargerSort.entries.getOrNull(index)?.let(actions::selectSort)
                            },
                            buttonMinHeight = 40.dp,
                            buttonPadding = PaddingValues(horizontal = 14.dp),
                            menuWidth = 160.dp,
                            buttonContent = {
                                Text(
                                    text = state.sort.label,
                                    maxLines = 1,
                                )
                            },
                        )
                        MochiPopoverButton(
                            expanded = priceOpen,
                            onExpandedChange = { priceOpen = it },
                            width = 300.dp,
                            behavior = MochiDropdownDefaults.behavior(align = MochiAlign.End),
                            buttonMinHeight = 40.dp,
                            buttonPadding = PaddingValues(0.dp),
                            popover = {
                                PriceRulesPanel(state)
                            },
                            buttonContent = {
                                Box(
                                    modifier = Modifier.size(40.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    LitIcon(
                                        name = LitIcons.Billing,
                                        contentDescription = "计费规则",
                                    )
                                }
                            },
                        )
                    }
                    LocationHint(
                        state = state,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }

        if (!state.loaded && state.loading) {
            item(key = "charger-loading") {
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
            item(key = "charger-error") {
                MochiEmptyState(
                    title = "读取充电桩失败",
                    message = fatalError,
                    icon = { LitIcon(LitIcons.Warning, size = 44.dp) },
                    action = {
                        MochiButton(
                            onClick = actions::refresh,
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
            // 已有内容但这次刷新失败：保留列表，只提示一句
            state.error?.let { error ->
                item(key = "charger-refresh-error") {
                    MochiListSection {
                        MochiListRow(
                            title = error,
                            subtitle = "下拉可以重试",
                            leading = { LitIcon(LitIcons.Warning) },
                        )
                    }
                }
            }

            if (state.items.isEmpty()) {
                item(key = "charger-empty") {
                    MochiEmptyState(
                        title = if (state.query.isBlank()) "这里还没有充电桩" else "没有匹配的充电桩",
                        message = if (state.query.isBlank()) {
                            "切换到其他校区再看看。"
                        } else {
                            "换个关键词，或清空搜索后再看。"
                        },
                        icon = { LitIcon(LitIcons.Charging, size = 44.dp) },
                    )
                }
            } else {
                val header = buildString {
                    if (state.query.isBlank()) {
                        append("${state.area.label}  ${state.matchedCount} 台设备")
                    } else {
                        append("搜索「${state.query.trim()}」  ${state.matchedCount} 台设备")
                    }
                    if (state.refreshing) {
                        append("  ·  正在刷新…")
                    } else {
                        state.areaFreePorts?.let { append("  ·  空闲 $it 个插座") }
                    }
                }
                mochiListSection(
                    key = "charger-list",
                    header = header,
                ) {
                    rows(state.items, key = { it.id }) { item ->
                        MochiListRow(
                            title = item.title,
                            subtitle = item.subtitle.takeIf { it.isNotBlank() },
                            value = item.distanceLabel,
                            leading = { ChargerLoadRing(item) },
                            status = { ChargerStatusChip(item) },
                            chevron = true,
                            onClick = { onOpenCharger(item.id) },
                        )
                    }
                }
                if (state.hasMore) {
                    item(key = "charger-load-more") {
                        val remaining = (state.matchedCount - state.items.size).coerceAtLeast(0)
                        val nextBatch = minOf(remaining, ChargerUiState.PAGE_SIZE)
                        MochiButton(
                            onClick = actions::loadMore,
                            enabled = !state.loadingMore,
                            style = MochiButtonStyle.Tonal,
                            minHeight = 40.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                if (state.loadingMore) {
                                    "正在加载…"
                                } else {
                                    "加载更多 $nextBatch 台（剩余 $remaining 台）"
                                },
                            )
                        }
                    }
                }
            }
        }

        // 给底部悬浮搜索栏留出滚动空间，最后一行可完整露出
        item(key = "charger-bottom-spacer") {
            Spacer(Modifier.height(96.dp))
        }
        }
    }
}

@Composable
private fun PriceRulesPanel(state: ChargerListUiState) {
    val scheme = MochiTheme.colorScheme
    Text(
        text = "${state.area.label} 计费规则",
        style = MochiTheme.textStyles.subhead,
        color = scheme.onSurface,
    )
    Spacer(Modifier.height(8.dp))
    when {
        state.priceLoading -> Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MochiActivityIndicator(size = 18.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "正在读取计费规则…",
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
            )
        }
        state.priceLines.isNotEmpty() -> state.priceLines.forEachIndexed { index, line ->
            if (index > 0) Spacer(Modifier.height(6.dp))
            Text(
                text = line,
                style = MochiTheme.textStyles.body,
                color = scheme.onSurface,
            )
        }
        else -> Text(
            text = "暂无计费信息，以下单页面为准",
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LocatingPin(
    locating: Boolean,
    contentDescription: String,
) {
    if (locating) {
        MochiActivityIndicator(
            modifier = Modifier.size(20.dp),
            size = 20.dp,
            color = LocalContentColor.current,
        )
    } else {
        LitIcon(
            name = LitIcons.Pin,
            contentDescription = contentDescription,
        )
    }
}

@Composable
private fun LocationHint(
    state: ChargerListUiState,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LitIcon(
            name = LitIcons.Pin,
            size = 14.dp,
            tint = if (state.usingRealLocation) scheme.primary else scheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = when {
                state.locating -> "正在获取当前位置…"
                state.usingRealLocation -> "已使用系统当前位置"
                state.hasLocationPermission -> state.locationHint
                else -> "未授权定位，已使用开元校区位置 · 点右下角授权"
            },
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 列表左侧容量环：弧长 = 空闲插座 / 总插座，占用超过 75% 时变红，其余绿色；
 * 离线画红色叉，状态未知画灰色空环。
 */
@Composable
private fun ChargerLoadRing(item: ChargerItemUi, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    val green = if (scheme.isDark) Color(0xFF22C55E) else Color(0xFF16A34A)
    val red = scheme.error
    val total = item.totalPorts
    val free = item.availableCount
    val ratio = if (free != null && total > 0) {
        (free.toFloat() / total).coerceIn(0f, 1f)
    } else {
        0f
    }
    val known = free != null && total > 0
    val congested = known && (1f - ratio) > 0.75f
    val ringColor = if (congested) red else green
    val unknown = item.tone == ChargerTone.Unknown || !known
    Canvas(modifier.fillMaxSize()) {
        // 行首符号槽位宽高不一定相等（高跟随正文行高），取短边画同心正方形，避免被压成椭圆
        val side = minOf(size.width, size.height)
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f
        val stroke = 3.dp.toPx()
        val topLeft = Offset(left + stroke / 2f, top + stroke / 2f)
        val arcSize = Size(side - stroke, side - stroke)
        if (item.tone == ChargerTone.Offline) {
            val pad = side * 0.22f
            val x0 = left + pad
            val y0 = top + pad
            val x1 = left + side - pad
            val y1 = top + side - pad
            val strokeWidth = 2.4.dp.toPx()
            drawLine(
                color = red,
                start = Offset(x0, y0),
                end = Offset(x1, y1),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = red,
                start = Offset(x1, y0),
                end = Offset(x0, y1),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
            return@Canvas
        }
        val trackColor = when {
            unknown -> scheme.surfaceVariant
            congested -> red.copy(alpha = 0.22f)
            else -> green.copy(alpha = 0.18f)
        }
        drawArc(
            color = trackColor,
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke),
        )
        if (!unknown && ratio > 0f) {
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * ratio,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun ChargerStatusChip(item: ChargerItemUi) {
    val scheme = MochiTheme.colorScheme
    val color: Color = when (item.tone) {
        ChargerTone.Free -> scheme.primary
        ChargerTone.Full -> scheme.onSurfaceVariant
        ChargerTone.Offline -> scheme.error
        ChargerTone.Unknown -> scheme.onSurfaceVariant
    }
    val container: Color? = when (item.tone) {
        ChargerTone.Unknown -> scheme.surfaceContainerHigh
        else -> null
    }
    LitStatusPill(text = item.statusLabel, color = color, container = container)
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
