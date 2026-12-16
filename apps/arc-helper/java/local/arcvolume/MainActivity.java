package local.arcvolume;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private TextView status;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("arc", 0);
        if (getIntent().getBooleanExtra("backup_settings", false)) {
            try {
                prefs.edit().commit();
                org.json.JSONObject values = new org.json.JSONObject(prefs.getAll());
                java.io.File file = new java.io.File(getExternalFilesDir(null), "settings-backup.json");
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
                    out.write(values.toString().getBytes("UTF-8"));
                }
                android.util.Log.i("YamahaWake", "SETTINGS backup complete");
            } catch (Exception e) { android.util.Log.e("YamahaWake", "Settings backup failed", e); }
            finish(); return;
        }
        if (getIntent().getBooleanExtra("restore_settings", false)) {
            try {
                java.io.File file = new java.io.File(getExternalFilesDir(null), "settings-backup.json");
                byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
                org.json.JSONObject values = new org.json.JSONObject(new String(bytes, "UTF-8"));
                SharedPreferences.Editor edit = prefs.edit();
                java.util.Iterator<String> keys = values.keys();
                while (keys.hasNext()) {
                    String key = keys.next(); Object value = values.get(key);
                    if (value instanceof Boolean) edit.putBoolean(key, (Boolean) value);
                    else if (value instanceof Integer) edit.putInt(key, (Integer) value);
                    else if (value instanceof Long) edit.putLong(key, (Long) value);
                    else if (value instanceof Number) edit.putFloat(key, ((Number)value).floatValue());
                    else if (value instanceof String) edit.putString(key, (String) value);
                }
                if (!edit.commit()) throw new java.io.IOException("Settings restore failed");
                android.util.Log.i("YamahaWake", "SETTINGS restore complete");
            } catch (Exception e) { android.util.Log.e("YamahaWake", "Settings restore failed", e); }
        }
        String receiverHost = getIntent().getStringExtra("yamaha_host");
        String receiverIdentity = getIntent().getStringExtra("yamaha_identity");
        if (YamahaDiscovery.validIdentity(receiverIdentity)) {
            prefs.edit().putString("yamahaIdentity", receiverIdentity).apply();
        }
        if (receiverHost != null && YamahaClient.validHost(receiverHost)) {
            prefs.edit().putString("yamahaHost", receiverHost)
                    .putBoolean("yamahaWakeEnabled", true).apply();
        }
        if (getIntent().getBooleanExtra("rediscover", false)) prefs.edit().remove("yamahaHost").apply();
        String soundbarName = getIntent().getStringExtra("soundbar_name");
        if (soundbarName != null && !soundbarName.trim().isEmpty()) {
            prefs.edit().putString("soundbarName", soundbarName.trim()).apply();
        }
        if (getIntent().hasExtra("yamaha_wake_enabled")) {
            prefs.edit().putBoolean("yamahaWakeEnabled", getIntent().getBooleanExtra("yamaha_wake_enabled", false)).apply();
        }
        if (getIntent().hasExtra("cec_percent")) {
            prefs.edit().putBoolean("cecPercent", getIntent().getBooleanExtra("cec_percent", false)).apply();
        }
        if (getIntent().getBooleanExtra("preview", false)) {
            startOverlay(true);
            finish();
            return;
        }
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(32), dp(15), dp(32), dp(12));
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.setBackgroundColor(Color.rgb(18, 25, 36));
        TextView title = new TextView(this);
        title.setText("ARC Volume");
        title.setTextSize(30);
        title.setTextColor(Color.WHITE);
        layout.addView(title);
        status = new TextView(this);
        status.setTextSize(16);
        status.setTextColor(Color.LTGRAY);
        status.setPadding(0, 12, 0, 14);
        layout.addView(status);
        button(layout, "Enable helper & show test", () -> {
            prefs.edit().putBoolean("enabled", true).apply();
            startOverlay(true);
            refresh();
        });
        button(layout, "Number size: change", () -> {
            int size = prefs.getInt("size", 112);
            prefs.edit().putInt("size", size == 88 ? 112 : size == 112 ? 144 : 88).apply();
            startOverlay(true);
            refresh();
        });
        button(layout, "Show ARC connection", () -> {
            if (Settings.canDrawOverlays(this)) {
                startForegroundService(new Intent(this, VolumeService.class).putExtra("statusPreview", true));
            } else startOverlay(false);
        });
        button(layout, "Position: change corner", () -> {
            prefs.edit().putInt("corner", (prefs.getInt("corner", 0) + 1) % 4).apply();
            startOverlay(true);
            refresh();
        });
        button(layout, "Disable helper & auto start", () -> {
            prefs.edit().putBoolean("enabled", false).apply();
            stopService(new Intent(this, VolumeService.class));
            refresh();
        });
        if (prefs.getString("soundbarName", "").contains("RX-V473")) {
        button(layout, "Receiver wake: toggle", () -> {
            prefs.edit().putBoolean("yamahaWakeEnabled", !prefs.getBoolean("yamahaWakeEnabled", false)).apply();
            if (Settings.canDrawOverlays(this)) startForegroundService(new Intent(this, VolumeService.class)
                    .putExtra("wakeChanged", true));
            refresh();
        });
        button(layout, "Check receiver power now", () -> {
            if (Settings.canDrawOverlays(this)) startForegroundService(new Intent(this, VolumeService.class)
                    .putExtra("wakeCheck", true));
        });
        button(layout, "Find receiver again", () -> {
            prefs.edit().remove("yamahaHost").apply();
            if (Settings.canDrawOverlays(this)) startForegroundService(new Intent(this, VolumeService.class)
                    .putExtra("wakeCheck", true));
        });
        }
        button(layout, "Return to TV", this::finish);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(layout, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        if (prefs.getBoolean("enabled", true)) startOverlay(false);
        refresh();
    }

    private void button(LinearLayout layout, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setPadding(dp(16), dp(8), dp(16), dp(8));
        button.setOnClickListener(view -> action.run());
        int availableWidth = getResources().getDisplayMetrics().widthPixels - dp(64);
        int width = Math.max(1, Math.min(dp(360), availableWidth));
        layout.addView(button, new LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void startOverlay(boolean demo) {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        Intent intent = new Intent(this, VolumeService.class);
        intent.putExtra("demo", demo);
        intent.putExtra("statusPreview", getIntent().getBooleanExtra("statusPreview", false));
        intent.putExtra("mutePreview", getIntent().getBooleanExtra("mutePreview", false));
        intent.putExtra("wakeCheck", getIntent().getBooleanExtra("wake_check", false));
        intent.putExtra("wakeChanged", getIntent().hasExtra("yamaha_host"));
        startForegroundService(intent);
    }

    private void refresh() {
        String[] corners = {"bottom right", "bottom left", "top right", "top left"};
        status.setText((prefs.getBoolean("enabled", true) ? "Enabled" : "Disabled")
                + "  ·  " + prefs.getInt("size", 112) + " sp  ·  "
                + corners[prefs.getInt("corner", 0)]
                + "\n" + prefs.getString("soundbarName", "Audio system")
                + (prefs.getBoolean("yamahaWakeEnabled", false) ? " · Yamaha wake enabled" : " · CEC volume display"));
    }
}
