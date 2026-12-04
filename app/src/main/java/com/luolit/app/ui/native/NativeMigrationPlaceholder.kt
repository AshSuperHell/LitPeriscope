package com.luolit.app.ui.native

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Construction
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.LitIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

/** 迁移期占位页：明确告知功能尚未原生化，不伪装成已完成页面。 */
@Composable
fun NativeMigrationPlaceholder(
    title: String,
    description: String,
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
                leading = {
                    LitIcon(
                        imageVector = Icons.Default.Construction,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                },
                leadingStyle = MochiListLeadingStyle.Symbol,
            )
        }
    }
}
