package com.luolit.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luolit.app.data.GradeItem
import com.luolit.app.data.GradeTerm

@Composable
fun GradesScreen(state: UiState, vm: TaskViewModel, widthModifier: Modifier) {
    val grades = state.snapshot?.data?.grades ?: return
    val query = state.gradeQuery.trim()
    val filtered = remember(grades, query) {
        if (query.isEmpty()) {
            grades.terms
        } else {
            grades.terms.mapNotNull { term ->
                val items = term.items.filter { it.course.contains(query, ignoreCase = true) }
                if (items.isEmpty()) null else term.copy(items = items)
            }
        }
    }
    val totalShown = filtered.sumOf { it.items.size }

    PageScaffold(
        title = "成绩",
        wide = false,
        actions = {
            RefreshAction(
                busy = state.refreshing,
                mark = state.refreshMark,
                onClick = { vm.refresh() },
            )
        },
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            // 窄屏一行放不下四个，改成 2×2，避免每个框都被挤到折行
            val compact = LocalConfiguration.current.screenWidthDp < 700
            if (compact) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatBox("GPA", grades.stat.gpa?.let { two(it) } ?: "—", Modifier.weight(1f))
                        StatBox("加权均分", grades.stat.avg?.let { two(it) } ?: "—", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatBox("总学分", trimNum(grades.stat.credit), Modifier.weight(1f))
                        StatBox("课程数", grades.stat.courses.toString(), Modifier.weight(1f))
                    }
                }
            } else {
                Row(modifier = widthModifier.fillMaxWidth()) {
                    StatBox("GPA", grades.stat.gpa?.let { two(it) } ?: "—", Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    StatBox("加权均分", grades.stat.avg?.let { two(it) } ?: "—", Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    StatBox("总学分", trimNum(grades.stat.credit), Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    StatBox("课程数", grades.stat.courses.toString(), Modifier.weight(1f))
                }
            }
        }
        item {
            OutlinedTextField(
                value = state.gradeQuery,
                onValueChange = vm::onGradeQuery,
                modifier = widthModifier.fillMaxWidth(),
                placeholder = { Text("搜索课程") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        item {
            Text(
                if (query.isEmpty()) {
                    "${grades.stat.courses} 门 · ${grades.terms.size} 个学期"
                } else {
                    "筛选出 $totalShown 门"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = widthModifier,
            )
        }
        if (filtered.isEmpty()) {
            item {
                Text(
                    "没找到相关课程",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = widthModifier,
                )
            }
        }
        items(filtered.size) { index ->
            TermCard(term = filtered[index], showStats = query.isEmpty(), modifier = widthModifier)
        }
    }
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(cardBackground())
            .border(1.dp, LocalExtraColors.current.hairline, RoundedCornerShape(14.dp))
            .padding(vertical = 12.dp, horizontal = 12.dp),
    ) {
        // 标签与数值都强制单行，框高靠内容固定，不再因为折行而参差
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
    }
}

@Composable
private fun TermCard(term: GradeTerm, showStats: Boolean, modifier: Modifier = Modifier) {
    // 窄屏（手机）列宽要收窄，否则课程名被挤到只剩几个字就截断
    val narrow = LocalConfiguration.current.screenWidthDp < 420
    val creditW = if (narrow) 40.dp else 52.dp
    val scoreW = if (narrow) 44.dp else 52.dp
    val gpW = if (narrow) 40.dp else 46.dp

    Card(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                // 手机上「2025-2026 学年第二学期」这类完整写法会折成两行，
                // 用紧凑写法「2025-2026-S2」，一行放得下且信息不丢
                if (narrow) shortTermLabel(term.label) else term.label,
                style = if (narrow) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                buildString {
                    append("${term.items.size} 门")
                    if (showStats) append(" · ${trimNum(term.items.sumOf { it.credit })} 学分")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
        if (showStats && (term.stat.avg != null || term.stat.gpa != null)) {
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(
                    term.stat.avg?.let { "均分 ${two(it)}" },
                    term.stat.gpa?.let { "GPA ${two(it)}" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(10.dp))
        HeaderRow(creditW, scoreW, gpW)
        Spacer(Modifier.height(4.dp))
        term.items.forEach { item ->
            GradeRow(item, creditW, scoreW, gpW)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(LocalExtraColors.current.hairline.copy(alpha = 0.6f)),
            )
        }
    }
}

@Composable
private fun HeaderRow(creditW: Dp, scoreW: Dp, gpW: Dp) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            "课程",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        listOf("学分" to creditW, "成绩" to scoreW, "绩点" to gpW).forEach { (label, width) ->
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(width),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun GradeRow(item: GradeItem, creditW: Dp, scoreW: Dp, gpW: Dp) {
    val scoreColor = when {
        item.score == null -> MaterialTheme.colorScheme.onSurface
        item.score < 60 -> MaterialTheme.colorScheme.error
        item.score >= 90 -> LocalExtraColors.current.success
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            item.course,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (item.credit > 0) trimNum(item.credit) else "—",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(creditW),
            maxLines = 1,
            softWrap = false,
        )
        Text(
            item.score?.let { trimNum(it) } ?: item.scoreText.ifBlank { "—" },
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = scoreColor,
            modifier = Modifier.width(scoreW),
            maxLines = 1,
            softWrap = false,
        )
        Text(
            item.gp?.let { String.format("%.1f", it) } ?: "—",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(gpW),
            maxLines = 1,
            softWrap = false,
        )
    }
}
