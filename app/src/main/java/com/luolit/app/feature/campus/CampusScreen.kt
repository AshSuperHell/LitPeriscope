package com.luolit.app.feature.campus

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.icon.LitSettingsButton
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.feature.bath.BathUiState
import com.luolit.app.feature.checkin.CheckinUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold

/** 校园生活入口页，具体操作在各自的详情页。 */
@Composable
fun CampusScreen(
    bathState: BathUiState,
    checkinState: CheckinUiState,
    onOpenBath: () -> Unit,
    onOpenCheckin: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenChargers: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onRefresh: (() -> Unit)? = null,
) {
    // 下拉指示器要跟着**真实请求**结束，而不是调用后立刻收起。
    // 用 rememberUpdatedState 而不是直接捕 state：refresh 的 lambda 只在首次组合时
    // 交给骨架，闭包里读到的会是那一刻的旧值。
    val busy = rememberUpdatedState(bathState.busy || checkinState.busy)
    MochiLazyLargeTitleScaffold(
        title = "校园生活",
        subtitle = "任务、充电、澡堂与查寝",
        modifier = modifier,
        actions = { LitSettingsButton(onClick = onOpenSettings) },
        onRefresh = onRefresh?.let { refresh ->
            {
                refresh()
                // 与概览页同一套桥接：先等它真的忙起来，再等它忙完。
                val started = withTimeoutOrNull(1_500) {
                    snapshotFlow { busy.value }.first { it }
                }
                if (started == true) {
                    withTimeoutOrNull(20_000) {
                        snapshotFlow { busy.value }.first { !it }
                    }
                }
            }
        },
    ) {
        campusItems(
            bathState = bathState,
            checkinState = checkinState,
            onOpenBath = onOpenBath,
            onOpenCheckin = onOpenCheckin,
            onOpenTasks = onOpenTasks,
            onOpenChargers = onOpenChargers,
        )
    }
}

private fun LazyListScope.campusItems(
    bathState: BathUiState,
    checkinState: CheckinUiState,
    onOpenBath: () -> Unit,
    onOpenCheckin: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenChargers: () -> Unit,
) {
    val rows = CampusMapper.of(bathState, checkinState)
    item(key = "campus") {
        MochiListSection {
            MochiListRow(
                title = "任务日程",
                leading = { LitIcon(LitIcons.Exams, size = 22.dp) },
                chevron = true,
                onClick = onOpenTasks,
            )
            MochiListRow(
                title = "充电桩",
                leading = { LitIcon(LitIcons.Charging, size = 22.dp) },
                chevron = true,
                onClick = onOpenChargers,
            )
            rows.forEach { entry ->
                MochiListRow(
                    title = entry.title,
                    subtitle = entry.subtitle,
                    value = entry.value,
                    leading = { LitIcon(iconOf(entry.key), size = 22.dp) },
                    chevron = true,
                    onClick = if (entry.key == "campus-bath") onOpenBath else onOpenCheckin,
                )
            }
        }
    }
}

/** 图标是画法，属于页面；mapper 只决定「有哪些行、说什么话」。 */
private fun iconOf(key: String): String = when (key) {
    "campus-bath" -> LitIcons.Bath
    else -> LitIcons.Checkin
}

@Preview(name = "校园生活", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun CampusPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        CampusScreen(
            bathState = BathUiState(),
            checkinState = CheckinUiState(),
            onOpenBath = {},
            onOpenCheckin = {},
            onOpenTasks = {},
            onOpenChargers = {},
            onOpenSettings = {},
        )
    }
}

@Preview(name = "校园生活 · 深色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun CampusDarkPreview() {
    LitTheme(darkTheme = true, dynamicColor = false) {
        CampusScreen(
            bathState = BathUiState(bound = true, loaded = true),
            checkinState = CheckinUiState(
                bound = true,
                loaded = true,
                signed = true,
                signedAt = "21:03",
                statusText = "已签到",
            ),
            onOpenBath = {},
            onOpenCheckin = {},
            onOpenTasks = {},
            onOpenChargers = {},
            onOpenSettings = {},
        )
    }
}

@Preview(name = "校园生活 · 大字号", showBackground = true, widthDp = 411, heightDp = 891, fontScale = 1.6f)
@Composable
private fun CampusLargeFontPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        CampusScreen(
            bathState = BathUiState(bound = true, loaded = true),
            checkinState = CheckinUiState(bound = true, loaded = true, statusText = "未到时段"),
            onOpenBath = {},
            onOpenCheckin = {},
            onOpenTasks = {},
            onOpenChargers = {},
            onOpenSettings = {},
        )
    }
}
