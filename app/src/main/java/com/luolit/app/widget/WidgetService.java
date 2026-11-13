package com.luolit.app.widget;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import com.luolit.app.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 小组件里那个列表的数据源（集合型小组件必须经过 RemoteViewsService）。
 *
 * 每次桌面来要数据（滚动、{@code notifyAppWidgetViewDataChanged}）都会重新读一遍
 * `snapshot.json`，所以 App 里刷新完课表，小组件下一次通知就是新数据。
 */
public class WidgetService extends RemoteViewsService {

    static final String EXTRA_WIDE = "widget_wide";

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new RowsFactory(getApplicationContext(), intent.getIntExtra(EXTRA_WIDE, 0) == 1);
    }

    private static final class RowsFactory implements RemoteViewsFactory {

        private final Context context;
        private List<WidgetRows.Row> rows = new ArrayList<>();

        RowsFactory(Context context, boolean wide) {
            this.context = context;
            // wide 目前不影响行布局（行内是 autoSize，跟着卡片宽度自己缩），
            // 留着是为了将来按尺寸换行高——工厂按实例创建，加参数不用再改调用方。
        }

        @Override
        public void onCreate() {
        }

        @Override
        public void onDataSetChanged() {
            rows = WidgetRows.build(context);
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
            String pkg = context.getPackageName();

            if (row.kind == WidgetRows.KIND_LESSON) {
                RemoteViews views = new RemoteViews(pkg, R.layout.schedule_widget_lesson);
                views.setTextViewText(R.id.widget_lesson_name, row.title);
                views.setTextViewText(R.id.widget_lesson_detail, row.detail);
                views.setViewVisibility(R.id.widget_lesson_detail,
                        row.detail.isEmpty() ? View.GONE : View.VISIBLE);
                return views;
            }

            // 分隔行与「没课」提示共用一套单行布局，只差颜色。
            // 字号不在这里改：布局里开了 autoSize，setTextSize 会把它顶掉。
            RemoteViews views = new RemoteViews(pkg, R.layout.widget_day_row);
            views.setTextViewText(R.id.widget_day_title, row.title);
            views.setTextColor(R.id.widget_day_title,
                    row.kind == WidgetRows.KIND_HINT ? Color.parseColor("#8A8A8E")
                            : Color.parseColor("#3D9A6C"));
            return views;
        }

        @Override
        public RemoteViews getLoadingView() {
            return null;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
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
