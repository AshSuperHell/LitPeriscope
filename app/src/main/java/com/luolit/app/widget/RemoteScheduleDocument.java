package com.luolit.app.widget;

import com.luolit.app.R;
import com.luolit.app.MainActivity;

import android.appwidget.AppWidgetManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Paint;
import android.os.Bundle;
import android.widget.RemoteViews;

import androidx.compose.remote.creation.RemoteComposeWriter;
import androidx.compose.remote.creation.RcPaint;
import androidx.compose.remote.creation.modifiers.RecordingModifier;
import androidx.compose.remote.creation.actions.HostAction;
import androidx.compose.remote.creation.actions.ValueFloatExpressionChange;
import androidx.compose.remote.core.operations.Utils;
import static androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression.*;
import androidx.compose.remote.core.RcPlatformServices;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.operations.RootContentBehavior;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A document rendered by the system; each completed vertical gesture changes one day. */
final class RemoteScheduleDocument {
    static RemoteViews build(Context context, Bundle options) throws Exception {
        JSONObject data = new JSONObject(WidgetSnapshot.read(context));
        JSONArray weeks = data.getJSONArray("weeks");
        LocalDate today = LocalDate.now();
        LocalDate end = today;
        Map<String, List<JSONObject>> lessons = new HashMap<>();
        for (int i = 0; i < weeks.length(); i++) {
            JSONObject week = weeks.getJSONObject(i);
            LocalDate last = LocalDate.parse(week.getString("sunday"));
            if (last.isAfter(end)) end = last;
            JSONArray items = week.getJSONArray("lessons");
            for (int j = 0; j < items.length(); j++) {
                JSONObject item = items.getJSONObject(j);
                lessons.computeIfAbsent(item.getString("date"), key -> new ArrayList<>()).add(item);
            }
        }
        int count = (int) java.time.temporal.ChronoUnit.DAYS.between(today, end) + 1;
        int width = Math.max(120, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 160));
        int height = Math.max(180, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 300));
        int w = 400;
        int h = Math.round(400f * height / width);
        RemoteComposeWriter doc = new RemoteComposeWriter(w, h, "逐日课表，上下滑动切换日期", 6, 0, RcPlatformServices.None);
        doc.setRootContentBehavior(RootContentBehavior.NONE, RootContentBehavior.ALIGNMENT_CENTER,
                RootContentBehavior.SIZING_SCALE, RootContentBehavior.SCALE_FILL_BOUNDS);
        float page = doc.addNamedFloat("day", 0);
        float downY = doc.addNamedFloat("downY", 0);
        float downX = doc.addNamedFloat("downX", 0);
        float currentY = doc.floatExpression(RemoteContext.FLOAT_TOUCH_POS_Y);
        float currentX = doc.floatExpression(RemoteContext.FLOAT_TOUCH_POS_X);
        // No velocity prediction: displacement supplies only -1, 0 or +1.
        float nextPage = doc.floatExpression(page, downY, RemoteContext.FLOAT_TOUCH_POS_Y, SUB,
                60, DIV, -1, MAX, 1, MIN, 0.5f, ADD, FLOOR, ADD,
                0, MAX, count - 1, MIN);
        float offset = doc.floatExpression(page, -h, MUL);
        float clickWidth = doc.floatExpression(RemoteContext.FLOAT_TOUCH_POS_Y, downY, SUB, ABS,
                RemoteContext.FLOAT_TOUCH_POS_X, downX, SUB, ABS, MAX,
                20, DIV, FLOOR, 1, MIN, -1, MUL, 1, ADD, w, MUL);
        doc.startRoot();
        doc.startBox(new RecordingModifier().fillMaxSize()
                .onTouchDown(new ValueFloatExpressionChange(Utils.idFromNan(downY), Utils.idFromNan(currentY)),
                        new ValueFloatExpressionChange(Utils.idFromNan(downX), Utils.idFromNan(currentX)))
                .onTouchUp(new ValueFloatExpressionChange(Utils.idFromNan(page), Utils.idFromNan(nextPage))));
        doc.startCanvas(new RecordingModifier().fillMaxSize());
        // Register a touch listener so Android dispatches the gesture to the document.
        doc.addTouch(0, 0, 0, RemoteComposeWriter.STOP_INSTANTLY, 0, 0,
                new float[0], null, RemoteContext.FLOAT_TOUCH_POS_Y);
        doc.clipRect(0, 0, w, h);
        doc.translate(0, offset);
        RcPaint paint = doc.getRcPaint();
        for (int i = 0; i < count; i++) {
            float top = i * h;
            LocalDate day = today.plusDays(i);
            List<JSONObject> items = lessons.getOrDefault(day.toString(), Collections.emptyList());
            paint.setColor(0xFF303437).commit();
            doc.drawRect(0, top, w, top + h);
            String month = day.getMonthValue() + "/";
            text(doc, month, 30, top + 90, 64, 0xFFFFFFFF);
            Paint dateMeasure = new Paint();
            dateMeasure.setTextSize(64);
            text(doc, String.valueOf(day.getDayOfMonth()), 30 + dateMeasure.measureText(month), top + 90, 64, 0xFFF26763);
            text(doc, i == 0 ? "今天" : i + "天后", 275, top + 75, 25, 0xFFFFCF75);
            text(doc, day.format(DateTimeFormatter.ofPattern("EEEE", Locale.CHINA)) + " · " + items.size() + "节课",
                    30, top + 130, 24, 0xFFBFC1C2);
            float y = top + 188;
            if (items.isEmpty()) text(doc, "当天没有课", 30, y, 28, 0xFFBFC1C2);
            int colorIndex = 0;
            int[] colors = {0xFFFFE6A4, 0xFFFFB9C2, 0xFFAAD8C8, 0xFFAFC9F5};
            for (JSONObject item : items) {
                paint.setColor(colors[colorIndex++ % colors.length]).commit();
                doc.drawCircle(35, y - 10, 7);
                y = wrapped(doc, item.optString("course"), 55, y, 29, 315, 0xFFFFFFFF);
                text(doc, item.optString("startTime") + "–" + item.optString("endTime"), 55, y + 5, 24, 0xFFBFC1C2);
                y = wrapped(doc, item.optString("place"), 55, y + 36, 24, 315, 0xFFBFC1C2) + 28;
            }
        }
        doc.endCanvas();
        // A swipe shrinks the transparent click target to zero, so releasing it cannot open the app.
        doc.startCanvas(new RecordingModifier().width(clickWidth).height(h).onClick(new HostAction(1)));
        doc.endCanvas();
        doc.endBox();
        doc.endRoot();
        byte[] bytes = Arrays.copyOf(doc.buffer(), doc.bufferSize());
        RemoteViews views = new RemoteViews(new RemoteViews.DrawInstructions.Builder(Collections.singletonList(bytes)).build());
        PendingIntent open = PendingIntent.getActivity(context, 0, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(1, open);
        return views;
    }

    private static void text(RemoteComposeWriter doc, String value, float x, float y, float size, int color) {
        doc.getRcPaint().setColor(color).setTextSize(size).setAntiAlias(true).commit();
        doc.drawTextRun(value, 0, value.length(), 0, value.length(), x, y, false);
    }

    private static float wrapped(RemoteComposeWriter doc, String value, float x, float y, float size, float width, int color) {
        Paint measure = new Paint(Paint.ANTI_ALIAS_FLAG);
        measure.setTextSize(size);
        int start = 0;
        while (start < value.length()) {
            int length = Math.max(1, measure.breakText(value, start, value.length(), true, width, null));
            text(doc, value.substring(start, start + length), x, y, size, color);
            start += length;
            y += size * 1.25f;
        }
        return y;
    }
}
