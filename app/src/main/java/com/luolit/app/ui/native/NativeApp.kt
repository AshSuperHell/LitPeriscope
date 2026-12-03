package com.luolit.app.ui.native

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.luolit.app.feature.grades.GradesScreen
import com.luolit.app.feature.grades.GradesUiState
import com.luolit.app.ui.UiState

/** 新原生应用的一级导航。页面逐个迁移期间，未完成的目的地显示明确的占位态。 */
@Composable
fun NativeApp(
    state: UiState,
    gradesState: GradesUiState,
    onGradeQuery: (String) -> Unit,
    onGradeTerm: (String) -> Unit,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedName by rememberSaveable { mutableStateOf(NativeDestination.Overview.name) }
    val selected = NativeDestination.from(selectedName)

    LaunchedEffect(state.routeHint) {
        val target = NativeDestination.fromRoute(state.routeHint)
        if (target != null) selectedName = target.name
    }

    Scaffold(
        modifier = modifier,
        bottomBar = {
            NavigationBar {
                NativeDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = destination == selected,
                        onClick = { selectedName = destination.name },
                        icon = {
                            Icon(
                                imageVector = destination.icon,
                                contentDescription = destination.label,
                            )
                        },
                        label = { Text(destination.label) },
                    )
                }
            }
        },
    ) { outerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPadding),
        ) {
            when (selected) {
                NativeDestination.Overview -> NativeMigrationPlaceholder(
                    title = "概览",
                    description = "原生概览页正在迁移。课程状态、校园卡、电费、洗浴、查寝与考试信息会在这里汇总。",
                )

                NativeDestination.Schedule -> NativeMigrationPlaceholder(
                    title = "课表",
                    description = "原生课表页正在迁移。将保留整周与单日视图、周次切换、课程详情和横屏适配。",
                )

                NativeDestination.Exams -> NativeMigrationPlaceholder(
                    title = "考试",
                    description = "原生考试页正在迁移。将支持教务考试与手动考试统一管理、学期筛选和编辑。",
                )

                NativeDestination.Grades -> GradesScreen(
                    state = gradesState,
                    onQueryChange = onGradeQuery,
                    onTermSelected = onGradeTerm,
                    onRefresh = onRefresh,
                    onLogin = onLogin,
                )

                NativeDestination.Settings -> NativeMigrationPlaceholder(
                    title = "设置",
                    description = "原生设置页正在迁移。账户、WebDAV、外观、通知、诊断与关于页面会分批接入。",
                )
            }
        }
    }
}

private enum class NativeDestination(
    val label: String,
    val icon: ImageVector,
) {
    Overview("概览", Icons.Default.Home),
    Schedule("课表", Icons.Default.DateRange),
    Exams("考试", Icons.Default.School),
    Grades("成绩", Icons.AutoMirrored.Filled.MenuBook),
    Settings("设置", Icons.Default.Settings),
    ;

    companion object {
        fun from(value: String?): NativeDestination =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: Overview

        fun fromRoute(route: String?): NativeDestination? = when (route?.trim()?.lowercase()) {
            "overview" -> Overview
            "week", "schedule" -> Schedule
            "exam", "exams" -> Exams
            "grades", "grade" -> Grades
            "settings", "setting" -> Settings
            else -> null
        }
    }
}
