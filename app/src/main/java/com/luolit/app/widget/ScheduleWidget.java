package com.luolit.app.widget;

import com.luolit.app.R;
import com.luolit.app.MainActivity;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.RemoteViews;

public class ScheduleWidget extends AppWidgetProvider {
    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        onUpdate(context, manager, new int[]{id});
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            Intent service = new Intent(context, ScheduleWidgetService.class);
            service.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
            service.putExtra("wide", this instanceof WideScheduleWidget);
            Bundle size = manager.getAppWidgetOptions(id);
            // Recreate the adapter when the widget is resized so cached cards cannot
            // keep their old width and expose the following day beside them.
            service.setData(Uri.parse("litkb://schedule/" + id + "/"
                    + size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) + "/"
                    + size.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)));
            RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.schedule_widget);
            views.setRemoteAdapter(R.id.widget_list, service);
            views.setEmptyView(R.id.widget_list, R.id.widget_empty);
            Intent open = new Intent(context, MainActivity.class);
            PendingIntent pending = PendingIntent.getActivity(context, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            views.setOnClickPendingIntent(R.id.widget_empty, pending);
            PendingIntent itemPending = PendingIntent.getActivity(context, id, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            views.setPendingIntentTemplate(R.id.widget_list, itemPending);
            manager.updateAppWidget(id, views);
        }
        manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list);
    }

    public static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, ScheduleWidget.class));
        if (ids.length > 0) new ScheduleWidget().onUpdate(context, manager, ids);
        int[] wideIds = manager.getAppWidgetIds(new ComponentName(context, WideScheduleWidget.class));
        if (wideIds.length > 0) new WideScheduleWidget().onUpdate(context, manager, wideIds);
    }
}
