package com.luolit.app.widget;

import android.content.Context;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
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

    /** 今天没课时往后找下次课程，最多看两周：再远的课桌面上也没意义。 */
    static final int SCAN_DAYS = 15;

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

    /** 头部第一行：今天的「12/4 周五」，其他日子带相对说法（明天 / 后天 / 下周一）。 */
    static String headline(LocalDate day) {
        if (LocalDate.now().equals(day)) {
            return dateLabel(day) + "  " + weekLabel(day);
        }
        return upcomingHeadline(day);
    }

    /** 头部第二行：今天的剩余/总课量。 */
    static String subtitleLabel(DaySummary summary) {
        String prefix = summary.weekNo > 0 ? "第" + summary.weekNo + "周 · " : "";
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

    /** 半宽列用的精简版。 */
    static String dualSubtitleLabel(DaySummary summary) {
        String prefix = summary.weekNo > 0 ? "第" + summary.weekNo + "周 · " : "";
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

    /** 两周内一节课都没有时的文案。 */
    static String emptyLabel() {
        return "接下来两周都没有课";
    }

    static String emptySubLabel() {
        return "课表同步后会自动出现";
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
        return buildRowsFromLessons(lessonsOn(context, dayAt(offset)), offset == TODAY, now);
    }

    static DaySummary summarize(Context context, int offset) {
        return summarize(context, offset, LocalTime.now());
    }

    static DaySummary summarize(Context context, int offset, LocalTime now) {
        boolean isToday = offset == TODAY;
        LocalDate targetDay = dayAt(offset);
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
            List<JSONObject> tomorrowLessons = lessonsFromData(data, dayAt(TOMORROW));
            tomorrowCount = tomorrowLessons.size();
            if (!tomorrowLessons.isEmpty()) {
                tomorrowFirst = tomorrowLessons.get(0).optString("startTime", "");
            }
        }

        return new DaySummary(weekNo, rows.size(), remaining, tomorrowCount, tomorrowFirst);
    }

    static boolean hasLesson(Context context, int offset) {
        return !lessonsOn(context, dayAt(offset)).isEmpty();
    }

    // -----------------------------------------------------------------------
    // 任意偏移：今天没课时要往后滚到「下次课程」，所以查询不能再夹在 0/1 两天里
    // -----------------------------------------------------------------------

    /** 一次读盘，后面所有查询都基于它；否则一次渲染要解析四五遍快照。 */
    static JSONObject load(Context context) {
        return readData(context);
    }

    /** 偏移 → 日期，**不夹取**。 [dayOf] 只给「今天/明天」两种老用法。 */
    static LocalDate dayAt(int offset) {
        return LocalDate.now().plusDays(Math.max(0, offset));
    }

    static List<Row> rowsAt(JSONObject data, int offset) {
        return rowsAt(data, offset, LocalTime.now());
    }

    /** 指定偏移的课程行；只有 offset 0 才做进行中 / 已结束判定。 */
    static List<Row> rowsAt(JSONObject data, int offset, LocalTime now) {
        return buildRowsFromLessons(lessonsFromData(data, dayAt(offset)), offset == TODAY, now);
    }

    static DaySummary summaryAt(JSONObject data, int offset) {
        return summaryAt(data, offset, LocalTime.now());
    }

    static DaySummary summaryAt(JSONObject data, int offset, LocalTime now) {
        List<Row> rows = rowsAt(data, offset, now);
        int remaining = 0;
        for (Row row : rows) {
            if (row.state != LessonState.ENDED) {
                remaining++;
            }
        }
        int tomorrowCount = 0;
        String tomorrowFirst = "";
        if (offset == TODAY) {
            List<JSONObject> next = lessonsFromData(data, dayAt(TOMORROW));
            tomorrowCount = next.size();
            if (!next.isEmpty()) {
                tomorrowFirst = next.get(0).optString("startTime", "");
            }
        }
        return new DaySummary(findWeekNo(data, dayAt(offset)), rows.size(), remaining, tomorrowCount, tomorrowFirst);
    }

    /**
     * 从 [fromOffset]（含）往后所有有课的日子，按时间升序，最多 [limit] 个。
     *
     * 只认快照里真的存在的课程：教务放假、课表为空时不能凭空编一个日子出来。
     */
    static List<Integer> upcomingLessonOffsets(JSONObject data, int fromOffset, int limit) {
        List<Integer> out = new ArrayList<>();
        if (data == null) return out;
        for (int i = Math.max(0, fromOffset); i < SCAN_DAYS && out.size() < limit; i++) {
            if (!lessonsFromData(data, dayAt(i)).isEmpty()) {
                out.add(i);
            }
        }
        return out;
    }

    /** 今天 / 明天 / 后天 / 本周三 / 下周一；两周以外返回空串。 */
    static String relativeLabel(LocalDate day) {
        LocalDate today = LocalDate.now();
        long diff = ChronoUnit.DAYS.between(today, day);
        if (diff < 0) return "";
        if (diff == 0) return "今天";
        if (diff == 1) return "明天";
        if (diff == 2) return "后天";
        if (sameWeek(today, day)) return "本周" + weekChar(day);
        if (sameWeek(today.plusWeeks(1), day)) return "下周" + weekChar(day);
        return "";
    }

    /**
     * 前滚到别的日子时的标题：相对日 + 日期（+ 星期）。
     *
     * 「下周一」本身已经带星期，再拼一个「周一」就重复了，所以按情况省掉。
     */
    static String upcomingHeadline(LocalDate day) {
        String rel = relativeLabel(day);
        String date = dateLabel(day);
        if (rel.isEmpty()) return date + " " + weekLabel(day);
        if (rel.startsWith("本周") || rel.startsWith("下周")) return rel + " " + date;
        return rel + " " + date + " " + weekLabel(day);
    }

    /** 前滚时的副标题：第 N 周 · 共 M 节（星期已经在标题里）。 */
    static String upcomingSubtitle(DaySummary summary) {
        String prefix = summary.weekNo > 0 ? "第" + summary.weekNo + "周 · " : "";
        return prefix + "共 " + summary.totalCount + " 节";
    }

    /** 「周五」里的那个字。 */
    static String weekChar(LocalDate day) {
        return String.valueOf("一二三四五六日".charAt(day.getDayOfWeek().getValue() - 1));
    }

    private static boolean sameWeek(LocalDate a, LocalDate b) {
        return a.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .equals(b.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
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

    /** 直接读 Store 写下的 snapshot.json，只取 data 段；文件坏了就当没数据。 */
    private static JSONObject readData(Context context) {
        try {
            File file = new File(context.getFilesDir(), "snapshot.json");
            String raw = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            return new JSONObject(raw).getJSONObject("data");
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
