package com.luolit.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.luolit.app.MainActivity
import com.luolit.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 桌面课表小组件。
 *
 * 以前是 `AppWidgetProvider` + `RemoteViews` + 一个 `RemoteViewsService`，五个 Java 文件、
 * 七个 XML 布局，还带着一串 HyperOS 专属 hack（400ms 补推、`ListView` 用 `wrap_content`
 * 让点击冒泡、`notifyAppWidgetViewDataChanged`）。Glance 用 Compose 写，这些都不需要了。
 *
 * **没有切换按钮**：小组件只回答一个问题「接下来要上什么课」。
 * 今天有课就是今天，今天没课就自动滚到下一次，标题里写明「明天 / 后天 / 下周一」。
 *
 * 一个 provider 覆盖全部尺寸：
 *
 * | 尺寸 | 内容 |
 * |---|---|
 * | < 180dp 宽 | 紧凑：日期 + 节数，不列课程 |
 * | 180–280dp | 单栏：接下来那一天的课程 |
 * | ≥ 280dp | 双栏：接下来两天并排 |
 */
class ScheduleGlanceWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(setOf(SmallSize, MediumSize, WideSize))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // 读快照是文件 IO，放到后台线程；一次渲染要查今天和后面两天，所以只解析一遍 JSON
        val model = withContext(Dispatchers.IO) {
            val data = WidgetRows.load(context)
            val today = viewOf(data, WidgetRows.TODAY)
            val next = WidgetRows.upcomingLessonOffsets(data, 1, LOOKAHEAD).map { viewOf(data, it) }
            WidgetModel(today, next)
        }

        provideContent {
            val size = LocalSize.current
            when {
                size.width < MediumSize.width -> CompactCard(model)
                size.width < WideSize.width -> SingleColumnCard(model)
                else -> DualColumnCard(model)
            }
        }
    }
}

class ScheduleWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = ScheduleGlanceWidget()
}

// ---------------------------------------------------------------------------
// 数据
// ---------------------------------------------------------------------------

/** 某一天要画的东西：哪一天、有哪些课、当天统计。 */
private data class DayView(
    val offset: Int,
    val rows: List<WidgetRows.Row>,
    val summary: WidgetRows.DaySummary,
)

/**
 * 一屏所需的数据。
 *
 * [primary] 是「接下来」那一天：今天有课就是今天，否则往后第一个有课的日子；
 * 两周内都没课时退回今天（界面转空态，不编造日子）。
 */
private data class WidgetModel(
    val today: DayView,
    val next: List<DayView>,
) {
    val primary: DayView = if (today.rows.isNotEmpty()) today else next.firstOrNull() ?: today

    /** 双栏右栏：primary 之后的下一段有课的日子。 */
    val secondary: DayView? = next.firstOrNull { it.offset > primary.offset }
}

private fun viewOf(data: JSONObject, offset: Int) =
    DayView(offset, WidgetRows.rowsAt(data, offset), WidgetRows.summaryAt(data, offset))

private val SmallSize = DpSize(110.dp, 110.dp)
private val MediumSize = DpSize(180.dp, 180.dp)
private val WideSize = DpSize(280.dp, 180.dp)

/** 往后看几天：双栏最多用到「今天 + 下一次」，两个就够。 */
private const val LOOKAHEAD = 2

/** 点卡片任意位置：打开 App 并落到课表页。 */
private fun openScheduleAction(context: Context) = actionStartActivity(
    Intent(context, MainActivity::class.java).apply {
        putExtra(MainActivity.EXTRA_ROUTE, "schedule")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    },
)

// ---------------------------------------------------------------------------
// 三种尺寸
// ---------------------------------------------------------------------------

@Composable
private fun CompactCard(model: WidgetModel) {
    val view = model.primary
    val day = WidgetRows.dayAt(view.offset)
    val relative = view.offset != WidgetRows.TODAY
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(CardBg)
            .cornerRadius(20.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .clickable(openScheduleAction(LocalContext.current)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            // 紧凑尺寸放不下「明天 12/5」，有相对说法就只留相对说法
            text = if (relative) {
                WidgetRows.relativeLabel(day).ifEmpty { WidgetRows.dateLabel(day) }
            } else {
                WidgetRows.dateLabel(day)
            },
            style = TextStyle(color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Text(
            text = WidgetRows.weekLabel(day),
            style = TextStyle(color = TextSecondary, fontSize = 12.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(6.dp))
        Text(
            text = if (view.summary.totalCount == 0) "无课" else "${view.summary.totalCount} 节",
            style = TextStyle(color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
    }
}

@Composable
private fun SingleColumnCard(model: WidgetModel) {
    val view = model.primary
    val day = WidgetRows.dayAt(view.offset)
    val relative = view.offset != WidgetRows.TODAY

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(CardBg)
            .cornerRadius(20.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .clickable(openScheduleAction(LocalContext.current)),
    ) {
        Text(
            text = WidgetRows.headline(day),
            style = TextStyle(color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Text(
            text = if (relative) {
                WidgetRows.upcomingSubtitle(view.summary)
            } else {
                WidgetRows.subtitleLabel(view.summary)
            },
            style = TextStyle(color = TextSecondary, fontSize = 12.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(8.dp))
        if (view.rows.isEmpty()) {
            EmptyHint()
        } else {
            LessonList(view.rows)
        }
    }
}

@Composable
private fun DualColumnCard(model: WidgetModel) {
    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(CardBg)
            .cornerRadius(20.dp)
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .clickable(openScheduleAction(LocalContext.current)),
    ) {
        DayColumn(model.primary, GlanceModifier.defaultWeight())
        Spacer(GlanceModifier.width(10.dp))
        val second = model.secondary
        if (second != null) {
            DayColumn(second, GlanceModifier.defaultWeight())
        } else {
            NoMoreColumn(GlanceModifier.defaultWeight())
        }
    }
}

@Composable
private fun DayColumn(view: DayView, modifier: GlanceModifier) {
    val day = WidgetRows.dayAt(view.offset)
    val relative = view.offset != WidgetRows.TODAY
    Column(
        modifier = modifier.fillMaxHeight().clickable(openScheduleAction(LocalContext.current)),
    ) {
        Text(
            text = WidgetRows.headline(day),
            style = TextStyle(color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Text(
            text = if (relative) {
                WidgetRows.upcomingSubtitle(view.summary)
            } else {
                WidgetRows.dualSubtitleLabel(view.summary)
            },
            style = TextStyle(color = TextSecondary, fontSize = 11.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(6.dp))
        if (view.rows.isEmpty()) {
            Text(
                text = WidgetRows.emptyLabel(),
                style = TextStyle(color = TextEnded, fontSize = 11.sp),
                maxLines = 2,
            )
        } else {
            LessonList(view.rows, compact = true)
        }
    }
}

@Composable
private fun NoMoreColumn(modifier: GlanceModifier) {
    Column(
        modifier = modifier.fillMaxHeight().clickable(openScheduleAction(LocalContext.current)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "后面两周没有课",
            style = TextStyle(color = TextEnded, fontSize = 11.sp),
            maxLines = 2,
        )
    }
}

// ---------------------------------------------------------------------------
// 零件
// ---------------------------------------------------------------------------

@Composable
private fun LessonList(rows: List<WidgetRows.Row>, compact: Boolean = false) {
    LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
        items(rows) { row ->
            LessonRow(row, compact)
        }
    }
}

@Composable
private fun LessonRow(row: WidgetRows.Row, compact: Boolean) {
    val ongoing = row.state == WidgetRows.LessonState.ONGOING
    val ended = row.state == WidgetRows.LessonState.ENDED
    // 间距必须由外层节点提供：Glance 的 padding 与 background 作用在同一节点上，
    // 写在同一个 Row 里的话背景会把 padding 区域一起涂掉，两行就贴死了。
    Column(
        modifier = GlanceModifier
            .fillMaxWidth()
            .padding(vertical = if (compact) 3.dp else 4.dp)
            // 课程行也必须可点：桌面上的直觉是「点哪儿都进 App」
            .clickable(openScheduleAction(LocalContext.current)),
    ) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .cornerRadius(if (compact) 8.dp else 10.dp)
                .background(if (ongoing) OngoingBg else if (ended) EndedBg else RowBg)
                .padding(horizontal = 8.dp, vertical = if (compact) 5.dp else 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左侧色条：Glance 没有 border，用一个窄 Box 代替
            Box(
                modifier = GlanceModifier
                    .width(3.dp)
                    .height(if (compact) 26.dp else 30.dp)
                    .cornerRadius(2.dp)
                    .background(toneColor(row.toneIndex)),
            ) {}
            Spacer(GlanceModifier.width(7.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = row.title,
                    style = TextStyle(
                        color = if (ongoing) TextOngoing else if (ended) TextEnded else TextPrimary,
                        fontSize = if (compact) 11.sp else 13.sp,
                        fontWeight = if (row.isNext) FontWeight.Bold else FontWeight.Normal,
                    ),
                    maxLines = 1,
                )
                val meta = if (compact) WidgetRows.compactMeta(row) else WidgetRows.wideMeta(row)
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = TextStyle(color = TextSecondary, fontSize = if (compact) 9.sp else 11.sp),
                        maxLines = 1,
                    )
                }
            }
            if (!compact && row.sectionLabel.isNotEmpty()) {
                Text(
                    text = row.sectionLabel,
                    style = TextStyle(color = TextSecondary, fontSize = 10.sp, textAlign = TextAlign.End),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun EmptyHint() {
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = WidgetRows.emptyLabel(),
            style = TextStyle(color = TextSecondary, fontSize = 12.sp),
            maxLines = 2,
        )
        Spacer(GlanceModifier.height(4.dp))
        Text(
            text = WidgetRows.emptySubLabel(),
            style = TextStyle(color = TextEnded, fontSize = 10.sp),
            maxLines = 2,
        )
    }
}

// ---------------------------------------------------------------------------
// 颜色
// ---------------------------------------------------------------------------

private fun color(resId: Int) = ColorProvider(resId)

private val CardBg = color(R.color.widget_bg)
private val RowBg = color(R.color.widget_card_bg)
private val OngoingBg = color(R.color.widget_card_ongoing_bg)
private val EndedBg = color(R.color.widget_card_ended_bg)

private val TextPrimary = color(R.color.widget_text_primary)
private val TextOngoing = color(R.color.widget_text_ongoing)
private val TextSecondary = color(R.color.widget_text_secondary)
private val TextEnded = color(R.color.widget_text_ended)

private val Accent = color(R.color.widget_tone_1)

private val ToneColors = listOf(
    color(R.color.widget_tone_1),
    color(R.color.widget_tone_2),
    color(R.color.widget_tone_3),
    color(R.color.widget_tone_4),
    color(R.color.widget_tone_5),
    color(R.color.widget_tone_6),
)

private fun toneColor(index: Int): ColorProvider =
    ToneColors[(index - 1).coerceIn(0, ToneColors.lastIndex)]

/**
 * 给业务侧用的刷新入口。
 *
 * Glance 的 `updateAll` 是 suspend，而调用点（写快照、清数据、冷启动）都是同步函数，
 * 这里用一个独立作用域把它丢到后台，调用方不需要感知协程。
 */
object ScheduleWidgets {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun refresh(context: Context) {
        val app = context.applicationContext
        scope.launch { runCatching { ScheduleGlanceWidget().updateAll(app) } }
    }
}
