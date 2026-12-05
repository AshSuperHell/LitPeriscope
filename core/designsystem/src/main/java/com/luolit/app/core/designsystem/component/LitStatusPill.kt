package com.luolit.app.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/**
 * 状态胶囊：淡底 + 同色字。概览的状态标、课表的「本周 / 今天 / 正在上课」、
 * 考试页的倒计时都用它 —— 同一种「这是个状态，不是正文」的视觉语言。
 *
 * 底色透明度按深浅分开给：浅色背景下 13% 已经能看出一个圆角块，
 * 深色背景下同样的 13% 几乎与背景同色，胶囊就只剩几个悬空的小字。
 *
 * [container] 留给中性胶囊（如课表周次里的非本周标签）：它不跟文字同色，
 * 而是一块独立的灰底。不传就用 [color] 的淡底。
 */
@Composable
fun LitStatusPill(
    text: String,
    color: Color = MochiTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
    container: Color? = null,
) {
    val scheme = MochiTheme.colorScheme
    val alpha = if (scheme.isDark) 0.22f else 0.13f
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(container ?: color.copy(alpha = alpha))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = color,
            maxLines = 1,
        )
    }
}