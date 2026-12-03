package com.luolit.app.feature.grades

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.LitCard
import com.luolit.app.core.designsystem.component.LitLoading
import com.luolit.app.core.designsystem.component.LitSectionHeader
import com.luolit.app.core.designsystem.theme.LitTheme
import java.util.Locale

/**
 * 原生成绩页：无状态、可预览、只依赖 [GradesUiState]。
 *
 * 搜索、学期筛选、统计口径由 ViewModel 与 mapper 完成；这里只负责渲染与回调。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GradesScreen(
    state: GradesUiState,
    onQueryChange: (String) -> Unit,
    onTermSelected: (String) -> Unit,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("成绩") },
                actions = {
                    IconButton(onClick = onRefresh, enabled = !state.isRefreshing) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新成绩")
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.isLoading -> LitLoading(Modifier.fillMaxSize().padding(padding))
            state.requiresLogin -> GradesEmptyState(
                modifier = Modifier.fillMaxSize().padding(padding),
                onLogin = onLogin,
            )
            else -> PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize().padding(padding),
                state = rememberPullToRefreshState(),
            ) {
                GradesList(
                    state = state,
                    onQueryChange = onQueryChange,
                    onTermSelected = onTermSelected,
                    onRefresh = onRefresh,
                    onLogin = onLogin,
                )
            }
        }
    }
}

@Composable
private fun GradesList(
    state: GradesUiState,
    onQueryChange: (String) -> Unit,
    onTermSelected: (String) -> Unit,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (state.readOnly) {
            item(key = "read-only") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "未登录，正在浏览缓存",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = onLogin) { Text("登录") }
                    }
                }
            }
        }

        state.error?.let { error ->
            item(key = "error") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = error,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        TextButton(onClick = onRefresh) { Text("重试") }
                    }
                }
            }
        }

        state.stats?.let { stats ->
            item(key = "stats") { GradeStatsCard(stats) }
        }

        item(key = "search") {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(999.dp),
                placeholder = { Text("搜索课程") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "清空搜索")
                        }
                    }
                },
            )
        }

        if (state.termOptions.isNotEmpty()) {
            item(key = "terms") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item(key = "all") {
                        FilterChip(
                            selected = state.selectedTerm.isBlank(),
                            onClick = { onTermSelected("") },
                            label = { Text("全部") },
                        )
                    }
                    items(state.termOptions, key = { it.key }) { term ->
                        FilterChip(
                            selected = state.selectedTerm == term.key,
                            onClick = { onTermSelected(term.key) },
                            label = { Text(term.title) },
                        )
                    }
                }
            }
        }

        if (state.terms.isEmpty()) {
            item(key = "empty") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            state.query.isNotBlank() -> "没有找到匹配的课程"
                            state.selectedTerm.isNotBlank() -> "这个学期还没有成绩"
                            else -> "暂无成绩"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        items(state.terms, key = { it.key }) { term ->
            GradeTermCard(term)
        }
    }
}

@Composable
private fun GradeStatsCard(stats: GradeStatsUi) {
    LitCard {
        LitSectionHeader(title = "学业概况", subtitle = "按当前显示范围统计")
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            StatCell(
                value = stats.gpa,
                label = "GPA",
                modifier = Modifier.weight(1f),
                emphasized = true,
            )
            StatCell(
                value = stats.average,
                label = "加权均分",
                modifier = Modifier.weight(1f),
                emphasized = true,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            StatCell(
                value = stats.courses.toString(),
                label = "门数",
                modifier = Modifier.weight(1f),
            )
            StatCell(
                value = String.format(Locale.CHINA, "%.1f", stats.credit),
                label = "学分",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatCell(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = value,
            style = if (emphasized) {
                MaterialTheme.typography.headlineMedium
            } else {
                MaterialTheme.typography.titleLarge
            },
            color = if (emphasized) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GradeTermCard(term: GradeTermUi) {
    LitCard {
        LitSectionHeader(
            title = term.title,
            subtitle = "${term.courses.size} 门课程",
        )
        term.courses.forEachIndexed { index, course ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = course.course,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${formatCredit(course.credit)} 学分 · 绩点 ${course.gradePoint}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = course.score,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun GradesEmptyState(
    modifier: Modifier = Modifier,
    onLogin: () -> Unit,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                imageVector = Icons.Default.School,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text("登录教务账号后查看成绩", style = MaterialTheme.typography.titleMedium)
            Button(onClick = onLogin) { Text("去登录") }
        }
    }
}

private fun formatCredit(credit: Double): String =
    if (credit % 1.0 == 0.0) {
        String.format(Locale.CHINA, "%.0f", credit)
    } else {
        String.format(Locale.CHINA, "%.1f", credit)
    }

@Preview(name = "成绩 · 浅色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun GradesScreenPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        GradesScreen(
            state = previewGradesState,
            onQueryChange = {},
            onTermSelected = {},
            onRefresh = {},
            onLogin = {},
        )
    }
}

@Preview(name = "成绩 · 深色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun GradesScreenDarkPreview() {
    LitTheme(darkTheme = true, dynamicColor = false) {
        GradesScreen(
            state = previewGradesState,
            onQueryChange = {},
            onTermSelected = {},
            onRefresh = {},
            onLogin = {},
        )
    }
}

private val previewGradesState = GradesUiState(
    stats = GradeStatsUi(courses = 38, credit = 126.5, average = "87.32", gpa = "3.62"),
    selectedTerm = "",
    termOptions = listOf(
        GradeTermOptionUi("2026-2027-S1", "2026-2027 秋", 12),
        GradeTermOptionUi("2025-2026-S2", "2025-2026 春", 13),
        GradeTermOptionUi("2025-2026-S1", "2025-2026 秋", 13),
    ),
    terms = listOf(
        GradeTermUi(
            key = "2026-2027-S1",
            title = "2026-2027 秋",
            courses = listOf(
                GradeCourseUi("高等数学 A（下）", 5.0, "92", "4.0"),
                GradeCourseUi("大学物理", 4.0, "88", "3.5"),
                GradeCourseUi("数据结构", 3.0, "95", "4.5"),
            ),
        ),
    ),
)
