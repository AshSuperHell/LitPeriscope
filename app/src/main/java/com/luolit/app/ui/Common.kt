package com.luolit.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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

/** 「35 分钟后」「2 小时 10 分后」；纯函数实现见 [deltaLabel]。 */
fun humanDelta(targetMinute: Int): String = deltaLabel(targetMinute, nowMinute())

fun trimNum(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else String.format("%.1f", value)

fun two(value: Double): String = String.format("%.2f", value)

fun pad2(value: Int): String = value.toString().padStart(2, '0')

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
            Spacer(Modifier.width(8.dp))
            action()
        }
    }
}

@Composable
fun EmptyState(title: String, hint: String = "", modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (hint.isNotBlank()) {
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                Spacer(Modifier.width(2.dp))
                Text(unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun BoxedPlaceholder() {
    Box(Modifier.fillMaxSize())
}
