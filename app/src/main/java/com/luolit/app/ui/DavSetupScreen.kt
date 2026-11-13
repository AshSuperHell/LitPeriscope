package com.luolit.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luolit.app.data.WebDav
import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors

/**
 * 未登录时的「从网盘恢复」页。
 *
 * 为什么需要它：同步入口原先只在「设置 → 同步」里，而设置页只有登录后才进得去 ——
 * 对换设备、重装的人来说，那一步永远走不到，而他们恰恰最需要这份数据。
 *
 * 这里只放「取回数据」这件事需要的控件：预设、服务器、目录、用户名、应用密码，
 * 以及一个「下载并导入」。**不解释原理**（那属于设置页的脚注），也不放上传 ——
 * 本机还没数据，没什么可上传的。
 */
@Composable
internal fun DavSetupScreen(
    state: UiState,
    vm: TaskViewModel,
    onCancel: () -> Unit,
    onLogin: () -> Unit,
) {
    val dav = state.dav
    val extra = LocalExtraColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(WindowInsets.safeDrawing.asPaddingValues()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(horizontal = Dim.section, vertical = Dim.xl),
        ) {
            Text("从网盘恢复", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(Dim.xl))

            PresetRow(onPick = vm::applyDavPreset)
            Spacer(Modifier.height(Dim.gap))

            Text("服务器地址", style = MaterialTheme.typography.labelMedium, color = extra.muted)
            Spacer(Modifier.height(Dim.sm))
            DavField(value = dav.server, placeholder = WebDav.JIANGUOYUN_URL, onValue = vm::setDavServer)
            Spacer(Modifier.height(Dim.gap))

            Text("用户名", style = MaterialTheme.typography.labelMedium, color = extra.muted)
            Spacer(Modifier.height(Dim.sm))
            DavField(value = dav.user, placeholder = "坚果云填登录邮箱", onValue = vm::setDavUser)
            Spacer(Modifier.height(Dim.gap))

            Text("应用密码", style = MaterialTheme.typography.labelMedium, color = extra.muted)
            Spacer(Modifier.height(Dim.sm))
            DavPasswordField(
                hasPassword = dav.hasPassword,
                onCommit = vm::setDavPassword,
                hint = "坚果云「安全选项 → 添加应用 → 生成应用密码」那个",
            )

            dav.message?.let { message ->
                Spacer(Modifier.height(Dim.gap))
                Text(
                    message,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (dav.messageOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(Dim.xl))
            ActionButton(
                text = when {
                    dav.busy -> dav.busyLabel.ifBlank { "正在下载…" }
                    else -> "下载并导入"
                },
                tone = ButtonTone.Solid,
                enabled = !dav.busy,
                onClick = { vm.davDownload() },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Dim.md))
            Row {
                ActionButton(text = "返回", onClick = onCancel)
                Spacer(Modifier.weight(1f))
                ActionButton(text = "登录教务系统", onClick = onLogin)
            }
        }
    }

    // 下载完成后同一套确认框：导入会覆盖本机数据，不能点一下就发生
    state.dav.pendingImport?.let { plan ->
        ImportConfirmDialog(
            plan = plan,
            onConfirm = { vm.davConfirmImport() },
            onDismiss = { vm.davCancelImport() },
        )
    }
}
