package com.luolit.app.widget;
import android.content.Context;
import org.json.JSONObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
final class WidgetSnapshot {
    static String read(Context context) {
        try {
            String raw = new String(Files.readAllBytes(new File(context.getFilesDir(), "snapshot.json").toPath()), StandardCharsets.UTF_8);
            return new JSONObject(raw).getJSONObject("data").toString();
        } catch (Exception e) { return ""; }
    }
}
