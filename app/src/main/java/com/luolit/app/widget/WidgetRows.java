package com.luolit.app.widget;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 小组件列表里的一行一行数据：**今天全部课程 → 「明天」分隔行 → 明天全部课程**。
 *
 * 为什么是「今天 + 明天」而不是「点一下翻一天」：
 * 桌面小组件的触摸只有一种 —— 点击触发 PendingIntent，{@link android.widget.RemoteViews}
 * 拿不到手势事件（没有 onTouch、没有滑动回调），所以「左右滑动切换日期」在原生小组件里
 * 做不出来。把两天直接叠进一个可上下滚动的列表，用户不用点也不用滑，一屏之内看得完，
 * 课多了往下滚就行。
 *
 * 这里只做数据，不碰 RemoteViews，方便单测直接断言「今天几门、明天几门、顺序对不对」。
 */
final class WidgetRows {

    /** 一门课。 */
    static final int KIND_LESSON = 0;
    /** 「明天 11/14 周六」这种分隔行。 */
    static final int KIND_DAY = 1;
    /** 「今天没课」这种提示行。 */
    static final int KIND_HINT = 2;

    static final class Row {
        final int kind;
        final String title;
        final String detail;

        Row(int kind, String title, String detail) {
            this.kind = kind;
            this.title = title;
            this.detail = detail;
        }
    }

    private WidgetRows() {
    }

    static List<Row> build(Context context) {
        LocalDate today = LocalDate.now();
        LocalDate tomorrow = today.plusDays(1);

        List<Row> out = new ArrayList<>();

        List<JSONObject> todayLessons = lessonsOn(context, today);
        if (todayLessons.isEmpty()) {
            out.add(new Row(KIND_HINT, "今天没课", ""));
        } else {
            for (JSONObject lesson : todayLessons) out.add(lessonRow(lesson));
        }

        out.add(new Row(KIND_DAY, "明天 " + dateLabel(tomorrow) + " " + weekLabel(tomorrow), ""));
        List<JSONObject> tomorrowLessons = lessonsOn(context, tomorrow);
        if (tomorrowLessons.isEmpty()) {
            out.add(new Row(KIND_HINT, "明天没课", ""));
        } else {
            for (JSONObject lesson : tomorrowLessons) out.add(lessonRow(lesson));
        }
        return out;
    }

    /** 两天都没课 —— 这时小组件走「FREE」大字形态，整个列表藏起来。 */
    static boolean hasAnyLesson(Context context) {
        LocalDate today = LocalDate.now();
        return !lessonsOn(context, today).isEmpty() || !lessonsOn(context, today.plusDays(1)).isEmpty();
    }

    /** 11/13 */
    static String dateLabel(LocalDate day) {
        return day.getMonthValue() + "/" + day.getDayOfMonth();
    }

    /** 周五 */
    static String weekLabel(LocalDate day) {
        return "周" + "一二三四五六日".charAt(day.getDayOfWeek().getValue() - 1);
    }

    private static Row lessonRow(JSONObject lesson) {
        String course = lesson.optString("course", "课程");
        String start = lesson.optString("startTime", "");
        String end = lesson.optString("endTime", "");
        String place = lesson.optString("place", "");
        StringBuilder detail = new StringBuilder();
        if (!start.isEmpty() || !end.isEmpty()) detail.append(start).append('–').append(end);
        if (!place.isEmpty()) {
            // 用「·」而不是一长串空格：窄卡上这行必然要折行，有分隔符才看得出是两段信息
            if (detail.length() > 0) detail.append(" · ");
            detail.append(place);
        }
        return new Row(KIND_LESSON, course, detail.toString());
    }

    /**
     * 某天的全部课程，按开始时间排序。
     *
     * 遍历所有周而不是只查本周：周五晚上看「明天」已经落在下一周了，
     * 按 date 匹配就不用管它属于哪个 week 对象。
     */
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
            // 没有快照 / 文件损坏：当成没课，小组件显示 FREE，不崩
        }
        return out;
    }
}
