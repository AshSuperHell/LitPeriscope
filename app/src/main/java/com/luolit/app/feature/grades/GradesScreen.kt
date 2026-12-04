package com.luolit.app.feature.grades

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.LitIcon
import com.luolit.app.core.designsystem.theme.LitTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import java.util.Locale

/**
 * 原生成绩页：无状态、可预览、只依赖 [GradesUiState]。
 *
 * 搜索、学期筛选和统计口径由 ViewModel 与 mapper 完成；这里只负责渲染与回调。
 */
@Composable
fun GradesScreen(
    state: GradesUiState,
    onQueryChange: (String) -> Unit,
    onTermSelected: (String) -> Unit,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        state.isLoading -> MochiLargeTitleScaffold(
            title = "成绩",
            modifier = modifier,
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 120.dp),
                contentAlignment = Alignment.Center,
            ) {
                MochiActivityIndicator(size = 32.dp)
            }
        }

        state.requiresLogin -> MochiLargeTitleScaffold(
            title = "成绩",
            modifier = modifier,
        ) {
            MochiEmptyState(
                title = "登录教务账号后查看成绩",
                message = "登录后可同步课程、学分、绩点与每学期成绩。",
                icon = {
                    LitIcon(
                        imageVector = Icons.Default.School,
                        contentDescription = null,
                        modifier = Modifier.size(52.dp),
                    )
                },
                action = {
                    MochiButton(onClick = onLogin) {
                        Text("去登录")
                    }
                },
            )
        }

        else -> GradesContent(
            state = state,
            onQueryChange = onQueryChange,
            onTermSelected = onTermSelected,
            onRefresh = onRefresh,
            onLogin = onLogin,
            modifier = modifier,
        )
    }
}

@Composable
private fun GradesContent(
    state: GradesUiState,
    onQueryChange: (String) -> Unit,
    onTermSelected: (String) -> Unit,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier,
) {
    val refreshing = rememberUpdatedState(state.isRefreshing)

    MochiLazyLargeTitleScaffold(
        title = "成绩",
        subtitle = "按当前显示范围统计",
        modifier = modifier,
        actions = {
            MochiBarIconButton(
                onClick = onRefresh,
                enabled = !state.isRefreshing,
                contentKey = "grades-refresh",
            ) {
                LitIcon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "刷新成绩",
                    modifier = Modifier.size(22.dp),
                )
            }
        },
        searchBar = {
            MochiSearchBar(
                query = state.query,
                onQueryChange = onQueryChange,
                placeholder = "搜索课程",
            )
        },
        onRefresh = {
            onRefresh()
            // 让 Mochi 的下拉刷新指示器跟随真实请求结束，而不是在调用后立刻收起。
            val started = withTimeoutOrNull(1_500) {
                snapshotFlow { refreshing.value }.first { it }
            }
            if (started == true) {
                withTimeoutOrNull(30_000) {
                    snapshotFlow { refreshing.value }.first { !it }
                }
            }
        },
    ) {
        gradesItems(
            state = state,
            onQueryChange = onQueryChange,
            onTermSelected = onTermSelected,
            onRefresh = onRefresh,
            onLogin = onLogin,
        )
    }
}

private fun LazyListScope.gradesItems(
    state: GradesUiState,
    onQueryChange: (String) -> Unit,
    onTermSelected: (String) -> Unit,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
) {
    if (state.readOnly) {
        item(key = "read-only") {
            MochiListSection {
                MochiListRow(
                    title = "未登录，正在浏览缓存",
                    subtitle = "登录后可刷新最新成绩",
                    leading = {
                        LitIcon(
                            imageVector = Icons.Default.School,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    },
                    trailing = {
                        MochiButton(
                            onClick = onLogin,
                            style = MochiButtonStyle.Tonal,
                            minHeight = 36.dp,
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) {
                            Text("登录")
                        }
                    },
                )
            }
        }
    }

    state.error?.let { error ->
        item(key = "error") {
            MochiListSection {
                MochiListRow(
                    title = "刷新失败",
                    subtitle = error,
                    leading = {
                        LitIcon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    },
                    trailing = {
                        MochiButton(
                            onClick = onRefresh,
                            style = MochiButtonStyle.Tonal,
                            minHeight = 36.dp,
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) {
                            Text("重试")
                        }
                    },
                )
            }
        }
    }

    state.stats?.let { stats ->
        item(key = "stats") { GradeStatsSection(stats) }
    }

    if (state.termOptions.isNotEmpty()) {
        item(key = "terms") {
            MochiChipGroup(contentPadding = PaddingValues(0.dp)) {
                MochiChip(
                    label = "全部",
                    selected = state.selectedTerm.isBlank(),
                    onClick = { onTermSelected("") },
                )
                state.termOptions.forEach { term ->
                    MochiChip(
                        label = term.title,
                        selected = state.selectedTerm == term.key,
                        onClick = { onTermSelected(term.key) },
                    )
                }
            }
        }
    }

    if (state.terms.isEmpty()) {
        item(key = "empty") {
            MochiEmptyState(
                title = when {
                    state.query.isNotBlank() -> "没有找到匹配的课程"
                    state.selectedTerm.isNotBlank() -> "这个学期还没有成绩"
                    else -> "暂无成绩"
                },
                message = when {
                    state.query.isNotBlank() -> "换个关键词试试。"
                    state.selectedTerm.isNotBlank() -> "切换学期或刷新后再看看。"
                    else -> "刷新后会显示已同步的成绩。"
                },
                icon = {
                    LitIcon(
                        imageVector = Icons.Default.School,
                        contentDescription = null,
                        modifier = Modifier.size(52.dp),
                    )
                },
            )
        }
    }

    items(state.terms, key = { it.key }) { term ->
        MochiListSection(
            header = term.title,
            footer = "${term.courses.size} 门课程",
        ) {
            term.courses.forEach { course ->
                MochiListRow(
                    title = course.course,
                    subtitle = "${formatCredit(course.credit)} 学分 · 绩点 ${course.gradePoint}",
                    value = course.score,
                )
            }
        }
    }
}

@Composable
private fun GradeStatsSection(stats: GradeStatsUi) {
    MochiListSection(header = "学业概况") {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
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
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = (if (emphasized) {
                MochiTheme.textStyles.headlineMedium
            } else {
                MochiTheme.textStyles.titleLarge
            }).copy(fontWeight = FontWeight.SemiBold),
            color = if (emphasized) {
                MochiTheme.colorScheme.primary
            } else {
                MochiTheme.colorScheme.onSurface
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )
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
