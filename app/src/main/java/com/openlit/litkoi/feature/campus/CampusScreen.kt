package com.openlit.litkoi.feature.campus

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.openlit.litkoi.core.designsystem.icon.LitIcon
import com.openlit.litkoi.core.designsystem.icon.LitIcons
import com.openlit.litkoi.core.designsystem.icon.LitSettingsButton
import com.openlit.litkoi.core.designsystem.theme.LitTheme
import com.openlit.litkoi.feature.attendance.AttendanceUiState
import com.openlit.litkoi.feature.bath.BathUiState
import com.openlit.litkoi.feature.checkin.CheckinUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold

@Composable
fun CampusScreen(
    bathState: BathUiState,
    checkinState: CheckinUiState,
    onOpenBath: () -> Unit,
    onOpenCheckin: () -> Unit,
    onOpenChargers: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    attendanceState: AttendanceUiState = AttendanceUiState(),
    onRefresh: (() -> Unit)? = null,
    onOpenSchoolCalendar: () -> Unit = {},
) {
    val busy = rememberUpdatedState(
        bathState.busy || checkinState.busy || attendanceState.busy || attendanceState.signingTask != null,
    )
    MochiLazyLargeTitleScaffold(
        title = "校园生活",
        subtitle = "充电、用水、签到与校历",
        modifier = modifier,
        actions = { LitSettingsButton(onClick = onOpenSettings) },
        onRefresh = onRefresh?.let { refresh ->
            {
                refresh()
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
            attendanceState = attendanceState,
            onOpenBath = onOpenBath,
            onOpenCheckin = onOpenCheckin,
            onOpenChargers = onOpenChargers,
            onOpenSchoolCalendar = onOpenSchoolCalendar,
        )
    }
}

private fun LazyListScope.campusItems(
    bathState: BathUiState,
    checkinState: CheckinUiState,
    attendanceState: AttendanceUiState,
    onOpenBath: () -> Unit,
    onOpenCheckin: () -> Unit,
    onOpenChargers: () -> Unit,
    onOpenSchoolCalendar: () -> Unit,
) {
    val rows = CampusMapper.of(bathState, checkinState, attendanceState)
    item(key = "campus") {
        MochiListSection {
            MochiListRow(
                title = "充电桩",
                leading = { LitIcon(LitIcons.Charging, size = 22.dp) },
                chevron = true,
                onClick = onOpenChargers,
            )
            rows.forEach { entry ->
                MochiListRow(
                    title = entry.title,
                    value = entry.value,
                    leading = { LitIcon(iconOf(entry.key), size = 22.dp) },
                    chevron = true,
                    onClick = if (entry.key == "campus-bath") onOpenBath else onOpenCheckin,
                )
            }
            MochiListRow(
                title = "校历",
                value = "26–27 秋",
                leading = { LitIcon(LitIcons.SchoolCalendar, size = 22.dp) },
                chevron = true,
                onClick = onOpenSchoolCalendar,
            )
        }
    }
}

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
            onOpenChargers = {},
            onOpenSettings = {},
        )
    }
}
