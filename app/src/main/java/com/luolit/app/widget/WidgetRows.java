package com.luolit.app.widget;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 小组件一屏只显示「今天 / 明天」一天的课程。
 *
 * 相比旧版只列课名/时间/地点，这一版补齐：
 * 1. 每节课的实时状态（进行中 / 待上 / 已结束），并在今日视图下将未结束课程智能置顶；
 * 2. 与 Web 端 format.js 完全同源的 courseTone 6 色哈希，保持 App 与桌面课程颜色一致；
 * 3. 周次与当日剩余节数统计（Week/DaySummary），支撑头部上下文与空态明日预告。
 */
final class WidgetRows {

    /** 0 = 今天，1 = 明天。 */
    static final int TODAY = 0;
    static final int TOMORROW = 1;

    enum LessonState {
        ONGOING,
        UPCOMING,
        ENDED
    }

    static final class Row {
        final String title;
        final String time;
        final String startTime;
        final String endTime;
        final String place;
        final String sectionLabel;
        final int toneIndex;
        final LessonState state;
        final boolean isNext;

        Row(
                String title,
                String time,
                String startTime,
                String endTime,
                String place,
                String sectionLabel,
                int toneIndex,
                LessonState state,
                boolean isNext
        ) {
            this.title = title;
            this.time = time;
            this.startTime = startTime;
            this.endTime = endTime;
            this.place = place;
            this.sectionLabel = sectionLabel;
            this.toneIndex = toneIndex;
            this.state = state;
            this.isNext = isNext;
        }
    }

    static final class DaySummary {
        final int weekNo;
        final int totalCount;
        final int remainingCount;
        final int tomorrowCount;
        final String tomorrowFirstStart;

        DaySummary(
                int weekNo,
                int totalCount,
                int remainingCount,
                int tomorrowCount,
                String tomorrowFirstStart
        ) {
            this.weekNo = weekNo;
            this.totalCount = totalCount;
            this.remainingCount = remainingCount;
            this.tomorrowCount = tomorrowCount;
            this.tomorrowFirstStart = tomorrowFirstStart;
        }
    }

    private WidgetRows() {
    }

    /** 偏移 → 具体日期。永远相对「今天」算，过了零点自动跟着走。 */
    static LocalDate dayOf(int offset) {
        return LocalDate.now().plusDays(clampOffset(offset));
    }

    /** 只有两天，越界的偏移一律夹回去。 */
    static int clampOffset(int offset) {
        return offset <= TODAY ? TODAY : TOMORROW;
    }

    /** 点一下胶囊/空白后切换到另一天。 */
    static int nextOffset(int offset) {
        return clampOffset(offset) == TODAY ? TOMORROW : TODAY;
    }

    /** 胶囊文案：标明当前正在展示哪一天 + 切换符号。 */
    static String switchLabel(int offset) {
        return clampOffset(offset) == TODAY ? "今日 ⇄" : "明日 ⇄";
    }

    /** 那天没课时的主文案。 */
    static String emptyLabel(int offset) {
        return clampOffset(offset) == TODAY ? "今天没有课，好好休息吧" : "明天没有课，好好休息吧";
    }

    /** 那天没课时的副文案（预告明日首节或提示切回）。 */
    static String emptySubLabel(DaySummary summary, int offset) {
        if (clampOffset(offset) == TODAY) {
            if (summary.tomorrowCount > 0) {
                if (!summary.tomorrowFirstStart.isEmpty()) {
                    return "明日 " + summary.tomorrowCount + " 节课（" + summary.tomorrowFirstStart + " 首节）· 点空白切换";
                }
                return "明日还有 " + summary.tomorrowCount + " 节课 · 点空白切换";
            }
            return "点右上角或空白区可看明日";
        }
        return "点右上角或空白区切回今日";
    }

    /** 头部第二行：周次 + 今日剩余/总课量。 */
    static String subtitleLabel(DaySummary summary, int offset) {
        String prefix = summary.weekNo > 0 ? "第" + summary.weekNo + "周 · " : "";
        if (clampOffset(offset) == TODAY) {
            if (summary.totalCount == 0) {
                return prefix + "今日无课";
            }
            if (summary.remainingCount == 0) {
                return prefix + "今日 " + summary.totalCount + " 节已结束";
            }
            if (summary.remainingCount < summary.totalCount) {
                return prefix + "剩 " + summary.remainingCount + " 节 / 共 " + summary.totalCount + " 节";
            }
            return prefix + "共 " + summary.totalCount + " 节";
        }
        if (summary.totalCount == 0) {
            return prefix + "明日无课";
        }
        return prefix + "共 " + summary.totalCount + " 节";
    }

    /** 4×3 双栏卡片列头副标题（精简表达，适配半宽列）。 */
    static String dualColumnSubtitle(DaySummary summary, int offset) {
        String prefix = summary.weekNo > 0 ? "第" + summary.weekNo + "周 · " : "";
        if (clampOffset(offset) == TODAY) {
            if (summary.totalCount == 0) {
                return prefix + "今日无课";
            }
            if (summary.remainingCount == 0) {
                return prefix + "今日 " + summary.totalCount + " 节已结束";
            }
            if (summary.remainingCount < summary.totalCount) {
                return prefix + "剩 " + summary.remainingCount + "/" + summary.totalCount + " 节";
            }
            return prefix + "共 " + summary.totalCount + " 节";
        }
        if (summary.totalCount == 0) {
            return prefix + "明日无课";
        }
        return prefix + "共 " + summary.totalCount + " 节";
    }

    private static final String[] CAMPUS_SUFFIXES = {"校区本部", "校区", "教学区", "本部"};

    /** 去掉地点里的校区前缀（如「开元校区 XD415」→「XD415」）；仅校区无教室时保留原串。 */
    static String stripCampus(String place) {
        if (place == null) return "";
        String trimmed = place.trim();
        if (trimmed.isEmpty()) return "";
        for (String suffix : CAMPUS_SUFFIXES) {
            int idx = trimmed.indexOf(suffix);
            if (idx >= 0) {
                String rest = trimmed.substring(idx + suffix.length());
                int start = 0;
                while (start < rest.length()) {
                    char ch = rest.charAt(start);
                    if (ch == ' ' || ch == '\t' || ch == '-' || ch == '·' || ch == '—' || ch == '/' || ch == ':' || ch == '：') {
                        start++;
                    } else {
                        break;
                    }
                }
                String clean = rest.substring(start).trim();
                return clean.isEmpty() ? trimmed : clean;
            }
        }
        return trimmed;
    }

    static String compactMeta(Row row) {
        if (row.time.isEmpty()) return row.place;
        if (row.place.isEmpty()) return row.time;
        return row.time + " · " + row.place;
    }

    static String wideMeta(Row row) {
        if (row.place.isEmpty()) return row.sectionLabel;
        if (row.sectionLabel.isEmpty()) return row.place;
        return row.place + " · " + row.sectionLabel;
    }

    static List<Row> build(Context context, int offset) {
        return build(context, offset, LocalTime.now());
    }

    /** 指定时刻构建列表，方便单测固定时间验证进行中/已结束/置顶排序。 */
    static List<Row> build(Context context, int offset, LocalTime now) {
        int clamped = clampOffset(offset);
        boolean isToday = clamped == TODAY;
        List<JSONObject> lessons = lessonsOn(context, dayOf(clamped));
        return buildRowsFromLessons(lessons, isToday, now);
    }

    static DaySummary summarize(Context context, int offset) {
        return summarize(context, offset, LocalTime.now());
    }

    static DaySummary summarize(Context context, int offset, LocalTime now) {
        int clamped = clampOffset(offset);
        boolean isToday = clamped == TODAY;
        LocalDate targetDay = dayOf(clamped);
        JSONObject data = readData(context);

        int weekNo = findWeekNo(data, targetDay);
        List<Row> rows = buildRowsFromLessons(lessonsFromData(data, targetDay), isToday, now);

        int remaining = 0;
        for (Row row : rows) {
            if (row.state != LessonState.ENDED) {
                remaining++;
            }
        }

        int tomorrowCount = 0;
        String tomorrowFirst = "";
        if (isToday) {
            List<JSONObject> tomorrowLessons = lessonsFromData(data, dayOf(TOMORROW));
            tomorrowCount = tomorrowLessons.size();
            if (!tomorrowLessons.isEmpty()) {
                tomorrowFirst = tomorrowLessons.get(0).optString("startTime", "");
            }
        }

        return new DaySummary(weekNo, rows.size(), remaining, tomorrowCount, tomorrowFirst);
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

    /** 与 web/src/lib/format.js#courseTone 完全同源的 6 色哈希。 */
    static int courseTone(String name) {
        if (name == null || name.isEmpty()) return 1;
        int hash = 0;
        for (int i = 0; i < name.length(); ) {
            int cp = name.codePointAt(i);
            hash = (hash * 31 + cp) % 1000;
            i += Character.charCount(cp);
        }
        return (hash % 6) + 1;
    }

    private static List<Row> buildRowsFromLessons(List<JSONObject> lessons, boolean isToday, LocalTime now) {
        List<Row> active = new ArrayList<>();
        List<Row> ended = new ArrayList<>();
        boolean nextAssigned = false;

        for (JSONObject lesson : lessons) {
            String course = lesson.optString("course", "课程");
            String start = lesson.optString("startTime", "");
            String end = lesson.optString("endTime", "");
            String place = stripCampus(lesson.optString("place", ""));
            String sectionLabel = buildSectionLabel(lesson);
            int tone = courseTone(course);

            String time;
            if (start.isEmpty() && end.isEmpty()) time = "";
            else if (end.isEmpty()) time = start;
            else time = start + "–" + end;

            LessonState state = resolveState(start, end, isToday, now);
            boolean isNext = false;
            if (isToday && state == LessonState.UPCOMING && !nextAssigned) {
                isNext = true;
                nextAssigned = true;
            }

            Row row = new Row(course, time, start, end, place, sectionLabel, tone, state, isNext);
            if (isToday && state == LessonState.ENDED) {
                ended.add(row);
            } else {
                active.add(row);
            }
        }

        List<Row> out = new ArrayList<>(active.size() + ended.size());
        out.addAll(active);
        out.addAll(ended);
        return out;
    }

    private static LessonState resolveState(String startStr, String endStr, boolean isToday, LocalTime now) {
        if (!isToday || now == null) return LessonState.UPCOMING;
        LocalTime start = parseTime(startStr);
        LocalTime end = parseTime(endStr);
        if (start != null && end != null) {
            if (!now.isBefore(start) && now.isBefore(end)) return LessonState.ONGOING;
            if (now.isBefore(start)) return LessonState.UPCOMING;
            return LessonState.ENDED;
        }
        if (start != null) {
            return now.isBefore(start) ? LessonState.UPCOMING : LessonState.ENDED;
        }
        return LessonState.UPCOMING;
    }

    private static LocalTime parseTime(String hhmm) {
        if (hhmm == null || hhmm.isEmpty()) return null;
        try {
            String[] parts = hhmm.split(":");
            if (parts.length < 2) return null;
            int h = Integer.parseInt(parts[0].trim());
            int m = Integer.parseInt(parts[1].trim());
            return LocalTime.of(h, m);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String buildSectionLabel(JSONObject lesson) {
        int startSec = lesson.optInt("startSection", 0);
        int endSec = lesson.optInt("endSection", 0);
        if (startSec <= 0) return "";
        if (endSec > startSec) {
            return pad2(startSec) + "-" + pad2(endSec) + "节";
        }
        return pad2(startSec) + "节";
    }

    private static String pad2(int value) {
        return value < 10 ? "0" + value : String.valueOf(value);
    }

    private static JSONObject readData(Context context) {
        try {
            String raw = WidgetSnapshot.read(context);
            if (raw.isEmpty()) return new JSONObject();
            return new JSONObject(raw);
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    private static int findWeekNo(JSONObject data, LocalDate day) {
        if (data == null) return 0;
        String target = day.toString();
        JSONArray weeks = data.optJSONArray("weeks");
        if (weeks != null) {
            for (int i = 0; i < weeks.length(); i++) {
                JSONObject week = weeks.optJSONObject(i);
                if (week == null) continue;
                int no = week.optInt("no", 0);
                JSONArray days = week.optJSONArray("days");
                if (days != null) {
                    for (int j = 0; j < days.length(); j++) {
                        JSONObject d = days.optJSONObject(j);
                        if (d != null && target.equals(d.optString("date"))) {
                            return no;
                        }
                    }
                }
                JSONArray lessons = week.optJSONArray("lessons");
                if (lessons != null) {
                    for (int j = 0; j < lessons.length(); j++) {
                        JSONObject l = lessons.optJSONObject(j);
                        if (l != null && target.equals(l.optString("date"))) {
                            return no;
                        }
                    }
                }
            }
        }
        return data.optInt("currentWeek", 0);
    }

    private static List<JSONObject> lessonsOn(Context context, LocalDate day) {
        return lessonsFromData(readData(context), day);
    }

    /**
     * 某天的全部课程，按开始时间排序。
     * 遍历所有周而不是只查当前周：周五/周日晚上看「明天」可能已经落在下一周。
     */
    private static List<JSONObject> lessonsFromData(JSONObject data, LocalDate day) {
        List<JSONObject> out = new ArrayList<>();
        if (data == null) return out;
        try {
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
            out.sort((a, b) -> {
                int cmp = a.optString("startTime").compareTo(b.optString("startTime"));
                if (cmp != 0) return cmp;
                return Integer.compare(a.optInt("startSection", 0), b.optInt("startSection", 0));
            });
        } catch (Exception ignored) {
            // 文件异常时按无课处理，保证小组件不崩
        }
        return out;
    }
}
