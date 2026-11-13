package com.luolit.app.widget;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import com.luolit.app.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 小组件里那个列表的数据源（集合型小组件必须经过 RemoteViewsService）。
 *
 * 每个实例只显示一天，具体哪天由 {@link ScheduleWidget#dayOffset} 决定；点头部胶囊
 * 改了偏移后，桌面会发 {@code notifyAppWidgetViewDataChanged} 走到
 * {@link #onDataSetChanged()}，这里重新读一遍偏移与 `snapshot.json`，列表就换成
 * 那一天的课。
 */
public class WidgetService extends RemoteViewsService {

    static final String EXTRA_ID = "widget_id";
    static final String EXTRA_WIDE = "widget_wide";

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new RowsFactory(getApplicationContext(),
                intent.getIntExtra(EXTRA_ID, -1),
                intent.getIntExtra(EXTRA_WIDE, 0) == 1);
    }

    private static final class RowsFactory implements RemoteViewsFactory {

        private final Context context;
        private final int appWidgetId;
        private List<WidgetRows.Row> rows = new ArrayList<>();

        RowsFactory(Context context, int appWidgetId, boolean wide) {
            this.context = context;
            this.appWidgetId = appWidgetId;
            // wide 目前不影响行布局（行内是 autoSize，跟着卡片宽度自己缩），
            // 留着是为了将来按尺寸换行高——工厂按实例创建，加参数不用再改调用方。
        }

        @Override
        public void onCreate() {
        }

        @Override
        public void onDataSetChanged() {
            // 偏移每次现读：用户点胶囊只改 SharedPreferences，不会重建这个工厂
            int offset = appWidgetId < 0 ? WidgetRows.TODAY : ScheduleWidget.dayOffset(context, appWidgetId);
            rows = WidgetRows.build(context, offset);
        }

        @Override
        public void onDestroy() {
            rows = new ArrayList<>();
        }

        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public RemoteViews getViewAt(int position) {
            if (position < 0 || position >= rows.size()) return null;
            WidgetRows.Row row = rows.get(position);

            RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.schedule_widget_lesson);
            views.setTextViewText(R.id.widget_lesson_name, row.title);
            views.setTextViewText(R.id.widget_lesson_time, row.time);
            views.setTextViewText(R.id.widget_lesson_place, row.place);
            views.setViewVisibility(R.id.widget_lesson_time, row.time.isEmpty() ? View.GONE : View.VISIBLE);
            views.setViewVisibility(R.id.widget_lesson_place, row.place.isEmpty() ? View.GONE : View.VISIBLE);

            // 点这一行 → 换天（与点卡片其它位置同一个动作，真正的 PendingIntent 在模板里）
            views.setOnClickFillInIntent(R.id.widget_lesson_root, new Intent());
            return views;
        }

        @Override
        public RemoteViews getLoadingView() {
            return null;
        }

        @Override
        public int getViewTypeCount() {
            return 1;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return false;
        }
    }
}
