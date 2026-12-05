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

/**
 * 卡片标题胶囊：卡片叫什么的那个小标签，放在卡片**里面**。
 *
 * 之前每张卡上方都有一条 17sp 的分组小标题，概览一屏七八张卡就是七八条标题，
 * 视觉上比卡片内容还抢。收进胶囊后标题只占一个角落，段落节奏交给卡片本身。
 * 底色刻意用中性灰而不是主题色：[LitStatusPill] 的彩色胶囊表示「状态」，
 * 两者可能同框（如考试卡的标题与「期末」），颜色分开才不会读混。
 */
@Composable
fun LitCardTitle(text: String, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            // 中性灰底，不用主题色：主题色胶囊留给「期末」「正在上课」这类状态，
            // 标题和状态在同一张卡里挨着时，两种胶囊要一眼分得开
            .background(scheme.surfaceContainerHigh)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}