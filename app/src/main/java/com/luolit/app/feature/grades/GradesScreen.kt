package com.luolit.app.feature.grades

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.emph
import com.luolit.app.core.designsystem.component.litCardPadding
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.icon.LitSettingsButton
import com.luolit.app.core.designsystem.theme.LitTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipDefaults
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme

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
    onOpenSettings: () -> Unit,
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
                message = "登录后可同步课程成绩与每学期绩点。",
                icon = { LitIcon(LitIcons.School, size = 44.dp) },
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
            onOpenSettings = onOpenSettings,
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
    onOpenSettings: () -> Unit,
    modifier: Modifier,
) {
    val refreshing = rememberUpdatedState(state.isRefreshing)

    MochiLazyLargeTitleScaffold(
        title = "成绩",
        subtitle = "按当前显示范围统计",
        modifier = modifier,
        // 刷新交给下拉；右上角空出来的位置给设置，四个一级页面都一样。
        actions = { LitSettingsButton(onClick = onOpenSettings) },
        searchBar = {
            // 搜索栏在正文纯色底上，如果继承 controlGlass 会白白实例化两块 4-pass AGSL 玻璃
            // （搜索框本体 + 隐藏的取消圆钮），列表每滚一帧都要重跑整套离屏管线。这里局部切纯色。
            val materials = MochiTheme.materials
            val plainBar = remember(materials) { materials.copy(bar = null, control = null) }
            MochiMaterialsScope(plainBar) {
                MochiSearchBar(
                    query = state.query,
                    onQueryChange = onQueryChange,
                    placeholder = "搜索课程",
                )
            }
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
                    leading = { LitIcon(LitIcons.Cache) },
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
                    leading = { LitIcon(LitIcons.Warning) },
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
            // 不用横向 MochiChipGroup：它自带 mochiScrollFadeMask（CompositingStrategy.Offscreen + DstOut），
            // 嵌套在液态玻璃的双层 backdrop 录制里会触发频繁的离屏 FBO 同步上传。改用普通横向 Row 排原版 MochiChip。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(MochiChipDefaults.Spacing),
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
                icon = { LitIcon(LitIcons.School, size = 44.dp) },
            )
        }
    }

    // 用逐行懒加载的 mochiListSection 替代整学期巨型 MochiListSection：
    // 每行按需组合、中间行是纯矩形（零 G2 大圆角遮罩上传），在液态玻璃 backdrop 下滚动不再掉帧。
    state.terms.forEach { term ->
        mochiListSection(
            key = "term-${term.key}",
            header = term.title,
            footer = "${term.courses.size} 门课程",
        ) {
            rows(
                count = term.courses.size,
                key = { i -> "$i-${term.courses[i].course}" },
            ) { i ->
                val course = term.courses[i]
                MochiListRow(
                    title = course.course,
                    subtitle = "绩点 ${course.gradePoint}",
                    value = course.score,
                )
            }
        }
    }
}

/**
 * 学业概况：绩点唱主角（大数字 + 主题色，和概览余额卡同一套语言），门数在右做配角。
 * 学分与加权均分不再显示 —— 它们和绩点说的是同一件事，摆四个数字反而找不到重点。
 */
@Composable
private fun GradeStatsSection(stats: GradeStatsUi) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(header = "学业概况") {
        Row(
            modifier = Modifier.fillMaxWidth().litCardPadding(),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stats.gpa,
                    style = emph(MochiTheme.textStyles.largeTitle, FontWeight.Bold),
                    color = scheme.primary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "绩点",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = stats.courses.toString(),
                    style = emph(MochiTheme.textStyles.titleLarge, FontWeight.Bold),
                    color = scheme.onSurface,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "门数",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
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
            onOpenSettings = {},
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
            onOpenSettings = {},
        )
    }
}

private val previewGradesState = GradesUiState(
    stats = GradeStatsUi(courses = 38, gpa = "3.62"),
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
                GradeCourseUi("高等数学 A（下）", "92", "4.0"),
                GradeCourseUi("大学物理", "88", "3.5"),
                GradeCourseUi("数据结构", "95", "4.5"),
            ),
        ),
    ),
)
