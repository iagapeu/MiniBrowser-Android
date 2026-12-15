package kr.archikhc.minibrowser;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the browser when the tablet starts (or after an update of the app). */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            Prefs p = Prefs.load(ctx);
            if (!p.bootStart) return;
            Intent i = new Intent(ctx, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            i.putExtra("boot", true);
            ctx.startActivity(i);
        } catch (Exception ignored) {
            // Android 10+ blocks this without the "display over other apps" permission.
        }
    }
}
