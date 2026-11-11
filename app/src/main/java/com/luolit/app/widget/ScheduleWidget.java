package com.luolit.app.widget;

import com.luolit.app.R;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.graphics.Typeface;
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
 * 交互：点整张卡片 = 循环切换本周 7 天（周一→周日→周一…），默认落在今天。
 *  - 今天显示「今日」胶囊；非今天不显示
 *  - 日期用 serif 大号艺术字
 *  - 课程用固定 6/7 行 TextView，只改文本与可见性，
 *    不用 removeAllViews/addView —— 桌面会缓存动态子视图，导致日期变了课程不动
 */
public class ScheduleWidget extends AppWidgetProvider {

    private static final String PREF = "widget_day";
    private static final String KEY_DATE = "date_";
    private static final String ACTION_NEXT = "com.luolit.app.widget.NEXT_DAY";

    /**
     * 本周 7 天（周一为起点）。
     *
     * 周一算法与主界面共用 {@link com.luolit.app.data.WeekAnchor#mondayOf}，
     * 但这里取的是自然周 —— 小组件按「点一下翻一天」浏览固定的一周，
     * 不像主界面那样周末自动跳到下周。
     */
    private static List<LocalDate> weekDays() {
        LocalDate monday = com.luolit.app.data.WeekAnchor.mondayOf(LocalDate.now());
        List<LocalDate> out = new ArrayList<>();
        for (int i = 0; i < 7; i++) out.add(monday.plusDays(i));
        return out;
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        onUpdate(context, manager, new int[]{id});
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            // 刷新时归位到今天
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit().remove(KEY_DATE + id).apply();
            manager.updateAppWidget(id, buildViews(context, id));
        }
    }

    static RemoteViews buildViews(Context context, int appWidgetId) {
        boolean wide = isWide(context, appWidgetId);
        RemoteViews views = new RemoteViews(context.getPackageName(),
                wide ? R.layout.schedule_widget_wide : R.layout.schedule_widget);

        List<LocalDate> days = weekDays();
        LocalDate today = LocalDate.now();
        String saved = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .getString(KEY_DATE + appWidgetId, "");
        LocalDate day = today;
        for (LocalDate d : days) {
            if (d.toString().equals(saved)) { day = d; break; }
        }
        boolean isToday = day.equals(today);

        // 艺术字日期：X/Y 周Z 形式（如 11/7 周六）
        String weekCn = "周" + "一二三四五六日".charAt(day.getDayOfWeek().getValue() - 1);
        views.setTextViewText(R.id.widget_date_big,
                day.getMonthValue() + "/" + day.getDayOfMonth() + "  " + weekCn);
        views.setViewVisibility(R.id.widget_today_badge, isToday ? View.VISIBLE : View.GONE);

        // 点整张卡片 = 切到下一天（循环本周 7 天）；不跳转 App
        Intent next = new Intent(context, ScheduleWidget.class);
        next.setAction(ACTION_NEXT);
        next.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        PendingIntent pi = PendingIntent.getBroadcast(context, appWidgetId, next,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_root_v2, pi);

        // 课程：固定行，只改文本/可见性
        int[] rowIds = wide
                ? new int[]{R.id.widget_lesson_0, R.id.widget_lesson_1, R.id.widget_lesson_2,
                           R.id.widget_lesson_3, R.id.widget_lesson_4, R.id.widget_lesson_5,
                           R.id.widget_lesson_6}
                : new int[]{R.id.widget_lesson_0, R.id.widget_lesson_1, R.id.widget_lesson_2,
                           R.id.widget_lesson_3, R.id.widget_lesson_4, R.id.widget_lesson_5};
        List<JSONObject> items = lessonsOn(context, day);
        int n = rowIds.length;
        for (int i = 0; i < n; i++) {
            if (i < items.size()) {
                JSONObject lesson = items.get(i);
                String course = lesson.optString("course", "课程");
                String time = lesson.optString("startTime", "") + "–" + lesson.optString("endTime", "");
                String place = lesson.optString("place", "");
                String detail = place.isEmpty() ? time : time + "   " + place;
                // 卡片内：课程名加粗，下一行时间·教室；不用黑圆点，靠卡片底托区分
                SpannableString sp = new SpannableString(course + "\n" + detail);
                sp.setSpan(new StyleSpan(Typeface.BOLD), 0, course.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                views.setTextViewText(rowIds[i], sp);
                views.setViewVisibility(rowIds[i], View.VISIBLE);
            } else if (i == items.size() && items.size() >= n) {
                views.setTextViewText(rowIds[i], "还有更多课程…");
                views.setViewVisibility(rowIds[i], View.VISIBLE);
            } else {
                views.setViewVisibility(rowIds[i], View.GONE);
            }
        }
        if (items.isEmpty()) {
            // 无课：大字 FREE 铺满整个组件做背景。
            // 用 setTextViewTextSize 直接给超大字号（XML 的 autoSize 在部分
            // 桌面的 RemoteViews 里不生效），四周溢出由卡片圆角自然裁掉。
            views.setViewVisibility(R.id.widget_free_bg, View.VISIBLE);
            views.setTextViewTextSize(R.id.widget_free_bg,
                    android.util.TypedValue.COMPLEX_UNIT_SP, wide ? 190f : 130f);
            views.setViewVisibility(R.id.widget_empty, View.GONE);
            for (int id2 : rowIds) views.setViewVisibility(id2, View.GONE);
        } else {
            views.setViewVisibility(R.id.widget_free_bg, View.GONE);
            views.setViewVisibility(R.id.widget_empty, View.GONE);
        }
        return views;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (ACTION_NEXT.equals(intent.getAction())) {
            int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
            List<LocalDate> days = weekDays();
            LocalDate today = LocalDate.now();
            String saved = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .getString(KEY_DATE + id, "");
            int idx = 0;
            for (int i = 0; i < days.size(); i++) {
                if (days.get(i).toString().equals(saved) || (saved.isEmpty() && days.get(i).equals(today))) {
                    idx = i; break;
                }
            }
            String nextDate = days.get((idx + 1) % days.size()).toString();
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit().putString(KEY_DATE + id, nextDate).apply();
            AppWidgetManager.getInstance(context).updateAppWidget(id, buildViews(context, id));
            return;
        }
        super.onReceive(context, intent);
    }

    private static int dotColor(int i) {
        int[] c = {0xFF3D9A6C, 0xFFD95C5C, 0xFF3E7FC1, 0xFFDD9528, 0xFF8E5BB8, 0xFF2B9AA0, 0xFF3D9A6C};
        return c[i % c.length];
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

    public static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, ScheduleWidget.class));
        if (ids.length > 0) new ScheduleWidget().onUpdate(context, manager, ids);
        int[] wideIds = manager.getAppWidgetIds(new ComponentName(context, WideScheduleWidget.class));
        if (wideIds.length > 0) new WideScheduleWidget().onUpdate(context, manager, wideIds);
    }
}
