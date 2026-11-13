package com.luolit.app.ui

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.data.HelpDoc
import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DOC_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * 使用手册页。
 *
 * 内容来自 Gitee 上的 `docs/HELP.md`，**不在安装包里**：手册要能随时修，
 * 而发版不该被一句文案绑住。取回策略见 [HelpDoc]：先缓存后网络，离线时也能读。
 *
 * 三种界面状态：
 *  - 首次进入且没有缓存 → 转圈，等网络；
 *  - 有内容（缓存或刚拉到的）→ 正文 + 顶部来源条；
 *  - 没有内容且拉取失败 → 错误说明 + 重试。
 */
@Composable
fun HelpScreen(
    wide: Boolean,
    widthModifier: Modifier,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var blocks by remember { mutableStateOf<List<MdBlock>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var offline by remember { mutableStateOf(false) }
    var updatedAt by remember { mutableLongStateOf(0L) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(attempt) {
        loading = true
        error = null
        // 1) 先把缓存端上来：地铁里、校园网抖动时也能立刻读到内容
        val cached = withContext(Dispatchers.IO) { HelpDoc.readCache(context) }
        if (cached != null && blocks.isEmpty()) {
            blocks = Markdown.parse(cached)
            updatedAt = HelpDoc.cacheTime(context)
        }
        // 2) 再拉最新版；失败不清空已有内容，只标一句「离线」
        val result = runCatching { HelpDoc.fetch(context) }
        result.onSuccess { text ->
            blocks = Markdown.parse(text)
            updatedAt = HelpDoc.cacheTime(context)
            offline = false
        }.onFailure { e ->
            if (blocks.isEmpty()) {
                error = e.message ?: "拉取文档失败"
            } else {
                offline = true
            }
        }
        loading = false
    }

    PageScaffold(
        title = "使用手册",
        subtitle = if (blocks.isEmpty()) null else "洛理Lite 用户手册",
        wide = wide,
    ) {
        when {
            error != null && blocks.isEmpty() -> DocError(
                message = error ?: "",
                onRetry = { attempt++ },
            )

            blocks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(Dim.section))
                    Text("正在从 Gitee 取回手册…", style = MaterialTheme.typography.bodySmall)
                }
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = Dim.listBottom + LocalDockSpace.current),
                verticalArrangement = Arrangement.spacedBy(Dim.gap),
            ) {
                item(key = "source") {
                    SourceStrip(
                        updatedAt = updatedAt,
                        offline = offline,
                        loading = loading,
                        onReload = { attempt++ },
                        modifier = widthModifier,
                    )
                }
                itemsIndexed(blocks) { _, block ->
                    // 用手册的段落序号当 key：文档整体换版时顺序可能变，
                    // 但同一次阅读期间滚动位置不会因为「重新解析」而丢
                    Box(Modifier.padding(horizontal = if (wide) 0.dp else Dim.hair)) {
                        MdBlockView(block)
                    }
                }
            }
        }
    }
}

/**
 * 顶部来源条：这份文档从哪来、什么时候取的、现在是不是离线。
 *
 * 不写「点击这里」之类的引导语，只用图标 + 一句话交代事实；
 * 「重新加载」放在右端，需要时找得到，不需要时不占地。
 */
@Composable
private fun SourceStrip(
    updatedAt: Long,
    offline: Boolean,
    loading: Boolean,
    onReload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = if (offline) LocalExtraColors.current.muted else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(Dim.innerShape)
            .background(LocalExtraColors.current.cardAlt)
            .border(1.dp, LocalExtraColors.current.hairline, Dim.innerShape)
            .padding(horizontal = Dim.md, vertical = Dim.controlPadV),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (offline) Icons.Filled.CloudOff else Icons.Filled.Cloud,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = accent,
        )
        Spacer(Modifier.size(Dim.md))
        Column(Modifier.weight(1f)) {
            Text(
                if (offline) "离线 · 显示上次缓存" else "在线 · 来自 Gitee",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                maxLines = 1,
            )
            Text(
                buildString {
                    append(HelpDoc.SOURCE_LABEL)
                    if (updatedAt > 0L) append(" · ").append(docTime(updatedAt))
                },
                style = MaterialTheme.typography.labelSmall,
                color = LocalExtraColors.current.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.size(Dim.md))
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        } else {
            ActionButton(text = "重新加载", onClick = onReload)
        }
    }
}

@Composable
private fun DocError(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(Dim.xl), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("没能取到手册", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(Dim.md))
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Dim.xl))
            ActionButton(text = "重试", tone = ButtonTone.Solid, onClick = onRetry)
        }
    }
}

private fun docTime(millis: Long): String =
    DOC_TIME_FMT.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
