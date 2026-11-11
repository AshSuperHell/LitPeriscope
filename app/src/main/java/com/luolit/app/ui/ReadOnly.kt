package com.luolit.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.ui.theme.Dim
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val SYNC_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm")

/**
 * 只读浏览横幅。
 *
 * 登录态失效（教务返回未登录）之后，页面照常显示缓存数据，但顶部常驻这一条：
 * 说明「为什么不能刷新」+ 给出唯一的出口（重新登录）。常驻而不是弹一次对话框，
 * 是因为这个状态会一直持续到重新登录为止——弹窗关掉后页面看着跟正常一样，
 * 下次点刷新又是一次失败，用户只会觉得「这 App 坏了」。
 */
@Composable
fun ReadOnlyBanner(
    lastSyncAt: Long,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.error
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(Dim.innerShape)
            .background(accent.copy(alpha = 0.10f))
            .border(1.dp, accent.copy(alpha = 0.30f), Dim.innerShape)
            .padding(
                start = Dim.innerPad,
                end = Dim.sm,
                top = Dim.controlPadV,
                bottom = Dim.controlPadV,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Lock,
            contentDescription = null,
            modifier = Modifier.size(17.dp),
            tint = accent,
        )
        Spacer(Modifier.width(Dim.md))
        Column(Modifier.weight(1f)) {
            Text(
                "登录态已失效 · 只读浏览",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                maxLines = 1,
            )
            Text(
                syncHint(lastSyncAt),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ActionButton(
            text = "重新登录",
            tone = ButtonTone.Solid,
            onClick = onLogin,
        )    }
}

/** 「缓存更新于 11月11日 20:58」。 */
internal fun syncHint(lastSyncAt: Long): String {
    if (lastSyncAt <= 0L) return "正在看本地缓存"
    val at = Instant.ofEpochMilli(lastSyncAt).atZone(ZoneId.systemDefault())
    return "缓存更新于 ${at.format(SYNC_FMT)}"
}
