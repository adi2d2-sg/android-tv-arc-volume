package local.arcvolume;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.PowerManager;
import android.util.Log;
import android.net.wifi.WifiManager;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One bounded recovery window per TV wake; stops once power-on is confirmed. */
final class YamahaWake {
    interface Notice { void show(String text); }
    private final Handler handler;
    private final SharedPreferences prefs;
    private final PowerManager power;
    private final Notice notice;
    private final WifiManager wifi;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile int generation;
    private volatile boolean destroyed;
    private String lastState = "Not checked";
    YamahaWake(Handler handler, SharedPreferences prefs, PowerManager power, WifiManager wifi, Notice notice) {
        this.handler = handler; this.prefs = prefs; this.power = power; this.notice = notice;
        this.wifi = wifi;
    }
    String state() { return lastState; }
    void start(boolean immediate) {
        cancel();
        if (!prefs.getBoolean("yamahaWakeEnabled", false) || !power.isInteractive()) return;
        String host = prefs.getString("yamahaHost", "");
        if (!YamahaDiscovery.validIdentity(prefs.getString("yamahaIdentity", ""))) {
            lastState = "Receiver identity missing"; return;
        }
        final int run = generation;
        lastState = "Waiting for receiver startup";
        Log.i("YamahaWake", "START host=" + host + " delayMs=" + (immediate ? 0 : 20000));
        handler.postDelayed(() -> check(run, host, 0), immediate ? 0 : 20000);
    }
    void cancel() { generation++; }
    private boolean active(int run) {
        return !destroyed && run == generation && power.isInteractive()
                && prefs.getBoolean("yamahaWakeEnabled", false);
    }
    private void check(int run, String host, int attempt) {
        if (!active(run)) return;
        worker.execute(() -> {
            String result;
            WifiManager.MulticastLock lock = null;
            try {
                if (!active(run)) return;
                if (wifi != null) { lock = wifi.createMulticastLock("yamaha-discovery"); lock.acquire(); }
                String foundHost = YamahaDiscovery.resolve(prefs.getString("yamahaIdentity", ""),
                        prefs.getString("yamahaHost", host));
                if (!active(run)) return;
                prefs.edit().putString("yamahaHost", foundHost).apply();
                Log.i("YamahaWake", "IDENTITY verified host=" + foundHost);
                YamahaClient client = new YamahaClient(foundHost);
                String state = client.power();
                Log.i("YamahaWake", "POWER state=" + state + " attempt=" + (attempt + 1));
                if ("Standby".equals(state)) {
                    if (!active(run)) return;
                    if (attempt < 3) {
                        client.powerOn();
                        Log.i("YamahaWake", "POWER_ON sent");
                        result = "Waking receiver";
                    } else result = "Receiver still in standby";
                } else result = "Receiver on";
            } catch (Exception error) {
                Log.w("YamahaWake", "CHECK failed attempt=" + (attempt + 1), error);
                result = "Receiver unreachable";
            } finally { if (lock != null && lock.isHeld()) lock.release(); }
            final String observed = result;
            handler.post(() -> {
                if (!active(run)) return;
                lastState = observed;
                if ("Receiver on".equals(observed)) {
                    Log.i("YamahaWake", "VERIFIED receiver on; recovery window ended");
                    notice.show(observed);
                } else if (attempt < 3) {
                    if ("Waking receiver".equals(observed)) notice.show(observed);
                    handler.postDelayed(() -> check(run, host, attempt + 1), 5000);
                } else {
                    lastState = "Receiver power not confirmed";
                    notice.show(lastState);
                    Log.w("YamahaWake", "STOP receiver power not confirmed after 4 checks");
                }
            });
        });
    }
    void close() { destroyed = true; cancel(); worker.shutdownNow(); }
}
