package com.luolit.app.ui.native

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIconTile
import com.luolit.app.core.designsystem.icon.LitIcons
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold

/** 占位页里列出的一项待迁移功能。 */
@Immutable
data class PlannedFeature(val icon: String, val title: String)

/**
 * 迁移期占位页：明确告知功能尚未原生化，不伪装成已完成页面。
 *
 * 除了状态行，还把这一页计划接入的功能列出来 —— 用户知道这里以后会有什么，
 * 迁移进度也就在应用里看得见，不用翻文档。
 *
 * 自带标题栏。**需要放进别的脚手架里时用 [migrationPlaceholderItems]**，
 * 否则会套出两层标题栏。
 */
@Composable
fun NativeMigrationPlaceholder(
    title: String,
    description: String,
    features: List<PlannedFeature>,
    modifier: Modifier = Modifier,
) {
    // 用 Lazy 版而不是 Column 版：内容本来就是一组 MochiListSection，
    // 而且设置页是推入页、正文在 MochiLazyCompactTitleScaffold 的 LazyListScope 里，
    // 两边共用同一个 migrationPlaceholderItems 才能只有一份文案。
    MochiLazyLargeTitleScaffold(
        title = title,
        subtitle = "原生页面迁移中",
        modifier = modifier,
    ) {
        migrationPlaceholderItems(description, features)
    }
}

/**
 * 占位页的内容部分，不含标题栏。
 *
 * 拆出来是因为设置页现在是**推入页**：它需要带返回按钮的紧凑标题栏
 * （[ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold]），而占位内容是它的正文。
 * 两个脚手架各画一层标题栏会叠成两层，所以内容单独成函数。
 */
fun LazyListScope.migrationPlaceholderItems(
    description: String,
    features: List<PlannedFeature>,
) {
    item(key = "migration-state") {
        MochiListSection {
            MochiListRow(
                title = "功能正在迁移",
                subtitle = description,
                leading = { LitIconTile(LitIcons.Building) },
                leadingStyle = MochiListLeadingStyle.Tile,
            )
        }
    }
    if (features.isNotEmpty()) {
        item(key = "migration-features-header") {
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
