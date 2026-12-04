package com.luolit.app.ui.native

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIconTile
import com.luolit.app.core.designsystem.icon.LitIcons
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

/** 占位页里列出的一项待迁移功能。 */
@Immutable
data class PlannedFeature(val icon: String, val title: String)

/**
 * 迁移期占位页：明确告知功能尚未原生化，不伪装成已完成页面。
 *
 * 除了状态行，还把这一页计划接入的功能列出来 —— 用户知道这里以后会有什么，
 * 迁移进度也就在应用里看得见，不用翻文档。
 */
@Composable
fun NativeMigrationPlaceholder(
    title: String,
    description: String,
    features: List<PlannedFeature>,
    modifier: Modifier = Modifier,
) {
    MochiLargeTitleScaffold(
        title = title,
        subtitle = "原生页面迁移中",
        modifier = modifier,
    ) {
        MochiListSection {
            MochiListRow(
                title = "功能正在迁移",
                subtitle = description,
                leading = { LitIconTile(LitIcons.Building) },
                leadingStyle = MochiListLeadingStyle.Tile,
            )
        }
        if (features.isNotEmpty()) {
            MochiListSection(header = "计划接入") {
                features.forEach { feature ->
                    MochiListRow(
                        title = feature.title,
                        leading = { LitIcon(feature.icon) },
                        leadingStyle = MochiListLeadingStyle.Symbol,
                    )
                }
            }
        }
    }
}
