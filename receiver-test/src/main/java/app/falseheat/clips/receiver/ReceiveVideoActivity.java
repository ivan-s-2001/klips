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
import java.util.ArrayList;

/** Installed only on the disposable test emulator, with no external media permission. */
public final class ReceiveVideoActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Intent incoming = getIntent();
        String action = incoming.getStringExtra("responseAction");
        String target = incoming.getStringExtra("responsePackage");
        // The real system chooser cannot be given test-only extras. For the
        // isolated x86 audit, report the actual received URI to its test app.
        if (action == null && target == null && (Intent.ACTION_SEND.equals(incoming.getAction()) || Intent.ACTION_SEND_MULTIPLE.equals(incoming.getAction()))) {
            action = Intent.ACTION_SEND_MULTIPLE.equals(incoming.getAction()) ? "app.falseheat.clips.receiver.RESULT.MULTIPLE" : "app.falseheat.clips.receiver.RESULT.NOTIFICATION";
            target = "app.falseheat.clips.x86audit";
        }
        if (action == null || !action.startsWith("app.falseheat.clips.receiver.RESULT.") ||
                !("app.falseheat.clips.debug".equals(target) || "app.falseheat.clips".equals(target) || "app.falseheat.clips.x86audit".equals(target))) {
            finish();
            return;
        }
        boolean granted = true, audio = true, video = true;
        String error = "";
        Uri uri = null;
        int mediaCount = 0;
        try {
            ArrayList<Uri> uris = new ArrayList<>();
            boolean multiple = Intent.ACTION_SEND_MULTIPLE.equals(incoming.getAction());
            if (multiple) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ArrayList<Uri> streams = incoming.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri.class);
                    if (streams != null) uris.addAll(streams);
                } else {
                    @SuppressWarnings("deprecation") ArrayList<Uri> streams = incoming.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                    if (streams != null) uris.addAll(streams);
                }
            } else if (Intent.ACTION_SEND.equals(incoming.getAction())) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) uri = incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
                else {
                    @SuppressWarnings("deprecation") Uri old = incoming.getParcelableExtra(Intent.EXTRA_STREAM);
                    uri = old;
                }
                if (uri != null) uris.add(uri);
            }
            if (!"video/mp4".equals(incoming.getType()) || uris.isEmpty() || (multiple && uris.size() < 2)) throw new IllegalArgumentException("Invalid media share");
            uri = uris.get(0);
            for (Uri item : uris) {
                if (item == null || !"content".equals(item.getScheme())) throw new IllegalArgumentException("Invalid media URI");
                granted &= (incoming.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0 &&
                        checkUriPermission(item, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED;
                MediaExtractor extractor = new MediaExtractor();
                try {
                    extractor.setDataSource(this, item, null);
                    boolean itemAudio = false, itemVideo = false;
                    for (int i = 0; i < extractor.getTrackCount(); i++) {
                        String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                        if (mime != null) {
                            itemVideo |= mime.startsWith("video/");
                            itemAudio |= mime.startsWith("audio/");
                        }
                    }
                    audio &= itemAudio;
                    video &= itemVideo;
                    mediaCount++;
                } finally { extractor.release(); }
            }
        } catch (Exception ex) {
            error = ex.getClass().getSimpleName();
            granted = false; audio = false; video = false;
        }
        Intent result = new Intent(action).setPackage(target)
                .putExtra("granted", granted).putExtra("video", video).putExtra("audio", audio)
                .putExtra("mediaCount", mediaCount).putExtra("receiverUid", Process.myUid()).putExtra("error", error)
                .putExtra("uri", uri == null ? null : uri.toString());
        sendBroadcast(result);
        finish();
    }
}
