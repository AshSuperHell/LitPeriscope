package com.openlit.litkoi.widget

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
import androidx.glance.appwidget.GlanceAppWidgetManager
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
import com.openlit.litkoi.MainActivity
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.model.TimetableData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ScheduleGlanceWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(setOf(MediumSize, WideSize))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val model = loadModel(context)
        val colors = loadColors(context)

        provideContent {
            AuthLog.record("Widget", "渲染双列 $id 今天${model.today.rows.size}行")
            if (LocalSize.current.width < WideSize.width) {
                SingleColumnCard(model, colors)
            } else {
                DualColumnCard(model, colors)
            }
        }
    }
}

class ScheduleSingleGlanceWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(setOf(SingleSmallSize, SingleMediumSize, SingleTallSize))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val model = loadModel(context)
        val colors = loadColors(context)
        AuthLog.record("Widget", "渲染单列 $id 今天${model.today.rows.size}行")

        provideContent {
            SingleColumnCard(model, colors)
        }
    }
}

//读快照是文件 IO，放到后台线程；一次渲染要查今天和后面两天，所以只解析一遍 JSON。
//initialLayout（一个转圈占位），而那块占位在桌面上看起来就是「一直刷新、 永远转不完」。
private suspend fun loadModel(context: Context): WidgetModel = withContext(Dispatchers.IO) {
    runCatching {
        val data = WidgetRows.load(context)
        val today = viewOf(data, WidgetRows.TODAY)
        val next = WidgetRows.upcomingLessonOffsets(data, 1, LOOKAHEAD).map { viewOf(data, it) }
        WidgetModel(today, next)
    }.onFailure { recordFailure("读快照", it) }
        .getOrElse { emptyModel() }
}

private suspend fun loadColors(context: Context): WidgetColors = withContext(Dispatchers.IO) {
    runCatching { WidgetColors.of(context) }
        .onFailure { recordFailure("取配色", it) }
        .getOrElse { WidgetColors.fallback() }
}

private fun recordFailure(what: String, error: Throwable) {
    AuthLog.record("Widget", "${what}失败：${error::class.java.simpleName}: ${error.message}")
}

private fun emptyModel(): WidgetModel {
    val today = viewOf(null, WidgetRows.TODAY)
    return WidgetModel(today, emptyList())
}

class ScheduleWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = ScheduleGlanceWidget()
}

class ScheduleSingleWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = ScheduleSingleGlanceWidget()
}


private data class DayView(
    val offset: Int,
    val rows: List<WidgetRows.Row>,
    val summary: WidgetRows.DaySummary,
)

//primary 是「接下来」那一天：今天有课就是今天，否则往后第一个有课的日子； 两周内都没课时退回今天（界面转空态，不编造日子）。
private data class WidgetModel(
    val today: DayView,
    val next: List<DayView>,
) {
    val primary: DayView = if (today.rows.isNotEmpty()) today else next.firstOrNull() ?: today

    val secondary: DayView? = next.firstOrNull { it.offset > primary.offset }
}

private fun viewOf(data: TimetableData?, offset: Int) =
    DayView(offset, WidgetRows.rowsAt(data, offset), WidgetRows.summaryAt(data, offset))

private val MediumSize = DpSize(180.dp, 180.dp)
private val WideSize = DpSize(280.dp, 180.dp)

private val SingleSmallSize = DpSize(110.dp, 110.dp)
private val SingleMediumSize = DpSize(110.dp, 180.dp)
private val SingleTallSize = DpSize(110.dp, 260.dp)

private const val LOOKAHEAD = 2

private fun openScheduleAction(context: Context) = actionStartActivity(
    Intent(context, MainActivity::class.java).apply {
        putExtra(MainActivity.EXTRA_ROUTE, "schedule")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    },
)


@Composable
private fun SingleColumnCard(model: WidgetModel, colors: WidgetColors) {
    val view = model.primary
    val day = WidgetRows.dayAt(view.offset)
    val relative = view.offset != WidgetRows.TODAY

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .widgetCard(colors.card)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .clickable(openScheduleAction(LocalContext.current)),
    ) {
        Text(
            text = WidgetRows.headline(day),
            style = TextStyle(color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Text(
            text = if (relative) {
                WidgetRows.upcomingSubtitle(view.summary)
            } else {
                WidgetRows.subtitleLabel(view.summary)
            },
            style = TextStyle(color = colors.textSecondary, fontSize = 12.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(8.dp))
        if (view.rows.isEmpty()) {
            EmptyHint(colors)
        } else {
            LessonList(view.rows, colors)
        }
    }
}

@Composable
private fun DualColumnCard(model: WidgetModel, colors: WidgetColors) {
    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .widgetCard(colors.card)
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .clickable(openScheduleAction(LocalContext.current)),
    ) {
        DayColumn(model.primary, colors, GlanceModifier.defaultWeight())
        Spacer(GlanceModifier.width(10.dp))
        val second = model.secondary
        if (second != null) {
            DayColumn(second, colors, GlanceModifier.defaultWeight())
        } else {
            NoMoreColumn(colors, GlanceModifier.defaultWeight())
        }
    }
}

@Composable
private fun DayColumn(view: DayView, colors: WidgetColors, modifier: GlanceModifier) {
    val day = WidgetRows.dayAt(view.offset)
    val relative = view.offset != WidgetRows.TODAY
    Column(
        modifier = modifier.fillMaxHeight().clickable(openScheduleAction(LocalContext.current)),
    ) {
        Text(
            text = WidgetRows.headline(day),
            style = TextStyle(color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Text(
            text = if (relative) {
                WidgetRows.upcomingSubtitle(view.summary)
            } else {
                WidgetRows.dualSubtitleLabel(view.summary)
            },
            style = TextStyle(color = colors.textSecondary, fontSize = 11.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(6.dp))
        if (view.rows.isEmpty()) {
            Text(
                text = WidgetRows.emptyLabel(),
                style = TextStyle(color = colors.textEnded, fontSize = 11.sp),
                maxLines = 2,
            )
        } else {
            LessonList(view.rows, colors, compact = true)
        }
    }
}

@Composable
private fun NoMoreColumn(colors: WidgetColors, modifier: GlanceModifier) {
    Column(
        modifier = modifier.fillMaxHeight().clickable(openScheduleAction(LocalContext.current)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "后面两周没有课",
            style = TextStyle(color = colors.textEnded, fontSize = 11.sp),
            maxLines = 2,
        )
    }
}


@Composable
private fun LessonList(rows: List<WidgetRows.Row>, colors: WidgetColors, compact: Boolean = false) {
    LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
        items(rows) { row ->
            LessonRow(row, colors, compact)
        }
    }
}

@Composable
private fun LessonRow(row: WidgetRows.Row, colors: WidgetColors, compact: Boolean) {
    val ongoing = row.state == WidgetRows.LessonState.ONGOING
    val ended = row.state == WidgetRows.LessonState.ENDED
    //间距必须由外层节点提供：Glance 的 padding 与 background 作用在同一节点上
    Column(
        modifier = GlanceModifier
            .fillMaxWidth()
            .padding(vertical = if (compact) 3.dp else 4.dp)
            //课程行也必须可点：桌面上的直觉是「点哪儿都进 App」
            .clickable(openScheduleAction(LocalContext.current)),
    ) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .cornerRadius(if (compact) 8.dp else 10.dp)
                .background(
                    when {
                        ongoing -> colors.rowOngoing
                        ended -> colors.rowEnded
                        else -> colors.row
                    },
                )
                .padding(horizontal = 8.dp, vertical = if (compact) 5.dp else 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = GlanceModifier
                    .width(3.dp)
                    .height(if (compact) 26.dp else 30.dp)
                    .cornerRadius(2.dp)
                    .background(colors.tone(row.toneIndex)),
            ) {}
            Spacer(GlanceModifier.width(7.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = row.title,
                    style = TextStyle(
                        color = if (ongoing) {
                            colors.textOngoing
                        } else if (ended) {
                            colors.textEnded
                        } else {
                            colors.textPrimary
                        },
                        fontSize = if (compact) 11.sp else 13.sp,
                        fontWeight = if (row.isNext) FontWeight.Bold else FontWeight.Normal,
                    ),
                    maxLines = 1,
                )
                val meta = if (compact) WidgetRows.compactMeta(row) else WidgetRows.wideMeta(row)
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = TextStyle(color = colors.textSecondary, fontSize = if (compact) 9.sp else 11.sp),
                        maxLines = 1,
                    )
                }
            }
            if (!compact && row.sectionLabel.isNotEmpty()) {
                Text(
                    text = row.sectionLabel,
                    style = TextStyle(color = colors.textSecondary, fontSize = 10.sp, textAlign = TextAlign.End),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun EmptyHint(colors: WidgetColors) {
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = WidgetRows.emptyLabel(),
            style = TextStyle(color = colors.textSecondary, fontSize = 12.sp),
            maxLines = 2,
        )
        Spacer(GlanceModifier.height(4.dp))
        Text(
            text = WidgetRows.emptySubLabel(),
            style = TextStyle(color = colors.textEnded, fontSize = 10.sp),
            maxLines = 2,
        )
    }
}


object ScheduleWidgets {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun refresh(context: Context) {
        val app = context.applicationContext
        scope.launch {
            runCatching {
                val widgets = listOf(ScheduleGlanceWidget(), ScheduleSingleGlanceWidget())
                val manager = GlanceAppWidgetManager(app)
                val ids = widgets.flatMap { manager.getGlanceIds(it::class.java) }
                if (ids.isEmpty()) {
                    AuthLog.record("Widget", "跳过刷新：桌面上没有已添加的小组件")
                    return@launch
                }
                widgets.forEach { it.updateAll(app) }
                AuthLog.record("Widget", "已刷新 ${ids.size} 个实例 $ids")
            }.onFailure { recordFailure("刷新", it) }
        }
    }
}
