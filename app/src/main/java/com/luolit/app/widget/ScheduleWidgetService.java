package com.luolit.app.widget;

import com.luolit.app.R;
import com.luolit.app.MainActivity;

import android.content.Context;
import android.content.Intent;
import android.appwidget.AppWidgetManager;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.graphics.Color;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ScheduleWidgetService extends RemoteViewsService {
    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new DaysFactory(getApplicationContext(), intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID),
                intent.getBooleanExtra("wide", false));
    }

    private static final class DaysFactory implements RemoteViewsFactory {
        private final Context context;
        private final int widgetId;
        private final boolean wide;
        private int widthDp = 160;
        private int pageHeightDp = 300;
        private final List<LocalDate> days = new ArrayList<>();
        private JSONArray weeks = new JSONArray();

        DaysFactory(Context context, int widgetId, boolean wide) { this.context = context; this.widgetId = widgetId; this.wide = wide; }
        @Override public void onCreate() { }
        @Override public void onDestroy() { days.clear(); }
        @Override public int getCount() { return days.size(); }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return false; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public RemoteViews getLoadingView() { return null; }

        @Override public void onDataSetChanged() {
            days.clear();
            weeks = new JSONArray();
            Bundle options = AppWidgetManager.getInstance(context).getAppWidgetOptions(widgetId);
            widthDp = Math.max(120, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 160));
            // Portrait hosts report the current vertical extent as MAX_HEIGHT.
            pageHeightDp = Math.max(180, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 300)));
            try {
                String raw = WidgetSnapshot.read(context);
                if (raw.isEmpty()) return;
                JSONObject data = new JSONObject(raw);
                weeks = data.optJSONArray("weeks");
                if (weeks == null) weeks = new JSONArray();
                LocalDate today = LocalDate.now();
                LocalDate end = today;
                for (int i = 0; i < weeks.length(); i++) {
                    JSONObject week = weeks.optJSONObject(i);
                    if (week == null) continue;
                    LocalDate last = LocalDate.parse(week.getString("sunday"));
                    if (last.isAfter(end)) end = last;
                }
                while (!today.isAfter(end)) {
                    days.add(today);
                    today = today.plusDays(1);
                }
            } catch (Exception ignored) {
                days.clear();
            }
        }

        @Override public RemoteViews getViewAt(int position) {
            RemoteViews row = new RemoteViews(context.getPackageName(), wide
                    ? R.layout.schedule_widget_day_wide : R.layout.schedule_widget_day);
            row.setOnClickFillInIntent(R.id.day_root, new Intent());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                row.setViewLayoutWidth(R.id.day_root, widthDp, TypedValue.COMPLEX_UNIT_DIP);
                row.setViewLayoutHeight(R.id.day_root, pageHeightDp, TypedValue.COMPLEX_UNIT_DIP);
            }
            float scale = Math.max(0.85f, Math.min(1.3f, widthDp / 180f));
            row.setTextViewTextSize(R.id.day_title, TypedValue.COMPLEX_UNIT_SP, 28f * scale);
            row.setTextViewTextSize(R.id.day_info, TypedValue.COMPLEX_UNIT_SP, 11f * scale);
            row.setTextViewTextSize(R.id.day_subtitle, TypedValue.COMPLEX_UNIT_SP, 10f * scale);
            row.setTextViewTextSize(R.id.day_empty, TypedValue.COMPLEX_UNIT_SP, 12f * scale);
            if (position < 0 || position >= days.size()) return row;
            LocalDate day = days.get(position);
            String label = day.format(DateTimeFormatter.ofPattern("M/d", Locale.CHINA));
            SpannableString date = new SpannableString(label);
            date.setSpan(new ForegroundColorSpan(Color.rgb(242, 103, 99)), label.indexOf('/') + 1,
                    label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            row.setTextViewText(R.id.day_title, date);
            row.removeAllViews(R.id.day_lessons);
            int count = 0;
            int[] colors = {0xFFFFE6A4, 0xFFFFB9C2, 0xFFAAD8C8, 0xFFAFC9F5};
            for (int i = 0; i < weeks.length(); i++) {
                JSONObject week = weeks.optJSONObject(i);
                JSONArray lessons = week == null ? null : week.optJSONArray("lessons");
                if (lessons == null) continue;
                for (int j = 0; j < lessons.length(); j++) {
                    JSONObject lesson = lessons.optJSONObject(j);
                    if (lesson == null || !day.toString().equals(lesson.optString("date"))) continue;
                    RemoteViews item = new RemoteViews(context.getPackageName(), R.layout.schedule_widget_lesson);
                    item.setTextViewTextSize(R.id.lesson_name, TypedValue.COMPLEX_UNIT_SP, 12f * scale);
                    item.setTextViewTextSize(R.id.lesson_details, TypedValue.COMPLEX_UNIT_SP, 10f * scale);
                    item.setTextColor(R.id.lesson_dot, colors[count % colors.length]);
                    item.setTextViewText(R.id.lesson_name, lesson.optString("course", "课程"));
                    StringBuilder text = new StringBuilder(lesson.optString("startTime", ""));
                    String endTime = lesson.optString("endTime", "");
                    if (!endTime.isEmpty()) text.append("–").append(endTime);
                    String place = lesson.optString("place", "");
                    if (!place.isEmpty()) text.append('\n').append(place);
                    item.setTextViewText(R.id.lesson_details, text.toString());
                    row.addView(R.id.day_lessons, item);
                    count++;
                }
            }
            String weekday = day.format(DateTimeFormatter.ofPattern("EEEE", Locale.CHINA));
            long daysFromToday = ChronoUnit.DAYS.between(LocalDate.now(), day);
            row.setTextViewText(R.id.day_info, daysFromToday == 0 ? "今天" : daysFromToday + "天后");
            row.setTextViewText(R.id.day_subtitle, weekday + " · " + count + "节课");
            row.setViewVisibility(R.id.day_empty, count == 0 ? View.VISIBLE : View.GONE);
            return row;
        }
    }
}
