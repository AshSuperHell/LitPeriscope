package com.luolit.app.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.luolit.app.data.Week
import java.time.LocalDate

/**
 * 周次轴：课表页长按「课表」后，整条导航栏变身成这条可左右滑动的周次带。
 *
 * 注意：这里**不能**在容器上挂消费拖拽的 pointerInput。
 * 之前就是这样写的，横向拖拽全被外层吃掉，LazyRow 一点都滑不动。
 * 现在外层不拦手势，滑动交给 LazyRow，点选交给每周格子自己的 clickable。
 */
@Composable
fun WeekPickerBar(
    weeks: List<Week>,
    currentIndex: Int,
    today: LocalDate,
    onPick: (Int) -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val todayIso = today.toString()

    // 展开时滚到当前周，省得每次都从头找
    LaunchedEffect(currentIndex, weeks.size) {
        if (weeks.isNotEmpty()) {
            listState.animateScrollToItem(currentIndex.coerceIn(0, weeks.lastIndex))
        }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "选择周次",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.weight(1f))
            // 收起入口：点这里回到普通导航栏
            Text(
                "收起",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onCollapse)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.height(6.dp))

        LazyRow(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(weeks.size) { i ->
                val week = weeks[i]
                val selected = i == currentIndex
                val isTodayWeek = week.days.any { it.date == todayIso }

                val scale by animateFloatAsState(
                    targetValue = if (selected) 1f else 0.95f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium,
                    ),
                    label = "weekScale",
                )

                Column(
                    modifier = Modifier
                        .width(52.dp)
                        .fillMaxHeight()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            else LocalExtraColors.current.cardAlt,
                        )
                        .clickable { onPick(i) }
                        .padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        "${week.no}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        LocalDate.parse(week.monday).mdLabel(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                        } else {
                            LocalExtraColors.current.muted.copy(alpha = 0.8f)
                        },
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                    )
                    if (isTodayWeek) {
                        Spacer(Modifier.height(2.dp))
                        Box(
                            Modifier
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 纵向周次轴：横屏侧栏里长按「课表」后，导航区原地变成这条可上下滑动的周次带。
 *
 * 与横向 WeekPickerBar 同一套交互：上下滑动浏览、点选切周、当前周高亮带圆点。
 * 横屏侧栏高度有限，纵向排布一屏能看到更多周，符合「横屏纵向波动时间轴」的设计。
 */
@Composable
fun VerticalWeekPicker(
    weeks: List<Week>,
    currentIndex: Int,
    today: LocalDate,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val todayIso = today.toString()

    LaunchedEffect(currentIndex, weeks.size) {
        if (weeks.isNotEmpty()) {
            listState.animateScrollToItem(currentIndex.coerceIn(0, weeks.lastIndex))
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(weeks.size) { i ->
            val week = weeks[i]
            val selected = i == currentIndex
            val isTodayWeek = week.days.any { it.date == todayIso }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        else LocalExtraColors.current.cardAlt,
                    )
                    .clickable { onPick(i) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${week.no}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.width(28.dp),
                )
                Text(
                    LocalDate.parse(week.monday).mdLabel(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                    } else {
                        LocalExtraColors.current.muted.copy(alpha = 0.8f)
                    },
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                if (isTodayWeek) {
                    Box(
                        Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
    }
}
