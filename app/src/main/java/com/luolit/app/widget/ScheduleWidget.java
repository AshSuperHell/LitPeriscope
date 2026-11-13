package com.luolit.app.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import com.luolit.app.MainActivity;
import com.luolit.app.R;

import java.time.LocalDate;

/**
 * 桌面课表小组件（2×3 / 4×3）。
 *
 * **交互只有一条：整张卡上下滚动，看「今天 → 明天」。**
 * 点卡片顶部（日期那一栏）打开 App，点课程行没有任何动作。
 *
 * 上一版是「点一下翻一天（本周 7 天循环）」，两个问题：
 *  1. 翻走的日期会一直停在那个状态，刷新才归位，用户第二天看还是昨天；
 *  2. 想看明天得先知道「要点一下才能翻」，而卡片上没有任何提示。
 *
 * 为什么不做「左右滑动切换」：桌面小组件的视图是 {@link RemoteViews}，
 * 由桌面进程代理渲染，**没有任何手势回调**（拿不到 onTouch / onFling），
 * 能绑的只有点击 PendingIntent。所以「左右滑」在原生 AppWidget 里无法实现；
 * 能滑动的是集合型小组件里的 ListView，且只支持上下。于是改成「两天一屏、上下滚」。
 */
public class ScheduleWidget extends AppWidgetProvider {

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

        LocalDate today = LocalDate.now();
        views.setTextViewText(R.id.widget_date_big,
                WidgetRows.dateLabel(today) + "  " + WidgetRows.weekLabel(today));
        views.setViewVisibility(R.id.widget_today_badge, View.VISIBLE);

        // 两天都没课才走 FREE 大字；只要有一天有课，就把列表放出来让人滚
        boolean empty = !WidgetRows.hasAnyLesson(context);
        views.setViewVisibility(R.id.widget_free_bg, empty ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_list, empty ? View.GONE : View.VISIBLE);
        views.setViewVisibility(R.id.widget_empty, View.GONE);

        // 每个小组件实例给一个独立的 service intent（data 不同才不会被桌面复用成同一个）
        Intent service = new Intent(context, WidgetService.class);
        service.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        service.putExtra(WidgetService.EXTRA_WIDE, wide ? 1 : 0);
        service.setData(Uri.fromParts("luolit-widget", String.valueOf(appWidgetId), null));
        views.setRemoteAdapter(R.id.widget_list, service);

        // 点顶部日期栏 → 打开 App。课程行不绑任何点击，避免滚动时误触跳走。
        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(context, appWidgetId, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_header, pi);

        return views;
    }

    private static boolean isWide(Context context, int appWidgetId) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        for (int id : manager.getAppWidgetIds(new ComponentName(context, WideScheduleWidget.class))) {
            if (id == appWidgetId) return true;
        }
        return false;
    }

    /**
     * 数据变了：重画外壳，并让列表重新读一次快照。
     *
     * 两者缺一不可 —— 只 updateAppWidget 的话，桌面会继续用缓存里的列表；
     * 只 notify 数据变化的的话，日期和 FREE 状态不会跟着换。
     */
    public static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        update(context, manager, manager.getAppWidgetIds(new ComponentName(context, ScheduleWidget.class)));
        update(context, manager, manager.getAppWidgetIds(new ComponentName(context, WideScheduleWidget.class)));
    }

    private static void update(Context context, AppWidgetManager manager, int[] ids) {
        if (ids.length == 0) return;
        new ScheduleWidget().onUpdate(context, manager, ids);
        manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list);
    }
}
