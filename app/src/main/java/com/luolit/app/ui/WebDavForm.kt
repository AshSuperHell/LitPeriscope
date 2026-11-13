package com.luolit.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.luolit.app.data.ImportPlan
import com.luolit.app.data.SyncMerge
import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors

/* ------------------------------------------------------------------ */
/* WebDAV 表单零件（设置页二级菜单里用）                              */
/* ------------------------------------------------------------------ */

/** 网盘预设：一键填地址与目录。加别的网盘只多一项，不用改布局。 */
@Composable
internal fun PresetRow(onPick: (DavPreset) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dim.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("预设", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        DavPreset.entries.forEach { preset ->
            ActionButton(text = preset.label, onClick = { onPick(preset) })
        }
    }
}

/** 同步分组的一行输入框。 */
@Composable
internal fun DavField(
    value: String,
    placeholder: String,
    onValue: (String) -> Unit,
    supporting: String? = null,
) {
    Column {
        OutlinedTextField(
            value = value,
            onValueChange = onValue,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(placeholder, style = MaterialTheme.typography.bodySmall) },
            singleLine = true,
            shape = Dim.innerShape,
            textStyle = MaterialTheme.typography.bodyMedium,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
        if (supporting != null) {
            Text(supporting, style = MaterialTheme.typography.labelSmall, color = LocalExtraColors.current.muted, modifier = Modifier.padding(start = Dim.hair, top = Dim.xs))
        }
    }
}

/**
 * 应用密码：**永远不回显明文**，且**输入过程中一个字符都不落盘**。
 *
 * 草稿与「已保存」是两个状态，不能共用一个变量 —— 之前草稿是
 * `remember(hasPassword) { "" }`，敲下第一个字符 `hasPassword` 变 true，key 变化把草稿
 * 重置成空串，输入框当场清空、界面改显「已保存」。
 */
@Composable
internal fun DavPasswordField(
    hasPassword: Boolean,
    onCommit: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
) {
    var draft by remember { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current

    fun commit() {
        val value = draft
        if (value.isEmpty()) return
        draft = ""
        onCommit(value)
        keyboard?.hide()
    }

    Column {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth().then(modifier),
            placeholder = {
                Text(if (hasPassword) "已保存，重新输入可覆盖" else "应用密码", style = MaterialTheme.typography.bodySmall)
            },
            singleLine = true,
            shape = Dim.innerShape,
            textStyle = MaterialTheme.typography.bodyMedium,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit() }),
            leadingIcon = {
                Icon(
                    if (hasPassword) Icons.Filled.Lock else Icons.Filled.LockOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            trailingIcon = if (hasPassword && draft.isEmpty()) {
                { TextButton(onClick = { onCommit("") }) { Text("清除", style = MaterialTheme.typography.labelSmall) } }
            } else {
                null
            },
        )
        if (draft.isEmpty()) {
            if (hint.isNotBlank()) {
                Text(hint, style = MaterialTheme.typography.labelSmall, color = LocalExtraColors.current.muted, modifier = Modifier.padding(start = Dim.hair, top = Dim.xs))
            }
        } else {
            Spacer(Modifier.height(Dim.sm))
            ActionButton(text = "保存应用密码", tone = ButtonTone.Solid, onClick = { commit() })
        }
    }
}

/** 带开关的一行。 */
@Composable
internal fun SyncSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val haptics = LocalHaptics.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = Dim.controlPadV),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (description.isNotBlank()) {
                Text(description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(Dim.md))
        Switch(checked = checked, onCheckedChange = { haptics.toggle(it); onCheckedChange(it) }, modifier = Modifier.scale(0.85f))
    }
}

/**
 * 导入确认框。
 *
 * 关键是**把冲突说清楚**：云端比本机旧时说「旧」，会覆盖本机设置时说「覆盖」。
 */
@Composable
internal fun ImportConfirmDialog(
    plan: ImportPlan,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入云端数据？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dim.sm)) {
                Text(SyncMerge.freshnessLabel(plan.remoteDataAt, plan.localDataAt), style = MaterialTheme.typography.bodySmall)
                val lines = buildList {
                    if (plan.bundle.snapshot != null) add("• 课表与成绩")
                    if (plan.bundle.manualExams.isNotEmpty()) add("• ${plan.bundle.manualExams.size} 场手动考试")
                    if (plan.bundle.card != null) add("• 校园卡余额（不含登录态）")
                    if (!plan.bundle.prefs.isEmpty) add("• 外观与页面设置")
                }
                if (lines.isNotEmpty()) {
                    Text(lines.joinToString("\n"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (plan.overwritesData) {
                    Text("会覆盖本机现有的课表与成绩缓存", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                if (plan.overwritesPrefs) {
                    Text("会覆盖本机的主题、字号与页面排布", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { ActionButton(text = "导入", tone = ButtonTone.Solid, onClick = onConfirm) },
        dismissButton = { ActionButton(text = "取消", onClick = onDismiss) },
    )
}
