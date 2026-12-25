package app.falseheat.clips.receiver;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

/** Independent synthetic source app for testing the Android share-task back stack. */
public final class SendLinkActivity extends Activity {
    private boolean sent;
    private boolean paused;
    private boolean reported;
    private String targetPackage;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        targetPackage = getIntent().getStringExtra("targetPackage");
        if (targetPackage == null || !targetPackage.matches("app\\.falseheat\\.clips(?:\\.[a-zA-Z0-9]+)?")) { finish(); return; }
        TextView view = new TextView(this);
        view.setText("Klips synthetic source");
        setContentView(view);
    }
    @Override protected void onResume() {
        super.onResume();
        if (targetPackage == null || isFinishing()) return;
        if (!sent) {
            sent = true;
            Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .setComponent(new ComponentName(targetPackage, "app.falseheat.clips.ShareDispatchActivity"))
                .putExtra(Intent.EXTRA_TEXT, "https://www.instagram.com/share/ExampleToken9");
            startActivity(share); // no NEW_TASK: recipient is placed in this source task
        } else if (paused && !reported) {
            reported = true;
            String action = getIntent().getStringExtra("responseAction");
            if (action != null && action.startsWith("app.falseheat.clips.receiver.BACK.")) {
                sendBroadcast(new Intent(action).setPackage(targetPackage));
            }
            if (!getIntent().getBooleanExtra("holdOnReturn", false)) finish();
        }
    }
    @Override protected void onPause() {
        super.onPause();
        paused = true;
    }
}
