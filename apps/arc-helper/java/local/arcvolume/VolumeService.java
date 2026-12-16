package local.arcvolume;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ProgressBar;
import android.widget.ImageView;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class VolumeService extends Service {
    private static final String TAG = "ArcVolume";
    private static final String ARC_SETTING = "volume_music_hmdi_arc";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AudioManager audio;
    private WindowManager windows;
    private PowerManager power;
    private SharedPreferences prefs;
    private YamahaWake yamahaWake;
    private VolumeScale volumeScale;
    private LinearLayout panel;
    private int previous = -1;
    private boolean previousMute;
    private boolean wasArc;
    private boolean registered;
    private ContentObserver observer;
    private volatile boolean readingCec;
    private volatile Process cecProcess;
    private int confirmedVolume = -1;
    private boolean confirmedMute;
    private long muteNoticeUntil;
    private boolean muteKeyHeld;
    private boolean routeInitialized;
    private boolean stableArc;
    private boolean pendingArc;
    private boolean routeChangeScheduled;
    private final Runnable commitRoute = () -> {
        routeChangeScheduled = false;
        boolean connected = arcConnected();
        if (connected != pendingArc || connected == stableArc) return;
        stableArc = connected;
        Log.i(TAG, "STATUS arc=" + connected);
        if (power.isInteractive()) showStatus(connected ? "ARC connected" : "ARC unavailable");
    };
    private final Runnable settledFallback = () -> {
        if (!readingCec && arcConnected() && power.isInteractive()) {
            show(volume(), audio.isStreamMute(AudioManager.STREAM_MUSIC), false);
        }
    };

    private final Runnable hide = () -> {
        if (panel != null) {
            try { windows.removeView(panel); } catch (IllegalArgumentException ignored) { }
            panel = null;
        }
    };

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            sample("poll");
            handler.postDelayed(this, power.isInteractive() ? 500 : 2500);
        }
    };

    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) yamahaWake.cancel();
            if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) yamahaWake.start(false);
            handler.postDelayed(() -> sample("broadcast"), 50);
            handler.postDelayed(() -> sample("settled"), 350);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        windows = (WindowManager) getSystemService(WINDOW_SERVICE);
        power = (PowerManager) getSystemService(POWER_SERVICE);
        prefs = getSharedPreferences("arc", 0);
        yamahaWake = new YamahaWake(handler, prefs, power,
                (android.net.wifi.WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE), this::showStatus);
        int initialScale = Build.MANUFACTURER.equalsIgnoreCase("TCL") ? 35 : 32;
        volumeScale = new VolumeScale(prefs.getInt("learnedMaximum", initialScale));
        Log.i(TAG, "Display scale=" + volumeScale.maximum() + "; automatic learning enabled");
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("arc-volume", "ARC volume display", NotificationManager.IMPORTANCE_MIN));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        startForeground(1, new Notification.Builder(this, "arc-volume")
                .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setContentTitle("ARC Volume is enabled")
                .setContentText("Show a large number when soundbar volume changes")
                .setContentIntent(open).setOngoing(true).build());
        observer = new ContentObserver(handler) {
            @Override public void onChange(boolean selfChange) { sample("settings"); }
        };
        getContentResolver().registerContentObserver(Settings.System.getUriFor(ARC_SETTING), false, observer);
        IntentFilter filter = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
        filter.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
        filter.addAction(AudioManager.ACTION_HDMI_AUDIO_PLUG);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(events, filter);
        registered = true;
        sample("start");
        startCecReader();
        yamahaWake.start(false);
        handler.postDelayed(poll, 500);
    }

    private void startCecReader() {
        if (checkSelfPermission("android.permission.READ_LOGS") != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "CEC log permission unavailable; using settled TV volume fallback");
            return;
        }
        readingCec = true;
        final String since = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
        Thread reader = new Thread(() -> {
            Pattern report = Pattern.compile("Report Audio Status>.*src:\\s*5,.*params:\\s*([0-9a-fA-F]{2})");
            Pattern wireReport = Pattern.compile("\\[R\\]\\s*:\\s*<Report Audio Status>\\s*5[0fF]:7[aA]:([0-9a-fA-F]{2})");
            Pattern muteKey = Pattern.compile("User Control Pressed>.*src:\\s*0,\\s*dst:\\s*5,.*params:\\s*(43|65|66)");
            Pattern wireMuteKey = Pattern.compile("\\[S\\]\\s*:\\s*<User Control Pressed>\\s*05:44:(43|65|66)");
            Pattern releaseKey = Pattern.compile("User Control Release(?:d)?>.*src:\\s*0,\\s*dst:\\s*5");
            Pattern wireReleaseKey = Pattern.compile("\\[S\\]\\s*:\\s*<User Control Release(?:d)?>\\s*05:45");
            try {
                // Read names only from buffered HDMI logs; never replay old volume/mute events.
                Process names = new ProcessBuilder("logcat", "-d", "-t", "1500", "-v", "raw",
                        "HdmiCecController:D", "HDMI:D", "*:S").redirectErrorStream(true).start();
                cecProcess = names;
                try (BufferedReader history = new BufferedReader(new InputStreamReader(names.getInputStream()))) {
                    String previousLine, latestName = null;
                    while (readingCec && (previousLine = history.readLine()) != null) {
                        String parsed = CecReceiverName.parse(previousLine);
                        if (parsed != null) latestName = parsed;
                    }
                    if (latestName != null) {
                        final String detected = latestName;
                        handler.post(() -> receiverName(detected));
                    }
                } finally { names.destroy(); }
                if (!readingCec) return;
                Process process = new ProcessBuilder("logcat", "-v", "raw", "-T", since,
                        "HdmiCecController:D", "HDMI:D", "*:S").redirectErrorStream(true).start();
                cecProcess = process;
                if (!readingCec) { process.destroy(); return; }
                Log.i(TAG, "CEC reader started; using confirmed soundbar reports");
                try (BufferedReader input = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while (readingCec && (line = input.readLine()) != null) {
                        String detected = CecReceiverName.parse(line);
                        if (detected != null) handler.post(() -> receiverName(detected));
                        if (muteKey.matcher(line).find() || wireMuteKey.matcher(line).find()) {
                            handler.post(this::muteCommand);
                        } else if (releaseKey.matcher(line).find() || wireReleaseKey.matcher(line).find()) {
                            handler.post(() -> muteKeyHeld = false);
                        }
                        Matcher match = report.matcher(line);
                        String statusHex = null;
                        if (match.find()) statusHex = match.group(1);
                        else {
                            Matcher wireMatch = wireReport.matcher(line);
                            if (wireMatch.find()) statusHex = wireMatch.group(1);
                        }
                        if (statusHex != null) {
                            int status = Integer.parseInt(statusHex, 16);
                            int level = status & 127;
                            boolean muted = (status & 128) != 0;
                            handler.post(() -> confirmedReport(level, muted));
                        }
                    }
                }
            } catch (Exception e) {
                if (readingCec) Log.e(TAG, "CEC reader stopped; falling back to settled TV volume", e);
            } finally {
                readingCec = false;
                if (cecProcess != null) cecProcess.destroy();
            }
        }, "ARC-CEC-volume");
        reader.setDaemon(true);
        reader.start();
    }

    private void receiverName(String name) {
        SharedPreferences.Editor edit = prefs.edit().putString("soundbarName", name);
        if (!name.contains("RX-V473")) {
            edit.putBoolean("yamahaWakeEnabled", false);
            yamahaWake.cancel();
        }
        if (name.startsWith("AVR-")) edit.putBoolean("cecPercent", true);
        edit.apply();
        Log.i(TAG, "CEC receiver name=" + name);
    }

    private void confirmedReport(int level, boolean muted) {
        if (level > 100) return; // CEC 127 means an unknown volume, not a number to display.
        confirmedVolume = level;
        confirmedMute = muted;
        if (!prefs.getBoolean("cecPercent", false) && !muted && volumeScale.observe(level)) {
            prefs.edit().putInt("learnedMaximum", volumeScale.maximum()).apply();
            Log.i(TAG, "Learned display maximum=" + volumeScale.maximum());
        }
        Log.i(TAG, "CEC confirmed volume=" + level + " mute=" + muted);
        // CEC can report soundbar volume even when Android does not expose an ARC output.
        if (power.isInteractive() && SystemClock.uptimeMillis() >= muteNoticeUntil) {
            render(level, muted, false, null, true);
        }
    }

    private void muteCommand() {
        if (muteKeyHeld) return;
        muteKeyHeld = true;
        muteNoticeUntil = SystemClock.uptimeMillis() + 3000;
        // This TV/soundbar pair was observed reporting false even after mute toggles.
        // Do not invent a mute state from a toggle whose starting state is unknown.
        prefs.edit().putBoolean("muteFeedbackUncertain", true).apply();
        Log.i(TAG, "STATUS mute/unmute command sent; actual mute state unconfirmed");
        if (arcConnected() && power.isInteractive()) showStatus("Mute / unmute");
    }

    private boolean arcConnected() {
        for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (device.getType() == AudioDeviceInfo.TYPE_HDMI_ARC) return true;
        }
        return false;
    }

    private void observeRoute(boolean connected) {
        if (!routeInitialized) {
            routeInitialized = true;
            stableArc = connected;
            return;
        }
        if (connected == stableArc) {
            handler.removeCallbacks(commitRoute);
            routeChangeScheduled = false;
        } else if (!routeChangeScheduled || pendingArc != connected) {
            handler.removeCallbacks(commitRoute);
            pendingArc = connected;
            routeChangeScheduled = true;
            handler.postDelayed(commitRoute, 1500);
        }
    }

    private int volume() {
        // AudioManager reflects the live route and avoids Settings' delayed persistence.
        return audio.getStreamVolume(AudioManager.STREAM_MUSIC);
    }

    private void sample(String source) {
        try {
            boolean arc = arcConnected();
            int level = volume();
            boolean muted = audio.isStreamMute(AudioManager.STREAM_MUSIC);
            observeRoute(arc);
            if (previous < 0 || wasArc != arc || previous != level || previousMute != muted) {
                Log.i(TAG, "sample source=" + source + " arc=" + arc + " volume=" + level
                        + " max=" + audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        + " setting=" + Settings.System.getInt(getContentResolver(), ARC_SETTING, -1)
                        + " mute=" + muted);
            }
            if (!readingCec && arc && wasArc && previous >= 0 && (previous != level || previousMute != muted)
                    && power.isInteractive()) {
                handler.removeCallbacks(settledFallback);
                handler.postDelayed(settledFallback, 650);
            }
            if ((!arc && wasArc) || !power.isInteractive()) hide.run();
            previous = level;
            previousMute = muted;
            wasArc = arc;
        } catch (RuntimeException e) {
            Log.e(TAG, "Cannot read volume", e);
        }
    }

    private void show(int level, boolean muted, boolean demo) {
        render(level, muted, demo, null, false);
    }

    private void showStatus(String message) {
        render(confirmedVolume >= 0 ? confirmedVolume : volume(), confirmedMute, false, message, false);
    }

    private void render(int level, boolean muted, boolean demo, String statusMessage, boolean cecVolume) {
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "Overlay permission is missing");
            return;
        }
        int target = Math.max(0, Math.min(100, level));
        boolean cecPercent = prefs.getBoolean("cecPercent", false);
        int displayNumber = cecPercent ? target : volumeScale.display(target);
        boolean muteNotice = "Mute / unmute".equals(statusMessage);
        hide.run();
        handler.removeCallbacks(hide);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(dp(26), dp(10), dp(26), dp(14));
        if (statusMessage != null) panel.setMinimumWidth(dp(320));
        if (muteNotice) {
            panel.setPadding(dp(26), dp(22), dp(26), dp(22));
            panel.setMinimumWidth(dp(244));
        }
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.argb(225, 14, 19, 28));
        background.setCornerRadius(dp(18));
        panel.setBackground(background);
        TextView caption = new TextView(this);
        String soundbarName = prefs.getString("soundbarName", "Soundbar");
        caption.setText(soundbarName + (demo ? " · TEST" : ""));
        caption.setTextColor(Color.rgb(185, 201, 223));
        caption.setTextSize(muteNotice ? 13 : 14);
        caption.setGravity(muteNotice ? Gravity.LEFT : Gravity.CENTER);
        panel.addView(caption, new LinearLayout.LayoutParams(
                muteNotice ? LinearLayout.LayoutParams.MATCH_PARENT : LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView number = new TextView(this);
        number.setText(muteNotice ? "Mute toggled" : statusMessage != null ? statusMessage : muted ? "MUTE"
                : String.valueOf(displayNumber) + (cecPercent ? "%" : ""));
        number.setTextColor(Color.WHITE);
        number.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        number.setTextSize(statusMessage != null ? 22 : muted ? 56 : prefs.getInt("size", 112));
        if (statusMessage != null) number.setSingleLine(true);
        if (muteNotice) {
            number.setTextSize(23);
            number.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        number.setIncludeFontPadding(false);
        number.setGravity(Gravity.CENTER);
        if (muteNotice) {
            LinearLayout message = new LinearLayout(this);
            message.setGravity(Gravity.CENTER_VERTICAL);
            ImageView speaker = new ImageView(this);
            speaker.setImageResource(getResources().getIdentifier("speaker_muted", "drawable", getPackageName()));
            speaker.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams iconLayout = new LinearLayout.LayoutParams(dp(30), dp(30));
            iconLayout.rightMargin = dp(12);
            message.addView(speaker, iconLayout);
            message.addView(number);
            LinearLayout.LayoutParams messageLayout = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            messageLayout.topMargin = dp(16);
            panel.addView(message, messageLayout);
        } else panel.addView(number);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(muted ? 0 : target);
        bar.setProgressTintList(ColorStateList.valueOf(Color.rgb(111, 218, 240)));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Color.rgb(65, 76, 91)));
        bar.setContentDescription(muted ? "Muted" : "Volume " + level + " out of 100");
        LinearLayout.LayoutParams barLayout = new LinearLayout.LayoutParams(dp(200), dp(10));
        barLayout.topMargin = dp(14);
        barLayout.bottomMargin = dp(5);
        if (statusMessage == null) panel.addView(bar, barLayout);
        TextView state = new TextView(this);
        boolean connected = arcConnected();
        state.setText(muteNotice
                ? "Unconfirmed"
                : cecVolume ? "HDMI-CEC volume"
                : connected ? "HDMI ARC" : "HDMI ARC not connected");
        state.setTextColor(connected || cecVolume ? Color.rgb(148, 222, 187) : Color.rgb(230, 190, 130));
        state.setTextSize(14);
        state.setGravity(Gravity.CENTER);
        state.setPadding(0, dp(10), 0, 0);
        if (muteNotice) {
            state.setTextColor(Color.rgb(184, 194, 208));
            state.setTextSize(12);
            state.setGravity(Gravity.LEFT);
            state.setPadding(0, 0, 0, 0);
            LinearLayout uncertainty = new LinearLayout(this);
            uncertainty.setGravity(Gravity.CENTER_VERTICAL);
            ImageView help = new ImageView(this);
            help.setImageResource(getResources().getIdentifier("status_unconfirmed", "drawable", getPackageName()));
            help.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams helpLayout = new LinearLayout.LayoutParams(dp(13), dp(13));
            helpLayout.rightMargin = dp(5);
            uncertainty.addView(help, helpLayout);
            uncertainty.addView(state);
            LinearLayout.LayoutParams uncertaintyLayout = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            uncertaintyLayout.topMargin = dp(13);
            panel.addView(uncertainty, uncertaintyLayout);
        } else panel.addView(state);
        int corner = prefs.getInt("corner", 0);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                android.graphics.PixelFormat.TRANSLUCENT);
        params.gravity = (corner < 2 ? Gravity.BOTTOM : Gravity.TOP)
                | (corner % 2 == 0 ? Gravity.RIGHT : Gravity.LEFT);
        params.x = dp(48);
        params.y = dp(44);
        params.setTitle("ARC Volume Overlay");
        try {
            windows.addView(panel, params);
            Log.i(TAG, "SHOW volume=" + level + " display=" + displayNumber + " scale=" + volumeScale.maximum() + " mute=" + muted + " demo=" + demo + " status=" + statusMessage);
            handler.postDelayed(hide, 3000);
        } catch (RuntimeException e) {
            panel = null;
            Log.e(TAG, "Cannot show overlay", e);
        }
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (!prefs.getBoolean("enabled", true)) { stopSelf(); return START_NOT_STICKY; }
        if (intent != null && intent.getBooleanExtra("wakeCheck", false)) yamahaWake.start(true);
        else if (intent != null && intent.getBooleanExtra("wakeChanged", false)) yamahaWake.start(false);
        if (intent != null && intent.getBooleanExtra("mutePreview", false)) {
            showStatus("Mute / unmute");
        } else if (intent != null && intent.getBooleanExtra("statusPreview", false)) {
            showStatus(arcConnected() ? "ARC connected" : "ARC unavailable");
        } else if (intent != null && intent.getBooleanExtra("demo", false)) {
            show(confirmedVolume >= 0 ? confirmedVolume : volume(),
                    confirmedVolume >= 0 ? confirmedMute : audio.isStreamMute(AudioManager.STREAM_MUSIC), true);
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        if (yamahaWake != null) yamahaWake.close();
        readingCec = false;
        if (cecProcess != null) cecProcess.destroy();
        handler.removeCallbacksAndMessages(null);
        hide.run();
        if (observer != null) getContentResolver().unregisterContentObserver(observer);
        if (registered) unregisterReceiver(events);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
