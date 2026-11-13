package com.luolit.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors

/**
 * **在原地向下伸展**的分组容器（不是弹出窗口、不是跳转）。
 *
 * 仿概览页时间轴卡片的展开：标题行可点，点击后下方内容用
 * `AnimatedVisibility` + `expandVertically` **平滑向下生长**，再次点击收起。
 *
 * | 取舍 | 原来 | 现在 |
 * |---|---|---|
 * | 二级菜单 | 跳转到独立页面 | 在原地伸展 |
 * | 主题配色下拉 | 弹出窗口 | 原地向下伸展 |
 *
 * 右侧箭头是**视觉提示「可展开」**（旋转指示），不是「跳转」符号。
 */
@Composable
fun ExpandableSection(
    title: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    /** 默认是否展开（只读态诊断、网络错误这类想一进来就看到内容的场景）。 */
    defaultExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by remember { mutableStateOf(defaultExpanded) }
    val arrowRotation by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy),
        label = "sectionArrow",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(com.luolit.app.ui.theme.Dim.cardShape)
            .background(com.luolit.app.ui.theme.cardBackground())
            .border(1.dp, LocalExtraColors.current.hairline, com.luolit.app.ui.theme.Dim.cardShape),
    ) {
        // 标题行：整行可点，右侧箭头旋转指示展开/收起
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = Dim.cardPad, vertical = Dim.controlPadV),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!detail.isNullOrBlank()) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) "收起" else "展开",
                modifier = Modifier.size(20.dp).rotate(arrowRotation),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // **向下平动展开**：expandVertically + fadeIn，像时间轴卡片那样自然生长
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ) + fadeIn(),
            exit = shrinkVertically(
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
            ) + fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dim.cardPad, vertical = Dim.sm),
                content = content,
            )
        }
    }
}
