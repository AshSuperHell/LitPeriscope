package com.luolit.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import java.util.Locale
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.luolit.app.ui.theme.Dim
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val WEEKDAY = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val WEEKDAY_FULL = listOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")
private val MONTH_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

fun LocalDate.mdLabel(): String = format(MONTH_DAY)

fun LocalDate.fullLabel(): String = "${mdLabel()} ${WEEKDAY_FULL[dayOfWeek.value - 1]}"

fun weekdayLabel(index: Int): String = WEEKDAY.getOrElse(index) { "" }

fun weekdayChar(index: Int): String = "一二三四五六日".getOrElse(index) { '·' }.toString()

fun todayDate(): LocalDate = LocalDate.now()

fun greeting(): String = when (LocalTime.now().hour) {
    in 0..4 -> "夜深了"
    in 5..10 -> "早上好"
    in 11..12 -> "中午好"
    in 13..17 -> "下午好"
    else -> "晚上好"
}

fun nowMinute(): Int = LocalTime.now().let { it.hour * 60 + it.minute }

/**
 * 每分钟自动更新的「当前分钟数」。
 *
 * 之前页面只在进入时算一次 nowMinute()，此后不再重组，
 * 时间轴上的「现在」就一直停在打开页面的那一刻。
 * 这里对齐到整分钟轮询，让时间线、状态胶囊、倒计时都跟着走。
 */
@Composable
fun rememberNowMinute(): Int {
    var minute by remember { mutableStateOf(nowMinute()) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = LocalTime.now()
            // 睡到下一个整分钟，避免 60 秒固定轮询带来的漂移
            val millisToNextMinute = (60L - now.second) * 1000L - now.nano / 1_000_000L
            delay(millisToNextMinute.coerceAtLeast(200L))
            minute = nowMinute()
        }
    }
    return minute
}

// 固定 Locale.ROOT：教务给的是 ASCII 数字与小数点，成绩页不该跟着系统语言
// 变成 "3,5"（德语）或阿拉伯-印度数字 —— 学生拿这个数字去对教务系统会对不上。
fun trimNum(value: Double): String = if (value == value.toLong().toDouble()) {
    value.toLong().toString()
} else {
    String.format(Locale.ROOT, "%.1f", value)
}

fun two(value: Double): String = String.format(Locale.ROOT, "%.2f", value)

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (action != null) {
            Spacer(Modifier.width(Dim.md))
            action()
        }
    }
}

@Composable
fun StatValue(label: String, value: String, unit: String? = null) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MaterialTheme.typography.headlineSmall)
            if (unit != null) {
                Spacer(Modifier.width(Dim.hair))
                Text(unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * 空状态：一句话说清「为什么空」，必要时给一个出口。
 *
 * 考试页、成绩页、课表页原本各写一份——一个居中带按钮、一个只有一行灰字、
 * 一个塞在列表第一项里。同一个 App 里「没有内容」应该长同一个样。
 */
@Composable
fun EmptyHint(
    title: String,
    hint: String? = null,
    modifier: Modifier = Modifier,
    fill: Boolean = true,
    action: (@Composable () -> Unit)? = null,
) {
    Box(
        modifier = if (fill) modifier.fillMaxSize() else modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = Dim.xl, vertical = Dim.xl),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!hint.isNullOrBlank()) {
                Spacer(Modifier.height(Dim.sm))
                Text(
                    hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    textAlign = TextAlign.Center,
                )
            }
            if (action != null) {
                Spacer(Modifier.height(Dim.gap))
                action()
            }
        }
    }
}

