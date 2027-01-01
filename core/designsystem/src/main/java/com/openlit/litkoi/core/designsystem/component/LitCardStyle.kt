package com.openlit.litkoi.core.designsystem.component

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ui.feice.mochi.list.MochiListDefaults

//不能用 Modifier.padding(16.dp) 一把梭：MochiListCard 自己会给首末行留「首末白」 （依据文字与图标的测量锚点），再叠一层等量内边距就会比旁边的 MochiListRow 多缩进一截。
@Composable
fun Modifier.litCardPadding(): Modifier = this.padding(
    horizontal = MochiListDefaults.RowPadding,
    vertical = 14.dp,
)

//Mochi 的 Text 没有 fontWeight 参数，字重是字阶本身的一部分，想加粗只能改 TextStyle。
fun emph(style: TextStyle, weight: FontWeight): TextStyle = style.copy(fontWeight = weight)