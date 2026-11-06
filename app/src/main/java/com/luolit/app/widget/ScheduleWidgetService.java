package com.luolit.app.widget;

import com.luolit.app.R;

import android.content.Context;
import android.content.Intent;
import android.appwidget.AppWidgetManager;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 小组件列表适配器：一行 = 一天。
 *
 * 今天永远排第一行并带「今日」标记；其余为本周今天之后的几天。
 * 每行显示该天课程（最多 3 条），保证行高紧凑、列表可滚动。
 */
public class ScheduleWidgetService extends RemoteViewsService {
    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new DaysFactory(getApplicationContext(),
                intent.getBooleanExtra("wide", false));
    }

    private static final class DaysFactory implements RemoteViewsFactory {
        private final Context context;
        private final boolean wide;
        /** 今天 + 本周剩余的天，按日期升序。 */
        private final List<LocalDate> days = new ArrayList<>();
        private final List<List<JSONObject>> lessonsPerDay = new ArrayList<>();

        DaysFactory(Context context, boolean wide) {
            this.context = context;
            this.wide = wide;
        }

        @Override public void onCreate() { }
        @Override public void onDestroy() { days.clear(); lessonsPerDay.clear(); }
        @Override public int getCount() { return days.size(); }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return false; }
        @Override public int getViewTypeCount() { return 1; }

        /** 返回 null 会让部分桌面（如小米 HyperOS）的集合加载直接 NPE。 */
        @Override public RemoteViews getLoadingView() {
            return new RemoteViews(context.getPackageName(),
                    wide ? R.layout.schedule_widget_day_wide : R.layout.schedule_widget_day);
        }

        @Override public void onDataSetChanged() {
            days.clear();
            lessonsPerDay.clear();
            LocalDate today = LocalDate.now();
            // 本周范围：周一 ~ 周日（含今天之前的部分，但只显示今天及以后）
            LocalDate monday = today.minusDays((long) (today.getDayOfWeek().getValue() - 1));
            LocalDate sunday = monday.plusDays(6);
            Map<String, List<JSONObject>> byDate = new java.util.HashMap<>();
            try {
                JSONObject data = new JSONObject(WidgetSnapshot.read(context));
                JSONArray weeks = data.optJSONArray("weeks");
                if (weeks != null) {
                    for (int i = 0; i < weeks.length(); i++) {
                        JSONObject week = weeks.optJSONObject(i);
                        JSONArray lessons = week == null ? null : week.optJSONArray("lessons");
                        if (lessons == null) continue;
                        for (int j = 0; j < lessons.length(); j++) {
                            JSONObject lesson = lessons.optJSONObject(j);
                            if (lesson == null) continue;
                            String date = lesson.optString("date");
                            List<JSONObject> list = byDate.get(date);
                            if (list == null) { list = new ArrayList<>(); byDate.put(date, list); }
                            list.add(lesson);
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            for (LocalDate d = today; !d.isAfter(sunday); d = d.plusDays(1)) {
                List<JSONObject> items = byDate.getOrDefault(d.toString(), new ArrayList<>());
                items.sort((a, b) -> a.optString("startTime").compareTo(b.optString("startTime")));
                days.add(d);
                lessonsPerDay.add(items);
            }
        }

        @Override public RemoteViews getViewAt(int position) {
            RemoteViews row = new RemoteViews(context.getPackageName(),
                    wide ? R.layout.schedule_widget_day_wide : R.layout.schedule_widget_day);
            if (position < 0 || position >= days.size()) return row;

            LocalDate day = days.get(position);
            List<JSONObject> lessons = lessonsPerDay.get(position);
            boolean isToday = day.equals(LocalDate.now());

            // 日期 + 星期
            String dateLabel = day.getMonthValue() + "月" + day.getDayOfMonth() + "日";
            row.setTextViewText(R.id.day_date, dateLabel);
            String weekday = day.format(DateTimeFormatter.ofPattern("EEEE", Locale.CHINA));
            row.setTextViewText(R.id.day_weekday, isToday ? "今日 · " + weekday : weekday);

            // 「今日」标记：今天显示，其余天隐藏
            row.setViewVisibility(R.id.day_today_badge, isToday ? View.VISIBLE : View.GONE);

            // 课程列表（每行布局里是内嵌 LinearLayout）
            row.removeAllViews(R.id.day_lessons);
            int[] dotColors = {0xFF3D9A6C, 0xFFD95C5C, 0xFF3E7FC1, 0xFFDD9528, 0xFF8E5BB8, 0xFF2B9AA0};
            int shown = Math.min(lessons.size(), wide ? 5 : 3);
            for (int i = 0; i < shown; i++) {
                JSONObject lesson = lessons.get(i);
                RemoteViews item = new RemoteViews(context.getPackageName(), R.layout.schedule_widget_lesson);
                item.setTextViewText(R.id.lesson_name, lesson.optString("course", "课程"));
                String time = lesson.optString("startTime", "") + "–" + lesson.optString("endTime", "");
                String place = lesson.optString("place", "");
                String details = place.isEmpty() ? time : time + " · " + place;
                item.setTextViewText(R.id.lesson_details, details);
                item.setTextColor(R.id.lesson_dot, dotColors[position % dotColors.length]);
                row.addView(R.id.day_lessons, item);
            }
            if (lessons.size() > shown) {
                RemoteViews more = new RemoteViews(context.getPackageName(), R.layout.schedule_widget_lesson);
                more.setTextViewText(R.id.lesson_name, "还有 " + (lessons.size() - shown) + " 节课");
                more.setTextViewText(R.id.lesson_details, "");
                more.setTextColor(R.id.lesson_dot, Color.TRANSPARENT);
                row.addView(R.id.day_lessons, more);
            }
            if (lessons.isEmpty()) {
                RemoteViews empty = new RemoteViews(context.getPackageName(), R.layout.schedule_widget_lesson);
                empty.setTextViewText(R.id.lesson_name, "没有课");
                empty.setTextViewText(R.id.lesson_details, "");
                empty.setTextColor(R.id.lesson_dot, Color.TRANSPARENT);
                row.addView(R.id.day_lessons, empty);
            }
            return row;
        }
    }
}
