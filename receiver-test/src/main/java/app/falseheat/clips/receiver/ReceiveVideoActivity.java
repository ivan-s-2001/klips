package app.falseheat.clips.receiver;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;

/** Installed only on the disposable test emulator, with no external media permission. */
public final class ReceiveVideoActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Intent incoming = getIntent();
        String action = incoming.getStringExtra("responseAction");
        String target = incoming.getStringExtra("responsePackage");
        // The real system chooser cannot be given test-only extras. For the
        // isolated x86 audit, report the actual received URI to its test app.
        if (action == null && target == null && Intent.ACTION_SEND.equals(incoming.getAction())) {
            action = "app.falseheat.clips.receiver.RESULT.NOTIFICATION";
            target = "app.falseheat.clips.x86audit";
        }
        if (action == null || !action.startsWith("app.falseheat.clips.receiver.RESULT.") ||
                !("app.falseheat.clips.debug".equals(target) || "app.falseheat.clips".equals(target) || "app.falseheat.clips.x86audit".equals(target))) {
            finish();
            return;
        }
        boolean granted = false, audio = false, video = false;
        String error = "";
        Uri uri = null;
        MediaExtractor extractor = new MediaExtractor();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                uri = incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            } else {
                @SuppressWarnings("deprecation") Uri old = incoming.getParcelableExtra(Intent.EXTRA_STREAM);
                uri = old;
            }
            if (!Intent.ACTION_SEND.equals(incoming.getAction()) || !"video/mp4".equals(incoming.getType()) ||
                    uri == null || !"content".equals(uri.getScheme())) throw new IllegalArgumentException("Invalid media share");
            granted = (incoming.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0 &&
                    checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED;
            extractor.setDataSource(this, uri, null);
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime != null) {
                    video |= mime.startsWith("video/");
                    audio |= mime.startsWith("audio/");
                }
            }
        } catch (Exception ex) {
            error = ex.getClass().getSimpleName();
        } finally {
            extractor.release();
        }
        Intent result = new Intent(action).setPackage(target)
                .putExtra("granted", granted).putExtra("video", video).putExtra("audio", audio)
                .putExtra("receiverUid", Process.myUid()).putExtra("error", error)
                .putExtra("uri", uri == null ? null : uri.toString());
        sendBroadcast(result);
        finish();
    }
}
