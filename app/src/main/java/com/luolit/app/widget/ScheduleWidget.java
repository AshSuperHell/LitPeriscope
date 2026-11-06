package com.luolit.app.widget;

import com.luolit.app.R;
import com.luolit.app.MainActivity;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.view.View;
import android.os.Bundle;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 桌面课表小组件（2×3）。
 *
 * 设计原则：怎么简单怎么做。
 *  - 普通 LinearLayout 的 RemoteViews，不用 StackView / RemoteCompose 文档
 *    （StackView 会把每天卡片叠成一摞，视觉上像废纸堆叠，且渲染 RemoteCompose
 *    文档在不同桌面上的表现不可控）
 *  - 白色背景，文字用系统标准色（@android:color/...），自动兼容深浅模式
 *  - 只显示「今天」的课程列表，最多 6 条，简单清晰
 */
public class ScheduleWidget extends AppWidgetProvider {
    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        onUpdate(context, manager, new int[]{id});
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            manager.updateAppWidget(id, buildViews(context));
        }
    }

    /** 组装小组件视图：头部（日期/星期）+ 今日课程列表。 */
    static RemoteViews buildViews(Context context) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.schedule_widget);

        LocalDate today = LocalDate.now();
        String dateLabel = today.getMonthValue() + "月" + today.getDayOfMonth() + "日";
        String weekday = today.format(DateTimeFormatter.ofPattern("EEEE", Locale.CHINA));
        views.setTextViewText(R.id.widget_date, dateLabel);
        views.setTextViewText(R.id.widget_weekday, weekday);

        // 点击整个小组件打开应用
        Intent open = new Intent(context, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_root, pending);

        // 填充今日课程，最多 6 条
        views.removeAllViews(R.id.widget_lessons);
        List<JSONObject> items = todayLessons(context);
        if (items.isEmpty()) {
            views.setViewVisibility(R.id.widget_empty, View.VISIBLE);
            views.setTextViewText(R.id.widget_empty, "今天没有课");
            return views;
        }
        views.setViewVisibility(R.id.widget_empty, View.GONE);
        int[] dotColors = {0xFF4CAF7D, 0xFFE57373, 0xFF64B5F6, 0xFFFFB74D, 0xFFBA68C8, 0xFF4DD0E1};
        int shown = Math.min(items.size(), 6);
        for (int i = 0; i < shown; i++) {
            JSONObject lesson = items.get(i);
            RemoteViews item = new RemoteViews(context.getPackageName(), R.layout.schedule_widget_lesson);
            item.setTextViewText(R.id.lesson_name, lesson.optString("course", "课程"));
            String time = lesson.optString("startTime", "") + "–" + lesson.optString("endTime", "");
            String place = lesson.optString("place", "");
            String details = place.isEmpty() ? time : time + " · " + place;
            item.setTextViewText(R.id.lesson_details, details);
            // 圆点颜色：浅色底上用较深的颜色保证可见
            item.setTextColor(R.id.lesson_dot, ensureReadable(dotColors[i % dotColors.length]));
            views.addView(R.id.widget_lessons, item);
        }
        if (items.size() > shown) {
            RemoteViews more = new RemoteViews(context.getPackageName(), R.layout.schedule_widget_lesson);
            more.setTextViewText(R.id.lesson_name, "还有 " + (items.size() - shown) + " 节课");
            more.setTextViewText(R.id.lesson_details, "");
            more.setTextColor(R.id.lesson_dot, Color.TRANSPARENT);
            views.addView(R.id.widget_lessons, more);
        }
        return views;
    }

    private static List<JSONObject> todayLessons(Context context) {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONObject data = new JSONObject(WidgetSnapshot.read(context));
            JSONArray weeks = data.optJSONArray("weeks");
            if (weeks == null) return out;
            String today = LocalDate.now().toString();
            for (int i = 0; i < weeks.length(); i++) {
                JSONObject week = weeks.optJSONObject(i);
                JSONArray lessons = week == null ? null : week.optJSONArray("lessons");
                if (lessons == null) continue;
                for (int j = 0; j < lessons.length(); j++) {
                    JSONObject lesson = lessons.optJSONObject(j);
                    if (lesson != null && today.equals(lesson.optString("date"))) {
                        out.add(lesson);
                    }
                }
            }
            out.sort((a, b) -> a.optString("startTime").compareTo(b.optString("startTime")));
        } catch (Exception ignored) {
        }
        return out;
    }

    /** 深色色值直接用；过浅的色值压深，保证在白底上可读。 */
    private static int ensureReadable(int color) {
        int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        double luminance = 0.299 * r + 0.587 * g + 0.114 * b;
        if (luminance > 160) {
            r = (int) (r * 0.55); g = (int) (g * 0.55); b = (int) (b * 0.55);
            return 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        return color;
    }

    public static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, ScheduleWidget.class));
        if (ids.length > 0) new ScheduleWidget().onUpdate(context, manager, ids);
        int[] wideIds = manager.getAppWidgetIds(new ComponentName(context, WideScheduleWidget.class));
        if (wideIds.length > 0) new WideScheduleWidget().onUpdate(context, manager, wideIds);
    }
}
