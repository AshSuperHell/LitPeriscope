package com.luolit.app.ui

import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors
import com.luolit.app.ui.theme.cardBackground

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.luolit.app.data.Exam
import com.luolit.app.data.ManualExam
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 手动添加 / 编辑一场期末考试。
 *
 * 教务只发布公共课考试，专业课的期末时间要自己记，所以这个表单是「考试」页
 * 唯一的录入入口。设计上尽量少打字：
 *  - 课程名可从课表里点选，不用手敲全称；
 *  - 日期点一下弹日历，不用记 `2026-01-05` 这种格式；
 *  - 时间接受 `9:00` / `0900` 这类随手输入，保存时统一成 `HH:mm`。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamEditorDialog(
    initial: Exam?,
    terms: List<String>,
    courseOptions: List<String>,
    defaultTerm: String,
    onDismiss: () -> Unit,
    onSave: (Exam) -> Unit,
    onDelete: (Exam) -> Unit,
) {
    var course by remember { mutableStateOf(initial?.course.orEmpty()) }
    var date by remember {
        mutableStateOf(
            initial?.date?.takeIf { it.isNotBlank() } ?: LocalDate.now().plusDays(7).toString(),
        )
    }
    var start by remember { mutableStateOf(initial?.startTime?.takeIf { it.isNotBlank() } ?: "09:00") }
    var end by remember { mutableStateOf(initial?.endTime?.takeIf { it.isNotBlank() } ?: "11:00") }
    var place by remember { mutableStateOf(initial?.place.orEmpty().takeIf { it != "待定" } ?: "") }
    var seat by remember { mutableStateOf(initial?.seat.orEmpty().removePrefix("座位").trim()) }
    // 同一门课可以有多场考试（期中/期末、正考/补考、理论/实验），留个备注才分得清
    var note by remember { mutableStateOf(initial?.note.orEmpty()) }
    var term by remember { mutableStateOf(initial?.term?.ifBlank { defaultTerm } ?: defaultTerm) }
    var error by remember { mutableStateOf<String?>(null) }
    var pickingDate by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        // 结构：标题固定 → 表单可滚 → 按钮固定在底部。
        // 全部内容塞进一个 verticalScroll 的话，键盘弹起或屏幕矮时「保存」会被挤到可视区外，
        // 用户得先滚到底才能提交 —— 表单越短越该避免这种。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                // 弹窗是真的浮在页面之上：用系统投影，不用拟态影。
                // 拟态影只能画在组件自己的边界内，弹窗四周需要"离开页面"的暗，
                // 那个方向只有 elevation 影说得清。
                .shadow(10.dp, Dim.dialogShape)
                .clip(Dim.dialogShape)
                .background(MaterialTheme.colorScheme.surface),
        ) {
            Column(
                Modifier.padding(
                    start = Dim.dialogPad,
                    end = Dim.dialogPad,
                    top = Dim.dialogPad,
                ),
            ) {
                Text(
                    if (initial == null) "添加考试" else "编辑考试",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(Dim.hair))
                Text(
                    "专业课的期末考试教务不发布，记在这里就不会忘",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Dim.gap))
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Dim.dialogPad),
            ) {
                NeoField(
                    value = course,
                    onValueChange = {
                        course = it
                        error = null
                    },
                    label = { Text("课程名") },
                    placeholder = { Text("如：数据结构") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (courseOptions.isNotEmpty()) {
                    Spacer(Modifier.height(Dim.md))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Dim.sm)) {
                        items(courseOptions) { name ->
                            EditorChip(
                                label = name,
                                selected = course == name,
                                onClick = {
                                    course = name
                                    error = null
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(Dim.gap))
                // 日期整行可点：这一行既是展示也是按钮，比「输入框 + 小图标」好点中
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(Dim.innerShape)
                        .background(LocalExtraColors.current.cardAlt)
                        .heightIn(min = Dim.fieldHeight)
                        .hapticClickable { pickingDate = true }
                        .padding(horizontal = Dim.controlPadH, vertical = Dim.controlPadV),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "日期",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(48.dp),
                    )
                    val parsed = ManualExam.parseDate(date)
                    Text(
                        parsed?.let { "${it.mdLabel()} ${weekdayLabel(it.dayOfWeek.value - 1)}" } ?: date,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        Icons.Filled.DateRange,
                        contentDescription = "选择日期",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(Dim.md))
                Row(horizontalArrangement = Arrangement.spacedBy(Dim.md)) {
                    NeoField(
                        value = start,
                        onValueChange = {
                            start = it
                            error = null
                        },
                        label = { Text("开始") },
                        placeholder = { Text(ManualExam.TIME_HINT) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    NeoField(
                        value = end,
                        onValueChange = {
                            end = it
                            error = null
                        },
                        label = { Text("结束") },
                        placeholder = { Text("11:00") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(Dim.md))
                NeoField(
                    value = place,
                    onValueChange = { place = it },
                    label = { Text("考场（选填）") },
                    placeholder = { Text("如：开元校区 XD415") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Dim.md))
                NeoField(
                    value = seat,
                    onValueChange = { seat = it },
                    label = { Text("座位号（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Dim.md))
                // 同一门课的第二场考试：没有备注的话两张卡片长得一模一样，
                // 改完过两天自己也分不清哪张是期末、哪张是补考。
                NeoField(
                    value = note,
                    onValueChange = { note = it.take(8) },
                    label = { Text("备注（选填）") },
                    placeholder = { Text("期中 / 期末 / 补考") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                val shownTerms = terms.filter { it.isNotBlank() }
                if (shownTerms.size > 1) {
                    Spacer(Modifier.height(Dim.gap))
                    Text(
                        "学期",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Dim.sm))
                    TermSelect(
                        terms = shownTerms,
                        selected = term,
                        onPick = { term = it },
                        includeAll = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (error != null) {
                    Spacer(Modifier.height(Dim.md))
                    Text(
                        error!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Spacer(Modifier.height(Dim.sm))
            }

            // 按钮区固定在底部：表单再长也不用滚到底才能保存
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // 按钮自带 14 的横向内边，这里再留 [md] → 文字起始位置约等于
                    // 表单内容的 [Dim.dialogPad]，视觉上左边一条线
                    .padding(
                        start = Dim.md,
                        end = Dim.md,
                        bottom = Dim.sm,
                        top = Dim.xs,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (initial != null) {
                    ActionButton(
                        text = "删除",
                        onClick = { confirmingDelete = true },
                        tone = ButtonTone.Danger,
                    )
                }
                Spacer(Modifier.weight(1f))
                ActionButton(text = "取消", onClick = onDismiss)
                Spacer(Modifier.width(Dim.md))
                ActionButton(
                    text = "保存",
                    tone = ButtonTone.Solid,
                    onClick = {
                        val problem = ManualExam.validate(course, date, start, end, term)
                        if (problem != null) {
                            error = problem
                            return@ActionButton
                        }
                        onSave(
                            ManualExam.toExam(
                                course = course,
                                date = date,
                                startTime = start,
                                endTime = end,
                                place = place,
                                seat = seat,
                                term = term,
                                id = initial?.id.orEmpty(),
                                note = note,
                            ),
                        )
                    },
                )
            }
        }
    }

    if (pickingDate) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = ManualExam.parseDate(date)?.toUtcMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                ActionButton(
                    text = "确定",
                    tone = ButtonTone.Solid,
                    onClick = {
                        pickerState.selectedDateMillis?.let { date = it.toUtcDate().toString() }
                        pickingDate = false
                        error = null
                    },
                )
            },
            dismissButton = {
                ActionButton(text = "取消", onClick = { pickingDate = false })
            },
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (confirmingDelete && initial != null) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text("删除这场考试？") },
            text = { Text("「${initial.course}」${initial.date} ${initial.startTime} 的记录会从本机删除，无法恢复。") },
            confirmButton = {
                ActionButton(
                    text = "删除",
                    tone = ButtonTone.Danger,
                    onClick = {
                        confirmingDelete = false
                        onDelete(initial)
                    },
                )
            },
            dismissButton = {
                ActionButton(text = "取消", onClick = { confirmingDelete = false })
            },
        )
    }
}

/** 表单里的小胶囊按钮：点一下把课程名填进去。圆角/内边与其它内嵌块一致。 */
@Composable
private fun EditorChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(Dim.innerShape)
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                else LocalExtraColors.current.cardAlt,
            )
            .hapticClickable(onClick = onClick)
            .padding(horizontal = Dim.md, vertical = Dim.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/** 日期选择器用的是 UTC 零点毫秒值，两端各转一次，别用系统时区。 */
private fun LocalDate.toUtcMillis(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toUtcDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
