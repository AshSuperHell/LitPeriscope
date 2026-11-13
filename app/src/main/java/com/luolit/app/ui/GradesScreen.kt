package com.luolit.app.ui

import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors
import com.luolit.app.ui.theme.cardBackground

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luolit.app.data.GradeStats
import com.luolit.app.data.GradeItem
import com.luolit.app.data.GradeTerm
import com.luolit.app.data.Stat
import java.util.Locale

/**
 * 成绩页的显示范围，只有一个状态：当前选了哪个学期。
 *
 * 空串 = 全部学期。这里不再有「全部学期 / 单学期」两段式模式 —— 两段式要先切模式
 * 再挑学期，多一次点击，而且「模式」与「学期」两个状态并存时容易各说各话
 * （模式是单学期、筛的却是上一次留下的学期）。现在收成一个下拉框：默认「全部学期」，
 * 展开就是各学期，点哪个就是哪个。
 */

/**
 * 归一后真正生效的学期键。
 *
 * 存下来的选择可能已经不存在了（换账号、教务补了/撤了学期），
 * 此时回落到「全部」而不是最近的学期：默认视图是全貌，不该悄悄缩成一个学期。
 */
fun activeGradeTerm(termKeys: List<String>, picked: String): String =
    if (picked in termKeys) picked else ""

/**
 * 按显示范围与搜索词筛出要展示的学期。
 *
 * 空串原样返回全部；否则只留命中的那个。有关键词时再按课程名过滤，
 * 某个学期一门都没命中就整块不显示（不留一个空壳卡片）。
 */
fun visibleGradeTerms(
    terms: List<GradeTerm>,
    activeTerm: String,
    query: String,
): List<GradeTerm> {
    val scoped = if (activeTerm.isBlank()) {
        terms
    } else {
        terms.filter { termKey(it.name) == activeTerm }
    }
    if (query.isBlank()) return scoped
    return scoped.mapNotNull { term ->
        val items = term.items.filter { it.course.contains(query, ignoreCase = true) }
        if (items.isEmpty()) null else term.copy(items = items)
    }
}

/**
 * 顶部四宫格该显示的统计。
 *
 * 「全部学期」用教务给的累计口径；选了某一学期就改用该学期自己的 stat，
 * 否则会出现四宫格写着累计 108.5 学分、下面一行写「13 门 · 28 学分」这种自相矛盾。
 * 学期不在列表里（换账号、教务删了数据）时返回 null，界面显示占位符而不是乱给数。
 */
fun gradeStatFor(terms: List<GradeTerm>, activeTerm: String, overall: Stat): Stat? =
    if (activeTerm.isBlank()) {
        overall
    } else {
        terms.firstOrNull { termKey(it.name) == activeTerm }?.stat
    }

/** 学分标签：全部学期是累计的「总学分」，只看一个学期时就是这学期的「学分」。 */
fun creditLabelFor(activeTerm: String): String = if (activeTerm.isBlank()) "总学分" else "学分"

@Composable
fun GradesScreen(
    state: UiState,
    vm: TaskViewModel,
    wide: Boolean,
    widthModifier: Modifier,
    onLogin: () -> Unit = {},
    onRefresh: () -> Unit = {},
) {
    val grades = state.snapshot?.data?.grades ?: return
    val query = state.gradeQuery.trim()

    // 学期键倒序（最近在前），胶囊与过滤都用同一份归一化结果
    val termKeys = remember(grades) { mergeTerms(emptyList(), grades.terms.map { it.name }) }
    val activeTerm = activeGradeTerm(termKeys, state.gradeTerm)
    val single = activeTerm.isNotBlank()

    val filtered = remember(grades, query, activeTerm) {
        visibleGradeTerms(grades.terms, activeTerm, query)
    }
    val totalShown = filtered.sumOf { it.items.size }

    // 四个统计框跟着显示范围走（口径见 [gradeStatFor]）
    val scopedStat = gradeStatFor(grades.terms, activeTerm, grades.stat)

    PageScaffold(
        title = "成绩",
        wide = wide,
        actions = {
            RefreshAction(state = refreshStateFor(state), onClick = { vm.refresh() })
        },
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        // 左右留白由 PageScaffold 统一给，这里再加一层会让成绩卡片比别的页窄一截
        contentPadding = PaddingValues(bottom = Dim.listBottom + LocalDockSpace.current),
        verticalArrangement = Arrangement.spacedBy(Dim.gap),
    ) {
        item {
            // 三个框：优秀门数唱主角（它是这张页唯一「值得一眼看到」的数），
            // 门数与学分作为背景信息紧跟其后。GPA 与加权均分已移除，理由见 [Stat]。
            val excellent = scopedStat?.excellent?.toString() ?: "—"
            val credit = scopedStat?.let { trimNum(it.credit) } ?: "—"
            val count = scopedStat?.courses?.toString() ?: "—"
            Row(modifier = widthModifier.fillMaxWidth()) {
                StatBox(
                    label = "优秀课程",
                    value = excellent,
                    unit = "门",
                    accent = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Dim.md))
                StatBox(label = creditLabelFor(activeTerm), value = credit, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Dim.md))
                StatBox(label = "课程数", value = count, modifier = Modifier.weight(1f))
            }
        }
        // 学期改成下拉选择：原来是一排胶囊横向排，学期一多就要左右滑，
        // 滑到哪个点哪个全凭手感；下拉点开就是全部学期，一步到位
        if (termKeys.isNotEmpty()) {
            item {
                TermSelect(
                    terms = termKeys,
                    selected = activeTerm,
                    onPick = vm::onGradeTerm,
                    modifier = widthModifier,
                )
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
                shape = Dim.innerShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        item {
            Text(
                when {
                    query.isNotEmpty() -> "筛选出 $totalShown 门"
                    // 学分与门数已经在上面四宫格里了，这行只交代看的是哪个范围
                    single -> "${termChipLabel(activeTerm)} · 共 $totalShown 门"
                    else -> "${grades.stat.courses} 门 · ${grades.terms.size} 个学期 · ${grades.stat.excellent} 门优秀"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = widthModifier,
            )
        }
        if (filtered.isEmpty()) {
            item {
                val scoped = single && query.isEmpty()
                EmptyHint(
                    title = if (scoped) "这个学期还没有成绩" else "没找到相关课程",
                    hint = if (scoped) "在上方选「全部学期」看看其他学期" else "换个关键词试试",
                    fill = false,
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
private fun StatBox(
    label: String,
    value: String,
    unit: String? = null,
    /** 主角框：数值用主题色加粗，其余走默认字色，三者并排时主次一眼分得开。 */
    accent: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(Dim.cardShape)
            .background(cardBackground())
            .border(1.dp, LocalExtraColors.current.hairline, Dim.cardShape)
            .padding(vertical = Dim.innerPad, horizontal = Dim.innerPad),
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
        Spacer(Modifier.height(Dim.xs))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = if (accent) FontWeight.Bold else FontWeight.Normal,
                color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
            )
            if (unit != null) {
                Spacer(Modifier.width(Dim.xs))
                Text(
                    unit,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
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
            Spacer(Modifier.width(Dim.md))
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
        if (showStats) {
            val excellent = term.stat.excellent
            if (excellent > 0) {
                Spacer(Modifier.height(Dim.xs))
                Text(
                    "优秀 $excellent 门",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(Dim.md))
        HeaderRow(creditW, scoreW, gpW)
        Spacer(Modifier.height(Dim.xs))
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
        modifier = Modifier.fillMaxWidth().padding(vertical = Dim.controlPadV),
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
            item.gp?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "—",
            style = MaterialTheme.typography.bodySmall,
            // 达到优秀线（≥90）的课程用主题色标出来，一眼能数出这学期有几门
            color = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = if (GradeStats.isExcellent(item)) 1f else 0.4f),
            modifier = Modifier.width(gpW),
            maxLines = 1,
            softWrap = false,
        )
    }
}
