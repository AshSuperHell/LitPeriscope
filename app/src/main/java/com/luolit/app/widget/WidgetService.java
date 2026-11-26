package com.luolit.app.widget;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import androidx.core.content.ContextCompat;

import com.luolit.app.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 小组件课程列表的数据源（RemoteViewsService）。
 *
 * 根据 wide 标志分别使用「2×3 紧凑两行模板」与「4×3 时间轴卡片模板」，
 * 并按课程实时状态（进行中 / 待上 / 已结束）渲染三态卡片与 6 色课程竖条。
 */
public class WidgetService extends RemoteViewsService {

    static final String EXTRA_ID = "widget_id";
    static final String EXTRA_WIDE = "widget_wide";

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new RowsFactory(
                getApplicationContext(),
                intent.getIntExtra(EXTRA_ID, -1),
                intent.getIntExtra(EXTRA_WIDE, 0) == 1
        );
    }

    private static final class RowsFactory implements RemoteViewsFactory {

        private final Context context;
        private final int appWidgetId;
        private final boolean wide;
        private List<WidgetRows.Row> rows = new ArrayList<>();

        RowsFactory(Context context, int appWidgetId, boolean wide) {
            this.context = context;
            this.appWidgetId = appWidgetId;
            this.wide = wide;
        }

        @Override
        public void onCreate() {
        }

        @Override
        public void onDataSetChanged() {
            int offset = appWidgetId < 0 ? WidgetRows.TODAY : ScheduleWidget.dayOffset(context, appWidgetId);
            rows = WidgetRows.build(context, offset);
        }

        @Override
        public void onDestroy() {
            rows = new ArrayList<>();
        }

        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public RemoteViews getViewAt(int position) {
            if (position < 0 || position >= rows.size()) return null;
            WidgetRows.Row row = rows.get(position);

            RemoteViews views = new RemoteViews(
                    context.getPackageName(),
                    wide ? R.layout.schedule_widget_lesson_wide : R.layout.schedule_widget_lesson_compact
            );

            // 三态卡片背景 & 文字对比度
            int cardBg;
            int titleColor;
            int subColor;
            if (row.state == WidgetRows.LessonState.ONGOING) {
                cardBg = R.drawable.widget_lesson_card_ongoing;
                titleColor = ContextCompat.getColor(context, R.color.widget_text_ongoing);
                subColor = titleColor;
            } else if (row.state == WidgetRows.LessonState.ENDED) {
                cardBg = R.drawable.widget_lesson_card_ended;
                titleColor = ContextCompat.getColor(context, R.color.widget_text_ended);
                subColor = titleColor;
            } else {
                cardBg = R.drawable.widget_lesson_card;
                titleColor = ContextCompat.getColor(context, R.color.widget_text_primary);
                subColor = ContextCompat.getColor(context, R.color.widget_text_secondary);
            }

            views.setInt(R.id.widget_lesson_root, "setBackgroundResource", cardBg);
            views.setInt(R.id.widget_lesson_bar, "setBackgroundResource", toneDrawable(row.toneIndex));

            views.setTextViewText(R.id.widget_lesson_name, row.title);
            views.setTextColor(R.id.widget_lesson_name, titleColor);

            // 状态胶囊：进行中 / 下一节，其余隐藏保持界面干净
            if (row.state == WidgetRows.LessonState.ONGOING) {
                views.setViewVisibility(R.id.widget_lesson_badge, View.VISIBLE);
                views.setTextViewText(R.id.widget_lesson_badge, "上课中");
                views.setInt(R.id.widget_lesson_badge, "setBackgroundResource", R.drawable.widget_badge_ongoing);
                views.setTextColor(R.id.widget_lesson_badge, ContextCompat.getColor(context, R.color.widget_pill_today_fg));
            } else if (row.isNext) {
                views.setViewVisibility(R.id.widget_lesson_badge, View.VISIBLE);
                views.setTextViewText(R.id.widget_lesson_badge, "下一节");
                views.setInt(R.id.widget_lesson_badge, "setBackgroundResource", R.drawable.widget_badge_next);
                views.setTextColor(R.id.widget_lesson_badge, ContextCompat.getColor(context, R.color.widget_pill_tomorrow_fg));
            } else {
                views.setViewVisibility(R.id.widget_lesson_badge, View.GONE);
            }

            if (wide) {
                views.setTextViewText(R.id.widget_lesson_start, row.startTime);
                views.setTextColor(R.id.widget_lesson_start, titleColor);
                views.setViewVisibility(R.id.widget_lesson_start, row.startTime.isEmpty() ? View.GONE : View.VISIBLE);

                views.setTextViewText(R.id.widget_lesson_end, row.endTime);
                views.setTextColor(R.id.widget_lesson_end, subColor);
                views.setViewVisibility(R.id.widget_lesson_end, row.endTime.isEmpty() ? View.GONE : View.VISIBLE);

                String meta = WidgetRows.wideMeta(row);
                views.setTextViewText(R.id.widget_lesson_meta, meta);
                views.setTextColor(R.id.widget_lesson_meta, subColor);
                views.setViewVisibility(R.id.widget_lesson_meta, meta.isEmpty() ? View.GONE : View.VISIBLE);
            } else {
                String meta = WidgetRows.compactMeta(row);
                views.setTextViewText(R.id.widget_lesson_meta, meta);
                views.setTextColor(R.id.widget_lesson_meta, subColor);
                views.setViewVisibility(R.id.widget_lesson_meta, meta.isEmpty() ? View.GONE : View.VISIBLE);
            }

            // 点具体课程行 → 打开 App 课表页（真正的 PendingIntent 在列表模板里）
            views.setOnClickFillInIntent(R.id.widget_lesson_root, new Intent());
            return views;
        }

        @Override
        public RemoteViews getLoadingView() {
            return null;
        }

        @Override
        public int getViewTypeCount() {
            return 1;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return false;
        }

        private static int toneDrawable(int toneIndex) {
            return switch (toneIndex) {
                case 2 -> R.drawable.widget_tone_2;
                case 3 -> R.drawable.widget_tone_3;
                case 4 -> R.drawable.widget_tone_4;
                case 5 -> R.drawable.widget_tone_5;
                case 6 -> R.drawable.widget_tone_6;
                default -> R.drawable.widget_tone_1;
            };
        }
    }
}
