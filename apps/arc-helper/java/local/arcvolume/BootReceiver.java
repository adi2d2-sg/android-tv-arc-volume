package local.arcvolume;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (context.getSharedPreferences("arc", 0).getBoolean("enabled", true)
                && Settings.canDrawOverlays(context)) {
            context.startForegroundService(new Intent(context, VolumeService.class));
        }
    }
}
