package tv.nava.home;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

final class AppLaunchController {
    private final Context context;

    AppLaunchController(Context context) {
        this.context = context;
    }

    boolean launch(Intent primary, Intent fallback) {
        if (tryLaunch(primary) || (fallback != null && tryLaunch(fallback))) return true;
        Toast.makeText(context, "This action is unavailable on this TV", Toast.LENGTH_SHORT).show();
        return false;
    }

    private boolean tryLaunch(Intent intent) {
        Intent request = context instanceof Activity
                ? intent : new Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(request);
            return true;
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            return false;
        }
    }
}
