package com.luolit.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luolit.app.core.data.support.AnnouncementService
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

private sealed interface AnnouncementLoad {
    data object Loading : AnnouncementLoad
    data class Ready(val blocks: List<ReleaseNoteBlock>) : AnnouncementLoad
    data class Failed(val message: String) : AnnouncementLoad
}

/**
 * 公告：从 GitHub 仓库根目录的 `ANNOUNCEMENT.md` 读取正文。
 *
 * 打开即拉一次，右上角「刷新」重新请求；失败时给出原因与重试入口。
 * Markdown 清洗复用更新说明那套 [parseReleaseNoteBlocks]，两类内容排版一致。
 */
@Composable
internal fun AnnouncementSheet(onDismiss: () -> Unit) {
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
    LaunchedEffect(Unit) { sheetState.show() }
    var reload by remember { mutableIntStateOf(0) }
    val load by produceState<AnnouncementLoad>(AnnouncementLoad.Loading, reload) {
        value = AnnouncementLoad.Loading
        value = try {
            AnnouncementLoad.Ready(parseReleaseNoteBlocks(AnnouncementService.fetch()))
        } catch (e: Exception) {
            AnnouncementLoad.Failed(e.message ?: "读取公告失败")
        }
    }

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = "公告",
            actions = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MochiButton(
                        onClick = { reload++ },
                        enabled = load !is AnnouncementLoad.Loading,
                        style = MochiButtonStyle.Text,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Text("刷新")
                    }
                    MochiButton(
                        onClick = onDismiss,
                        style = MochiButtonStyle.Text,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Text("关闭")
                    }
                }
            },
        )
        MochiSheetContent {
            when (val current = load) {
                AnnouncementLoad.Loading -> MochiListSection {
                    MochiListRow(title = "正在从 GitHub 读取公告…")
                }

                is AnnouncementLoad.Failed -> MochiListSection {
                    MochiListRow(
                        title = "读取失败",
                        subtitle = current.message,
                        leading = { LitIcon(LitIcons.Warning) },
                    )
                    MochiListRow(
                        title = "重试",
                        leading = { LitIcon(LitIcons.Refresh) },
                        chevron = true,
                        onClick = { reload++ },
                    )
                }

                is AnnouncementLoad.Ready -> if (current.blocks.isEmpty()) {
                    MochiListSection {
                        MochiListRow(
                            title = "暂无公告",
                            subtitle = "仓库里的 ANNOUNCEMENT.md 还是空的",
                        )
                    }
                } else {
                    MochiListSection(header = "来自 GitHub 仓库") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            current.blocks.forEach { block ->
                                Text(
                                    text = block.text,
                                    style = if (block.heading) {
                                        MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.Bold)
                                    } else {
                                        MochiTheme.textStyles.body
                                    },
                                    color = if (block.heading) {
                                        MochiTheme.colorScheme.onSurface
                                    } else {
                                        MochiTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
