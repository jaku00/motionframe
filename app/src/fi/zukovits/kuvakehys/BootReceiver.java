package fi.zukovits.kuvakehys;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the app after a reboot or an update. Other apps cannot trigger it with a made-up broadcast. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String a = i == null ? null : i.getAction();
        // both are protected broadcasts: only the system can send them
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) return;
        MotionService.start(c);
        Intent s = new Intent(c, SlideshowActivity.class);
        s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(s);
    }
}
