package com.luolit.app.ui

import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.data.Exam
import com.luolit.app.data.ManualExam
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 考试安排页。
 *
 * 数据有两路：
 *  - **教务**：日历接口里 lx=ks 的事件，只有公共课（统考）会发布，带考场与座位号；
 *  - **手动**：专业课的期末考试由任课老师通知，教务里查不到，只能在页面里自己加。
 *
 * 两路在 [ManualExam.merge] 里合成一份再按学期分组：同一天同一时刻同一门课视为
 * 同一场，以教务为准。手动记录存在单独文件里，刷新课表不会把它冲掉。
 *
 * 学期筛选放在标题下方的一个下拉框上，点开即选；不再依赖长按 dock 的隐藏入口。
 */
@Composable
fun ExamScreen(state: UiState, vm: TaskViewModel, wide: Boolean) {
    val data = state.snapshot?.data
    val exams = remember(data?.exams, state.manualExams) {
        ManualExam.merge(data?.exams.orEmpty(), state.manualExams)
    }
    val selectedTerm = state.examTerm

    // 三个来源都要算：考试里出现过的学期 + 成绩里的学期 + 当前学期
    // （当前学期可能还没有考试，不能漏）
    val terms = remember(data, exams) {
        mergeTerms(
            exams.map { it.term } + listOf(data?.term?.code.orEmpty()),
            data?.grades?.terms.orEmpty().map { it.name },
        )
    }

    // 按选中的学期过滤；selectedTerm 为空 = 全部学期。
    // 学期代码有两种写法，统一用 termKey 归一后再比较。
    val shown = remember(exams, selectedTerm) {
        if (selectedTerm.isBlank()) exams else exams.filter { termKey(it.term) == selectedTerm }
    }
    // 学期分组**倒序**（最近的学期在前）：这里看的是「接下来要考什么」，
    // 刚手动添加的考次不该沉到列表底部。与成绩页的倒序口径也一致。
    val grouped = remember(shown) {
        shown.groupBy { termKey(it.term).ifBlank { "本学期" } }
            .toSortedMap(compareByDescending<String> { it })
    }
    // 统计跟着筛选走：切到某个学期时，副标题说这个学期的场次，不是全部。
    val manualCount = shown.count { it.manual }

    // 编辑弹窗：editorOpen 控制显隐，editing 为 null 表示「新增」
    var editorOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Exam?>(null) }
    val openEditor: (Exam?) -> Unit = { exam ->
        editing = exam
        editorOpen = true
    }

    // 课程名候选：课表里去重后的课程，点一下就能填，不用手敲全称
    val courseOptions = remember(data) {
        data?.weeks.orEmpty()
            .flatMap { it.lessons }
            .map { it.course }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
    }

    PageScaffold(
        title = "考试",
        subtitle = when {
            exams.isEmpty() -> null
            // 两种来源分开数：教务发布的是教务处统一排考场座位的统考，
            // 手动的都是教务流里根本没有的专业课。给个数就不必逐条去数。
            manualCount > 0 -> "${shown.size} 场 · 统考 ${shown.size - manualCount} · 手动 $manualCount"
            else -> "${shown.size} 场 · ${terms.size} 个学期"
        },
        wide = wide,
        actions = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Dim.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 只读态不摆「＋」：点了也只会被拦下，不如直接把入口收掉
                if (!state.readOnly) AddAction { openEditor(null) }
                RefreshAction(
                    busy = state.refreshing,
                    mark = state.refreshMark,
                    onClick = { vm.refresh() },
                )
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            if (terms.isNotEmpty()) {
                TermSelect(
                    terms = terms,
                    selected = selectedTerm,
                    onPick = vm::onExamTerm,
                )
                Spacer(Modifier.height(Dim.md))
            }

            if (shown.isEmpty()) {
                EmptyExams(
                    filtered = selectedTerm.isNotBlank(),
                    readOnly = state.readOnly,
                    onAdd = { openEditor(null) },
                )
                return@Column
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                // 末尾补上悬浮胶囊压住的高度，最后一张卡片才滚得出来
                contentPadding = PaddingValues(bottom = Dim.listBottom + LocalDockSpace.current),
                verticalArrangement = Arrangement.spacedBy(Dim.gap),
            ) {
                grouped.forEach { (term, list) ->
                    item(key = "term-$term") {
                        Text(
                            termDisplay(term),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = Dim.xs),
                        )
                    }
                    // 手动记录用 id 做 key：同一门课可以有好多场（期中/期末/补考），
                    // 甚至可能落在同一天同一时刻，用「日期|时刻|课程」会撞 key 直接崩。
                    // 教务记录没有 id，仍按三元组——它本来就一场一条。
                    items(
                        list,
                        key = { e -> e.id.ifBlank { "${e.date}|${e.startTime}|${e.course}" } },
                    ) { exam ->
                        ExamCard(
                            exam = exam,
                            // 只有手动记录能改；教务来的考次改不了，也没有入口。
                            // 只读态一律不给编辑入口，避免弹出表单却存不进去。
                            onEdit = if (exam.manual && !state.readOnly) {
                                { openEditor(exam) }
                            } else {
                                null
                            },
                        )
                    }
                }
                item {
                    Text(
                        if (state.readOnly) {
                            "只读浏览中：重新登录后才能添加或修改考试"
                        } else {
                            "教务只发布公共课考试，专业课期末请点右上角 ＋ 手动添加"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalExtraColors.current.muted,
                        modifier = Modifier.padding(top = Dim.md, bottom = Dim.xs),
                    )
                }
            }
        }
    }

    if (editorOpen) {
        ExamEditorDialog(
            initial = editing,
            terms = terms.filter { it.isNotBlank() },
            courseOptions = courseOptions,
            // 学期默认取「当前学期」而不是当前筛选：正在翻旧学期的人忽然加一场考试，
            // 多半是给本学期记的；真要记到别的学期，弹窗里还能改。
            defaultTerm = data?.term?.code.orEmpty(),
            onDismiss = { editorOpen = false },
            onSave = { exam ->
                vm.saveManualExam(exam)
                // 当前筛选里看不到这条新记录时把筛选切过去：否则刚「保存」完列表毫无变化，
                // 用户会以为没存上，然后再加第二遍。
                val key = termKey(exam.term)
                if (selectedTerm.isNotBlank() && key != selectedTerm) vm.onExamTerm(key)
                editorOpen = false
            },
            onDelete = { exam ->
                vm.deleteManualExam(exam.id)
                editorOpen = false
            },
        )
    }
}

/** 标题栏上的「＋」：与刷新按钮同尺寸同底色，排在一起是一组。 */
@Composable
private fun AddAction(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(Dim.actionSize)
            .clip(CircleShape)
            .background(LocalExtraColors.current.cardAlt)
            .hapticClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.Add,
            contentDescription = "添加考试",
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptyExams(filtered: Boolean, readOnly: Boolean, onAdd: () -> Unit) {
    EmptyHint(
        title = "暂无考试安排",
        hint = when {
            filtered -> "所选学期还没有考试，试试上方选「全部学期」"
            readOnly -> "只读浏览中：重新登录后才能添加考试"
            else -> "教务只发布公共课考试\n专业课期末请手动添加"
        },
        action = if (readOnly) {
            null
        } else {
            ({ ActionButton(text = "手动添加考试", onClick = onAdd, tone = ButtonTone.Solid) })
        },
    )
}

@Composable
private fun ExamCard(exam: Exam, onEdit: (() -> Unit)? = null) {
    val today = LocalDate.now()
    val date = runCatching { exam.dateLocal }.getOrNull()
    val daysLeft = date?.let { ChronoUnit.DAYS.between(today, it).toInt() }
    val status = when {
        daysLeft == null -> ""
        daysLeft < 0 -> "已结束"
        daysLeft == 0 -> "今天"
        daysLeft <= 7 -> "$daysLeft 天后"
        else -> ""
    }

    Card(
        Modifier
            .fillMaxWidth()
            .then(
                if (onEdit == null) {
                    Modifier
                } else {
                    Modifier.clip(RoundedCornerShape(18.dp)).hapticClickable(onClick = onEdit)
                },
            ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 左侧日期块
            Column(
                modifier = Modifier
                    .width(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                    .padding(vertical = Dim.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    date?.monthValue?.toString().orEmpty() + "月",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    date?.dayOfMonth?.toString().orEmpty(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    date?.format(DateTimeFormatter.ofPattern("EEE", java.util.Locale.CHINA)).orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                )
            }
            Spacer(Modifier.width(Dim.gap))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        exam.course,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (exam.manual) {
                        Spacer(Modifier.width(Dim.sm))
                        Pill("手动", LocalExtraColors.current.muted)
                    }
                }
                Spacer(Modifier.height(Dim.xs))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 备注放这一行而不是课程名旁边：两个胶囊会把课程名挤成两行，
                    // 同一门课并排几场时列表高低不齐。
                    if (exam.note.isNotBlank()) {
                        Text(
                            exam.note,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                        Text(
                            " · ",
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalExtraColors.current.muted,
                        )
                    }
                    Text(
                        "${exam.startTime}–${exam.endTime}  ·  ${exam.place}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val extra = listOf(exam.seat, exam.week).filter { it.isNotBlank() }.joinToString(" · ")
                if (extra.isNotBlank()) {
                    Text(
                        extra,
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalExtraColors.current.muted,
                        maxLines = 1,
                    )
                }
                if (exam.manual) {
                    Text(
                        "点此修改或删除",
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalExtraColors.current.muted.copy(alpha = 0.7f),
                        maxLines = 1,
                    )
                }
            }
            if (status.isNotBlank()) {
                Spacer(Modifier.width(Dim.md))
                Text(
                    status,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (daysLeft != null && daysLeft in 0..7) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        LocalExtraColors.current.muted
                    },
                )
            }
        }
    }
}
