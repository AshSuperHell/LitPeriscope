package com.luolit.app.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.RemoteViews;

import androidx.core.content.ContextCompat;

import com.luolit.app.MainActivity;
import com.luolit.app.R;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 桌面课表小组件（2×3 / 4×3）：
 *
 * 交互分工：
 * - 点击右上角「今日 ⇄ / 明日 ⇄」胶囊，或课程列表下方的空白区 → 切换今天 / 明天；
 * - 点击左上角日期与周次区，或点击具体课程卡片 → 直达 App 主界面并定位到课表页。
 *
 * 底层机制继续严格保留已验证的 HyperOS/MIUI 稳定方案：
 * 1. ListView 使用 wrap_content，让下方空白把点击事件冒泡给根布局 #widget_root_v2；
 * 2. push() 先 notifyAppWidgetViewDataChanged 再 updateAppWidget；
 * 3. postPush() 在 400ms 后补推一次容器视图，绕开 HyperOS 延迟重建导致的文字不刷新问题。
 */
public class ScheduleWidget extends AppWidgetProvider {

    static final String ACTION_TOGGLE = "com.luolit.app.widget.action.TOGGLE_DAY";

    static final int MODE_SMALL = 0;
    static final int MODE_LARGE = 1;
    static final int MODE_WIDE_DUAL = 2;

    /** 4 格宽双栏布局触发阈值（dp）：3 格宽（~220–275dp）保持单栏以免信息截断。 */
    static final int WIDE_DUAL_MIN_WIDTH_DP = 280;

    private static final String PREFS = "widget_state";
    private static final String KEY_OFFSET = "day_offset_";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (ACTION_TOGGLE.equals(action)) {
            int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) toggleDay(context, id);
            return;
        }
        if (Intent.ACTION_DATE_CHANGED.equals(action) || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            refresh(context);
            return;
        }
        super.onReceive(context, intent);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        push(context, id);
        postPush(context, id);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            push(context, id);
            postPush(context, id);
        }
    }

    @Override
    public void onDeleted(Context context, int[] ids) {
        SharedPreferences.Editor editor = prefs(context).edit();
        for (int id : ids) editor.remove(KEY_OFFSET + id);
        editor.apply();
    }

    // ---------------------------------------------------------------- 状态

    /** 这个实例当前显示今天还是明天（0 / 1）。 */
    static int dayOffset(Context context, int appWidgetId) {
        return WidgetRows.clampOffset(prefs(context).getInt(KEY_OFFSET + appWidgetId, WidgetRows.TODAY));
    }

    private static void toggleDay(Context context, int appWidgetId) {
        int next = WidgetRows.nextOffset(dayOffset(context, appWidgetId));
        prefs(context).edit().putInt(KEY_OFFSET + appWidgetId, next).apply();
        push(context, appWidgetId);
        postPush(context, appWidgetId);
    }

    /** 推一次当前的容器 + 列表数据。 */
    private static void push(Context context, int appWidgetId) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        notifyListChanged(manager, appWidgetId, R.id.widget_list);
        notifyListChanged(manager, appWidgetId, R.id.widget_list_today);
        notifyListChanged(manager, appWidgetId, R.id.widget_list_tomorrow);
        manager.updateAppWidget(appWidgetId, buildViews(context, appWidgetId));
    }

    private static void notifyListChanged(AppWidgetManager manager, int appWidgetId, int listId) {
        try {
            manager.notifyAppWidgetViewDataChanged(appWidgetId, listId);
        } catch (Exception ignored) {
            // 首次 onUpdate 或当前布局不含该列表 ID 时忽略
        }
    }

    private static void postPush(Context context, int appWidgetId) {
        Context app = context.getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                push(app, appWidgetId);
            } catch (Exception ignored) {
                // 小组件已被移除
            }
        }, 400L);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------------------------------------------------------------- 渲染

    static int resolveMode(boolean isWideProvider, int minWidthDp, int maxHeightDp, int minHeightDp) {
        int portraitH = maxHeightDp > 0 ? maxHeightDp : minHeightDp;
        if (minWidthDp > 0 && portraitH > 0 && minWidthDp < 200 && portraitH < 200) {
            return MODE_SMALL;
        }
        if ((isWideProvider && minWidthDp <= 0) || minWidthDp >= WIDE_DUAL_MIN_WIDTH_DP) {
            return MODE_WIDE_DUAL;
        }
        return MODE_LARGE;
    }

    static RemoteViews buildViews(Context context, int appWidgetId) {
        boolean wideProvider = isWide(context, appWidgetId);
        Bundle opts = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId);
        int minW = opts == null ? 0 : opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
        int maxH = opts == null ? 0 : opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
        int minH = opts == null ? 0 : opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
        return buildViews(context, appWidgetId, wideProvider, minW, maxH, minH);
    }

    static RemoteViews buildViews(
            Context context,
            int appWidgetId,
            boolean isWideProvider,
            int minWidthDp,
            int maxHeightDp,
            int minHeightDp
    ) {
        int mode = resolveMode(isWideProvider, minWidthDp, maxHeightDp, minHeightDp);
        if (mode == MODE_WIDE_DUAL) {
            return buildWideDualViews(context, appWidgetId);
        }
        return buildSingleViews(context, appWidgetId, mode);
    }

    private static RemoteViews buildSingleViews(Context context, int appWidgetId, int mode) {
        int layoutId = mode == MODE_SMALL ? R.layout.schedule_widget_small : R.layout.schedule_widget;
        RemoteViews views = new RemoteViews(context.getPackageName(), layoutId);

        int offset = dayOffset(context, appWidgetId);
        LocalDate day = WidgetRows.dayOf(offset);
        WidgetRows.DaySummary summary = WidgetRows.summarize(context, offset);

        views.setTextViewText(R.id.widget_date_big,
                WidgetRows.dateLabel(day) + "  " + WidgetRows.weekLabel(day));
        views.setTextViewText(R.id.widget_subtitle, WidgetRows.subtitleLabel(summary, offset));

        views.setTextViewText(R.id.widget_switch, WidgetRows.switchLabel(offset));
        views.setInt(
                R.id.widget_switch,
                "setBackgroundResource",
                offset == WidgetRows.TODAY ? R.drawable.widget_pill_today : R.drawable.widget_pill_tomorrow
        );
        views.setTextColor(
                R.id.widget_switch,
                ContextCompat.getColor(
                        context,
                        offset == WidgetRows.TODAY ? R.color.widget_pill_today_fg : R.color.widget_pill_tomorrow_fg
                )
        );

        boolean empty = summary.totalCount == 0;
        views.setViewVisibility(R.id.widget_list, empty ? View.GONE : View.VISIBLE);
        views.setViewVisibility(R.id.widget_empty_box, empty ? View.VISIBLE : View.GONE);
        views.setTextViewText(R.id.widget_empty, WidgetRows.emptyLabel(offset));

        String emptySub = WidgetRows.emptySubLabel(summary, offset);
        views.setTextViewText(R.id.widget_empty_sub, emptySub);
        views.setViewVisibility(R.id.widget_empty_sub, emptySub.isEmpty() ? View.GONE : View.VISIBLE);

        Intent service = new Intent(context, WidgetService.class);
        service.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        service.putExtra(WidgetService.EXTRA_ID, appWidgetId);
        service.putExtra(WidgetService.EXTRA_MODE, mode);
        service.putExtra(WidgetService.EXTRA_FIXED_OFFSET, -1);
        service.setData(Uri.fromParts("luolit-widget", appWidgetId + "-mode" + mode + "-single", null));
        views.setRemoteAdapter(R.id.widget_list, service);

        PendingIntent toggle = toggle(context, appWidgetId);
        views.setOnClickPendingIntent(R.id.widget_root_v2, toggle);
        views.setOnClickPendingIntent(R.id.widget_switch, toggle);

        views.setOnClickPendingIntent(R.id.widget_header_open, openSchedule(context, appWidgetId));
        views.setPendingIntentTemplate(R.id.widget_list, openScheduleTemplate(context, appWidgetId));

        return views;
    }

    private static RemoteViews buildWideDualViews(Context context, int appWidgetId) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.schedule_widget_wide);

        LocalDate todayDate = WidgetRows.dayOf(WidgetRows.TODAY);
        LocalDate tomorrowDate = WidgetRows.dayOf(WidgetRows.TOMORROW);
        WidgetRows.DaySummary todaySummary = WidgetRows.summarize(context, WidgetRows.TODAY);
        WidgetRows.DaySummary tomorrowSummary = WidgetRows.summarize(context, WidgetRows.TOMORROW);

        views.setTextViewText(R.id.widget_date_today,
                WidgetRows.dateLabel(todayDate) + " " + WidgetRows.weekLabel(todayDate));
        views.setTextViewText(R.id.widget_subtitle_today,
                WidgetRows.dualColumnSubtitle(todaySummary, WidgetRows.TODAY));

        views.setTextViewText(R.id.widget_date_tomorrow,
                WidgetRows.dateLabel(tomorrowDate) + " " + WidgetRows.weekLabel(tomorrowDate));
        views.setTextViewText(R.id.widget_subtitle_tomorrow,
                WidgetRows.dualColumnSubtitle(tomorrowSummary, WidgetRows.TOMORROW));

        boolean todayEmpty = todaySummary.totalCount == 0;
        views.setViewVisibility(R.id.widget_list_today, todayEmpty ? View.GONE : View.VISIBLE);
        views.setViewVisibility(R.id.widget_empty_today_box, todayEmpty ? View.VISIBLE : View.GONE);
        views.setTextViewText(R.id.widget_empty_today, WidgetRows.emptyLabel(WidgetRows.TODAY));

        boolean tomorrowEmpty = tomorrowSummary.totalCount == 0;
        views.setViewVisibility(R.id.widget_list_tomorrow, tomorrowEmpty ? View.GONE : View.VISIBLE);
        views.setViewVisibility(R.id.widget_empty_tomorrow_box, tomorrowEmpty ? View.VISIBLE : View.GONE);
        views.setTextViewText(R.id.widget_empty_tomorrow, WidgetRows.emptyLabel(WidgetRows.TOMORROW));

        Intent todayService = new Intent(context, WidgetService.class);
        todayService.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        todayService.putExtra(WidgetService.EXTRA_ID, appWidgetId);
        todayService.putExtra(WidgetService.EXTRA_MODE, MODE_WIDE_DUAL);
        todayService.putExtra(WidgetService.EXTRA_FIXED_OFFSET, WidgetRows.TODAY);
        todayService.setData(Uri.fromParts("luolit-widget", appWidgetId + "-dual-today", null));
        views.setRemoteAdapter(R.id.widget_list_today, todayService);

        Intent tomorrowService = new Intent(context, WidgetService.class);
        tomorrowService.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        tomorrowService.putExtra(WidgetService.EXTRA_ID, appWidgetId);
        tomorrowService.putExtra(WidgetService.EXTRA_MODE, MODE_WIDE_DUAL);
        tomorrowService.putExtra(WidgetService.EXTRA_FIXED_OFFSET, WidgetRows.TOMORROW);
        tomorrowService.setData(Uri.fromParts("luolit-widget", appWidgetId + "-dual-tomorrow", null));
        views.setRemoteAdapter(R.id.widget_list_tomorrow, tomorrowService);

        PendingIntent open = openSchedule(context, appWidgetId);
        PendingIntent openTemplate = openScheduleTemplate(context, appWidgetId);
        views.setOnClickPendingIntent(R.id.widget_root_v2, open);
        views.setOnClickPendingIntent(R.id.widget_header_today, open);
        views.setOnClickPendingIntent(R.id.widget_header_tomorrow, open);
        views.setPendingIntentTemplate(R.id.widget_list_today, openTemplate);
        views.setPendingIntentTemplate(R.id.widget_list_tomorrow, openTemplate);

        return views;
    }

    /** 换天广播 PendingIntent：requestCode 逐实例错开。 */
    private static PendingIntent toggle(Context context, int appWidgetId) {
        return PendingIntent.getBroadcast(
                context,
                appWidgetId * 8 + 1,
                toggleIntent(context, appWidgetId),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    /** 点击头部日期区打开 App 课表页。 */
    private static PendingIntent openSchedule(Context context, int appWidgetId) {
        return PendingIntent.getActivity(
                context,
                appWidgetId * 8 + 2,
                openScheduleIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    /** 列表项点击模板：FLAG_MUTABLE 让 RemoteViewsService 填充的空 Intent 生效。 */
    private static PendingIntent openScheduleTemplate(Context context, int appWidgetId) {
        return PendingIntent.getActivity(
                context,
                appWidgetId * 8 + 3,
                openScheduleIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE
        );
    }

    private static Intent toggleIntent(Context context, int appWidgetId) {
        Intent intent = new Intent(context, ScheduleWidget.class);
        intent.setAction(ACTION_TOGGLE);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        return intent;
    }

    private static Intent openScheduleIntent(Context context) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_ROUTE, "schedule");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    private static boolean isWide(Context context, int appWidgetId) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        for (int id : manager.getAppWidgetIds(new ComponentName(context, WideScheduleWidget.class))) {
            if (id == appWidgetId) return true;
        }
        return false;
    }

    /** 数据或日期变更：全部小组件重画。 */
    public static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        List<Integer> ids = new ArrayList<>();
        for (int id : manager.getAppWidgetIds(new ComponentName(context, ScheduleWidget.class))) ids.add(id);
        for (int id : manager.getAppWidgetIds(new ComponentName(context, WideScheduleWidget.class))) ids.add(id);
        for (int id : ids) {
            push(context, id);
            postPush(context, id);
        }
    }
}
