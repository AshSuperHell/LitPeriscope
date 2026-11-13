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

import com.luolit.app.R;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 桌面课表小组件（2×3 / 4×3，横竖都能拖大拖小）：**一屏一天，点卡片任意位置换天**。
 *
 * 交互只有一条：点卡片上任何地方（日期、课程、课程下面的空白）都在今天和明天之间
 * 切换，**不跳转 App** —— 想进 App 从桌面图标进，桌面上这张卡只负责「今天/明天上什么」。
 *
 * 为什么换天是「点一下」而不是「左右滑」：小组件的视图是 {@link RemoteViews}，
 * 由桌面进程代理渲染，**拿不到任何手势回调**（没有 onTouch / onFling），能绑的只有
 * 点击 PendingIntent。水平翻页在原生 AppWidget 里没有可行实现。
 *
 * 课程区用 ListView 但高度是 **wrap_content** 而不是 weight=1，这一点决定了
 * 「点空白也能换天」成不成立：
 *  - ListView 占满剩余高度时，它自己那片空白**不响应点击**（触摸被它吃掉），
 *    卡片下半部分就是死区；
 *  - 改成 wrap_content，内容少时列表高度贴着课程，下面的空白归外层 LinearLayout，
 *    点击冒泡到根布局 → 换天；课程多到放不下时列表被撑到卡片底部，照样能滚。
 *  （试过 ScrollView，它**不在 RemoteViews 白名单里**，inflate 会抛
 *  「Class not allowed to be inflated」，桌面只会静默显示一张空白卡。）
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
        // 用户拖动改了大小：外壳重画一遍，列表也要重新量一次高度（wrap_content 会跟着变）。
        // 走 push：先让列表重绑、再推容器，顺序与换天一致（见 toggleDay 的注释）。
        push(context, id);
        postPush(context, id);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        // 与换天同一条推送路径：容器 + 列表 + 一次延后补推。
        // 桌面每 30 分钟（updatePeriodMillis）叫醒我们一次，那时也可能撞上同一个
        // deferred 问题，所以这里不能只推容器。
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

        // 顺序有讲究，不是随便排的：
        //  - 先通知列表换数据，桌面会**重建**整套视图（小米桌面在这里会重新 inflate
        //    容器，日志里是一次 MOUNTED_REGISTER）；
        //  - 再推容器（日期、胶囊、空态文案），此时它落在刚重建的那棵树上才会显示；
        //  - 最后补一次延后的容器推送：小米桌面（HyperOS）在「集合型小组件」上会把
        //    容器更新 deferred 掉，紧接着的列表重建又用回旧容器动作 —— 结果就是
        //    「点了有反应（状态存下去了）但卡片一个字没变」。400ms 后这次补推
        //    正好落在它重建完之后，纯文本更新即可生效，其他桌面收到重复的同内容
        //    更新也无害。
        push(context, appWidgetId);
        postPush(context, appWidgetId);
    }

    /** 推一次当前的容器 + 列表数据。 */
    private static void push(Context context, int appWidgetId) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        // 刚加的卡片此时还没有 collection adapter 可用，系统会忽略这次通知 ——
        // 部分 ROM 会顺手抛 IllegalArgumentException，所以不赌它「只是忽略」。
        try {
            manager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_list);
        } catch (Exception ignored) {
            // 首次 onUpdate：adapter 还没绑定，下一行 updateAppWidget 就会把它建起来
        }
        manager.updateAppWidget(appWidgetId, buildViews(context, appWidgetId));
    }

    private static void postPush(Context context, int appWidgetId) {
        Context app = context.getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                push(app, appWidgetId);
            } catch (Exception ignored) {
                // 桌面已经把这块删了（点了删除又赶上补推）：什么都不用做
            }
        }, 400L);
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

        // 这一天没课就整块换成文案；有课才把列表放出来（列表自己不占多余高度，
        // 见类注释里 wrap_content 的理由）。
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

        // 整张卡都是切换热区：日期、胶囊、课程下方的空白由根布局接住。
        PendingIntent toggle = toggle(context, appWidgetId);
        views.setOnClickPendingIntent(R.id.widget_root_v2, toggle);
        views.setOnClickPendingIntent(R.id.widget_switch, toggle);
        // 课程行自己会吃掉触摸，根布局收不到，所以再挂一层模板 —— 两者必须指向同一个动作。
        // 模板必须 FLAG_MUTABLE，否则 RemoteViewsService 填进去的意图会被丢掉。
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

    /** 列表项用的模板：requestCode 与 [toggle] 错开，避免互相覆盖。 */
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

    /** 数据变了：两张卡都重画，并让列表重新读一次快照。 */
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
