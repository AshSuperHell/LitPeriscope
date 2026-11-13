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
import android.view.View;
import android.widget.RemoteViews;

import com.luolit.app.R;

import java.time.LocalDate;

/**
 * 桌面课表小组件（2×3 / 4×3）：**一屏一天，点卡片任意位置换天**。
 *
 * 交互只有一条：点卡片上任何地方（日期、课程行、空白）都在今天和明天之间切换，
 * **不跳转 App** —— 想进 App 从桌面图标进，桌面上这张卡只负责「今天/明天上什么」。
 *
 * 为什么换天是「点一下」而不是「左右滑」：小组件的视图是 {@link RemoteViews}，
 * 由桌面进程代理渲染，**拿不到任何手势回调**（没有 onTouch / onFling），能绑的只有
 * 点击 PendingIntent。水平翻页在原生 AppWidget 里没有可行实现；上下滚动只有集合型
 * 组件（ListView）支持，所以长课表靠上下滚，换天靠一次点击。
 *
 * 当前选到哪天按实例存在 SharedPreferences（`day_offset_<appWidgetId>`），存的是
 * **相对今天的偏移**而不是绝对日期 —— 这样过了零点「今日」自动是新的一天。
 */
public class ScheduleWidget extends AppWidgetProvider {

    static final String ACTION_TOGGLE = "com.luolit.app.widget.action.TOGGLE_DAY";

    private static final String PREFS = "widget_state";
    private static final String KEY_OFFSET = "day_offset_";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (ACTION_TOGGLE.equals(intent.getAction())) {
            int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) toggleDay(context, id);
            return;
        }
        super.onReceive(context, intent);
    }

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

        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        // 外壳（日期、胶囊文案、FREE 显隐）立刻重画
        manager.updateAppWidget(appWidgetId, buildViews(context, appWidgetId));
        // 列表数据是另一条路径：不通知的话桌面会继续用缓存里那一天的课
        manager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_list);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------------------------------------------------------------- 渲染

    static RemoteViews buildViews(Context context, int appWidgetId) {
        boolean wide = isWide(context, appWidgetId);
        RemoteViews views = new RemoteViews(context.getPackageName(),
                wide ? R.layout.schedule_widget_wide : R.layout.schedule_widget);

        int offset = dayOffset(context, appWidgetId);
        LocalDate day = WidgetRows.dayOf(offset);
        views.setTextViewText(R.id.widget_date_big,
                WidgetRows.dateLabel(day) + "  " + WidgetRows.weekLabel(day));
        views.setTextViewText(R.id.widget_switch, WidgetRows.switchLabel(offset));

        // 这一天没课就走「没课」文案，有课就把列表放出来让人滚。
        // 注意胶囊不跟着藏 —— 今天没课时还得靠它翻到明天。
        boolean empty = !WidgetRows.hasLesson(context, offset);
        views.setViewVisibility(R.id.widget_list, empty ? View.GONE : View.VISIBLE);
        views.setViewVisibility(R.id.widget_empty, empty ? View.VISIBLE : View.GONE);
        views.setTextViewText(R.id.widget_empty, WidgetRows.emptyLabel(offset));

        // 每个小组件实例给一个独立的 service intent（data 不同才不会被桌面复用成同一个）
        Intent service = new Intent(context, WidgetService.class);
        service.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        service.putExtra(WidgetService.EXTRA_ID, appWidgetId);
        service.putExtra(WidgetService.EXTRA_WIDE, wide ? 1 : 0);
        service.setData(Uri.fromParts("luolit-widget", String.valueOf(appWidgetId), null));
        views.setRemoteAdapter(R.id.widget_list, service);

        // 胶囊：今天 ⟷ 明天
        views.setOnClickPendingIntent(R.id.widget_switch, toggle(context, appWidgetId));

        // **整张卡都是切换热区**：点在头部、胶囊、空白处由根布局接住；
        // 点在课程行上则由下面这个「模板 + 填充意图」接住 —— 列表项会吃掉自己的触摸，
        // 根布局收不到，所以两者必须同时绑同一个动作，否则「点课程那一片没反应」。
        // 注意模板必须 FLAG_MUTABLE，否则 RemoteViewsService 填进去的 intent 会被丢掉。
        views.setOnClickPendingIntent(R.id.widget_root_v2, toggle(context, appWidgetId));
        views.setPendingIntentTemplate(R.id.widget_list, toggleTemplate(context, appWidgetId));

        return views;
    }

    /**
     * 换天用的广播 PendingIntent。
     *
     * **requestCode 必须逐实例唯一**：PendingIntent 的相等性不看 extra，
     * 只按 requestCode + Intent 匹配，两个实例共用会互相收边。
     */
    private static PendingIntent toggle(Context context, int appWidgetId) {
        return PendingIntent.getBroadcast(context, appWidgetId, toggleIntent(context, appWidgetId),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /**
     * 列表项用的模板：必须 MUTABLE，否则 RemoteViewsService 填进来的空 intent 会被丢掉，
     * 课程行就点不动了。requestCode 与 [toggle] 不同，避免和整卡的那个互相覆盖。
     */
    private static PendingIntent toggleTemplate(Context context, int appWidgetId) {
        return PendingIntent.getBroadcast(context, appWidgetId * 4 + 1, toggleIntent(context, appWidgetId),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
    }

    private static Intent toggleIntent(Context context, int appWidgetId) {
        Intent intent = new Intent(context, ScheduleWidget.class);
        intent.setAction(ACTION_TOGGLE);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        return intent;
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
