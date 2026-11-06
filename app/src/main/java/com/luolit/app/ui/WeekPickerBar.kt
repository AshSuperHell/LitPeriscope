package com.luolit.app.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luolit.app.data.Week
import java.time.LocalDate

/**
 * 周次选择轴：长按底部「课表」后，底部导航栏原地展开成这条可滑动的周次带。
 *
 * 交互：
 *  - 左右滑动浏览整学期各周
 *  - 点某一周 → 立即切到那周课表
 *  - 再次长按（或点外部）→ 收回到普通导航栏
 *
 * 动画：容器高度从导航栏高度展开到轴高度，同时透明度淡入，
 * 用 spring 让展开/收缩有轻微回弹，不突兀。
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

    // 展开时自动滚到当前周，避免每次都从头找
    LaunchedEffect(weeks.size) {
        if (currentIndex in weeks.indices) {
            listState.animateScrollToItem(currentIndex.coerceAtLeast(0))
        }
    }

    val todayIso = today.toString()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(LocalExtraColors.current.card)
            .pointerInput(Unit) {
                // 长按空白区也能收起
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var moved = false
                    drag(down.id) { change ->
                        moved = true
                        change.consume()
                    }
                    if (!moved) onCollapse()
                }
            }
            .padding(vertical = 10.dp),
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
            Text(
                "左右滑动 · 点选切换",
                style = MaterialTheme.typography.labelSmall,
                color = LocalExtraColors.current.muted.copy(alpha = 0.8f),
            )
        }
        Spacer(Modifier.height(10.dp))

        LazyRow(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(weeks.size) { i ->
                val week = weeks[i]
                val selected = i == currentIndex
                val isTodayWeek = week.days.any { it.date == todayIso }
                val isPast = i < currentIndex

                // 选中的一周稍大一点，带动画
                val scale by animateFloatAsState(
                    targetValue = if (selected) 1f else 0.94f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium,
                    ),
                    label = "weekScale",
                )

                Column(
                    modifier = Modifier
                        .width(56.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            when {
                                selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                else -> LocalExtraColors.current.cardAlt
                            },
                        )
                        .pointerInput(i) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var dragged = false
                                drag(down.id) { change ->
                                    dragged = true
                                    change.consume()
                                }
                                // 只有在没有拖动的情况下才算点选
                                if (!dragged) onPick(i)
                            }
                        }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "${week.no}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = when {
                            selected -> MaterialTheme.colorScheme.primary
                            isPast -> LocalExtraColors.current.muted
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                    )
                    Text(
                        LocalDate.parse(week.monday).mdLabel(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                        } else {
                            LocalExtraColors.current.muted.copy(alpha = 0.75f)
                        },
                        maxLines = 1,
                    )
                    if (isTodayWeek) {
                        Spacer(Modifier.height(3.dp))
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
