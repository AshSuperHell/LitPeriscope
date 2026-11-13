package com.luolit.app.widget;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 小组件一屏只显示**一天**的课程，点头部那颗胶囊在「今天 / 明天」之间切换
 * （选择按实例存在 SharedPreferences，见 {@link ScheduleWidget#dayOffset}）。
 *
 * 为什么是「点胶囊」而不是「左右滑」：桌面小组件的视图是
 * {@link android.widget.RemoteViews}，由桌面进程代理渲染，App 拿不到任何手势事件
 * （没有 onTouch、没有 onFling），能绑的只有点击 PendingIntent。水平翻页在原生
 * AppWidget 里没有可行实现，所以切换动作交给一次点击。
 *
 * 只留今天 / 明天两天：课表在桌面上的用途就是「今天上什么、明天带什么书」，
 * 再远的日子看 App 更合适，也省得翻出一堆没课的空页。
 */
final class WidgetRows {

    /** 0 = 今天，1 = 明天。 */
    static final int TODAY = 0;
    static final int TOMORROW = 1;

    static final class Row {
        final String title;
        final String time;
        final String place;

        Row(String title, String time, String place) {
            this.title = title;
            this.time = time;
            this.place = place;
        }
    }

    private WidgetRows() {
    }

    /** 偏移 → 具体日期。永远相对「今天」算，所以过了零点自动跟着走。 */
    static LocalDate dayOf(int offset) {
        return LocalDate.now().plusDays(clampOffset(offset));
    }

    /** 只有两天，越界的偏移一律夹回去（点坏了也不会翻到空页）。 */
    static int clampOffset(int offset) {
        return offset <= TODAY ? TODAY : TOMORROW;
    }

    /** 点一下之后该去哪天。 */
    static int nextOffset(int offset) {
        return clampOffset(offset) == TODAY ? TOMORROW : TODAY;
    }

    /**
     * 胶囊文案：写的是**当前这张卡在显示哪天**。
     *
     * 上一版写的是「点了会去哪天」——于是明明摆着 11/14 周六的课，右上角却写着「今日」，
     * 用户只会觉得「今天和明天都搞不清楚」。角标是给当前内容做注脚的，就该和日期一致：
     * 显示 11/13 → 今日，显示 11/14 → 明日。
     */
    static String switchLabel(int offset) {
        return clampOffset(offset) == TODAY ? "今日" : "明日";
    }

    /** 那天没课时列表区顶上的一句话。 */
    static String emptyLabel(int offset) {
        return clampOffset(offset) == TODAY ? "今天没课" : "明天没课";
    }

    /** 那一天的全部课程，按开始时间排序。没课就是空列表（界面转成「今天没课」）。 */
    static List<Row> build(Context context, int offset) {
        List<Row> out = new ArrayList<>();
        for (JSONObject lesson : lessonsOn(context, dayOf(offset))) out.add(lessonRow(lesson));
        return out;
    }

    static boolean hasLesson(Context context, int offset) {
        return !lessonsOn(context, dayOf(offset)).isEmpty();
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

        String time;
        if (start.isEmpty() && end.isEmpty()) time = "";
        else if (end.isEmpty()) time = start;
        else time = start + "–" + end;

        return new Row(course, time, place);
    }

    /**
     * 某天的全部课程，按开始时间排序。
     *
     * 遍历所有周而不是只查当前周：周五晚上看「明天」已经落在下一周了，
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
