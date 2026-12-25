package app.falseheat.clips

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/** No overlay or persistent UI: an explicit Android text share is the user action.
 * First use, invalid links, revoked consent or unavailable notifications take
 * the ordinary full-screen fallback, where the user can see and control work.
 */
internal fun quickShareLink(action: String?, mimeType: String?, text: String?, consent: Boolean, notifications: Boolean): ClipLink? {
    if (action != Intent.ACTION_SEND || mimeType != "text/plain" || !consent || !notifications) return null
    return (parseSharedClip(text?.take(12000)) as? LinkResult.Accepted)?.link
}

internal fun rememberedDownloadQuality(context: Context): Quality =
    context.getSharedPreferences("preferences", Context.MODE_PRIVATE).getString("download_quality", null)
        ?.let { name -> Quality.entries.firstOrNull { it.name == name } } ?: Quality.AUTO

class ShareDispatchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            if (savedInstanceState != null) return
            val shared = if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain")
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().take(12000) else ""
            val link = quickShareLink(intent.action, intent.type, shared, hasConsent(this), downloadNotificationsAvailable(this))
            if (link != null) {
                val queued = runCatching { ClipQueue.addFromShare(applicationContext, link, rememberedDownloadQuality(this)) }
                if (queued.isSuccess) return
                Toast.makeText(this, "Не удалось поставить в очередь. Повторите.", Toast.LENGTH_SHORT).show()
            }
            // No NEW_TASK/finishAffinity: fallback belongs to the source task.
            startActivity(Intent(this, ShareActivity::class.java).setAction(Intent.ACTION_SEND)
                .setType("text/plain").putExtra(Intent.EXTRA_TEXT, shared))
        } finally {
            // Theme.NoDisplay Activities must finish before onResume.
            finish()
        }
    }
}
