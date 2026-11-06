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
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 桌面课表小组件（2×3 / 4×3）。
 *
 * 显示某一天的课程，默认今天：
 *  - 整卡左右滑动（点卡片左半 / 右半）切换前一天 / 后一天
 *  - 点头部回到今天
 *  - 选中天存在 prefs（每个实例独立），跨天自动归位到今天
 *
 * 实现：普通 LinearLayout 的 RemoteViews。滑动手势用「左右两个透明点击区」
 * 的经典方案——这是 RemoteViews 里唯一可靠且全桌面兼容的滑动近似，
 * 不用 StackView / RemoteCompose（渲染在不同桌面上表现不可控）。
 */
public class ScheduleWidget extends AppWidgetProvider {

    /** 一次最多能看多远：前后各 7 天。 */
    private static final int WINDOW_DAYS = 7;

    static final String ACTION_SHIFT = "com.luolit.app.widget.SHIFT_DAY";

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        onUpdate(context, manager, new int[]{id});
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            manager.updateAppWidget(id, buildViews(context, id));
        }
    }

    static RemoteViews buildViews(Context context, int appWidgetId) {
        boolean wide = isWide(context, appWidgetId);
        RemoteViews views = new RemoteViews(context.getPackageName(),
                wide ? R.layout.schedule_widget_wide : R.layout.schedule_widget);

        int offset = readOffset(context, appWidgetId);
        LocalDate today = LocalDate.now();
        LocalDate day = today.plusDays(offset);

        // 头部：日期 + 星期 +（今天时显示「今日」）
        String dateLabel = day.getMonthValue() + "月" + day.getDayOfMonth() + "日";
        String weekday = day.format(DateTimeFormatter.ofPattern("EEEE", Locale.CHINA));
        views.setTextViewText(R.id.widget_date,
                dateLabel + "  " + weekday + (offset == 0 ? " · 今日" : ""));

        // 左右滑动：点左半屏 = 前一天，点右半屏 = 后一天。
        // 广播带 offset 增量，onReceive 里累加并重绘。
        views.setOnClickPendingIntent(R.id.swipe_prev,
                shiftPendingIntent(context, appWidgetId, -1));
        views.setOnClickPendingIntent(R.id.swipe_next,
                shiftPendingIntent(context, appWidgetId, +1));

        // 课程列表
        views.removeAllViews(R.id.widget_lessons);
        List<JSONObject> items = lessonsOn(context, day);
        if (items.isEmpty()) {
            views.setViewVisibility(R.id.widget_empty, View.VISIBLE);
            views.setTextViewText(R.id.widget_empty,
                    offset == 0 ? "今天没有课" : "这天没有课");
            return views;
        }
        views.setViewVisibility(R.id.widget_empty, View.GONE);
        int[] dotColors = {0xFF3D9A6C, 0xFFD95C5C, 0xFF3E7FC1, 0xFFDD9528, 0xFF8E5BB8, 0xFF2B9AA0};
        int shown = Math.min(items.size(), wide ? 7 : 5);
        for (int i = 0; i < shown; i++) {
            JSONObject lesson = items.get(i);
            RemoteViews item = new RemoteViews(context.getPackageName(), R.layout.schedule_widget_lesson);
            item.setTextViewText(R.id.lesson_name, lesson.optString("course", "课程"));
            String time = lesson.optString("startTime", "") + "–" + lesson.optString("endTime", "");
            String place = lesson.optString("place", "");
            String details = place.isEmpty() ? time : time + " · " + place;
            item.setTextViewText(R.id.lesson_details, details);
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

    /** 广播：携带要叠加的 offset 增量与目标 widget id。 */
    private static PendingIntent shiftPendingIntent(Context context, int appWidgetId, int delta) {
        Intent intent = new Intent(context, ScheduleWidget.class);
        intent.setAction(ACTION_SHIFT);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        intent.putExtra("delta", delta);
        int requestCode = appWidgetId * 10 + (delta > 0 ? 1 : 2);
        return PendingIntent.getBroadcast(context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (ACTION_SHIFT.equals(intent.getAction())) {
            int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
            int delta = intent.getIntExtra("delta", 0);
            int offset = readOffset(context, id) + delta;
            offset = Math.max(-WINDOW_DAYS, Math.min(WINDOW_DAYS, offset));
            writeOffset(context, id, offset);
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            manager.updateAppWidget(id, buildViews(context, id));
            return;
        }
        super.onReceive(context, intent);
    }

    /** 读取某实例当前偏移；跨天自动归位到今天。 */
    private static int readOffset(Context context, int appWidgetId) {
        android.content.SharedPreferences prefs =
                context.getSharedPreferences("widget_offset", Context.MODE_PRIVATE);
        String key = "offset_" + appWidgetId;
        int offset = prefs.getInt(key, 0);
        long savedDay = prefs.getLong("day_" + appWidgetId, 0L);
        long todayEpoch = LocalDate.now().toEpochDay();
        if (savedDay != todayEpoch) {
            prefs.edit().putInt(key, 0).putLong("day_" + appWidgetId, todayEpoch).apply();
            return 0;
        }
        return offset;
    }

    private static void writeOffset(Context context, int appWidgetId, int offset) {
        context.getSharedPreferences("widget_offset", Context.MODE_PRIVATE)
                .edit()
                .putInt("offset_" + appWidgetId, offset)
                .putLong("day_" + appWidgetId, LocalDate.now().toEpochDay())
                .apply();
    }

    private static boolean isWide(Context context, int appWidgetId) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] wideIds = manager.getAppWidgetIds(new ComponentName(context, WideScheduleWidget.class));
        for (int id : wideIds) if (id == appWidgetId) return true;
        return false;
    }

    private static List<JSONObject> lessonsOn(Context context, LocalDate day) {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONObject data = new JSONObject(WidgetSnapshot.read(context));
            JSONArray weeks = data.optJSONArray("weeks");
            if (weeks == null) return out;
            String target = day.toString();
            for (int i = 0; i < weeks.length(); i++) {
                JSONObject week = weeks.optJSONObject(i);
                JSONArray lessons = week == null ? null : week.optJSONArray("lessons");
                if (lessons == null) continue;
                for (int j = 0; j < lessons.length(); j++) {
                    JSONObject lesson = lessons.optJSONObject(j);
                    if (lesson != null && target.equals(lesson.optString("date"))) {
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
