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

internal enum class IncomingShareMode(val label: String) {
    IMMEDIATE("Сразу поделиться"), BACKGROUND("Загрузка в фоне")
}

internal object IncomingSharePrefs {
    fun get(context: Context): IncomingShareMode =
        context.getSharedPreferences("preferences", Context.MODE_PRIVATE).getString("incoming_share_mode", null)
            ?.let { name -> IncomingShareMode.entries.firstOrNull { it.name == name } } ?: IncomingShareMode.IMMEDIATE
    fun set(context: Context, mode: IncomingShareMode) {
        context.getSharedPreferences("preferences", Context.MODE_PRIVATE).edit().putString("incoming_share_mode", mode.name).apply()
    }
}

/** Routing is independent of UI and never opts into a background window launch. */
internal enum class IncomingShareRoute { MANUAL, VISIBLE_AUTO, BACKGROUND }
internal fun incomingShareRoute(action: String?, mimeType: String?, text: String?, consent: Boolean,
    notifications: Boolean, mode: IncomingShareMode): IncomingShareRoute {
    if (action != Intent.ACTION_SEND || mimeType != "text/plain" || !consent ||
        (parseSharedClip(text?.take(12000)) !is LinkResult.Accepted)) return IncomingShareRoute.MANUAL
    return if (mode == IncomingShareMode.IMMEDIATE) IncomingShareRoute.VISIBLE_AUTO
        else if (notifications) IncomingShareRoute.BACKGROUND else IncomingShareRoute.MANUAL
}

/** Conservative foreground rule shared by Activity and unit test. */
internal fun canAutoOpenShare(allowed: Boolean, resumed: Boolean, focused: Boolean, unlocked: Boolean,
    interactive: Boolean, ready: Boolean, silent: Boolean): Boolean =
    allowed && resumed && focused && unlocked && interactive && ready && !silent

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
            val route = incomingShareRoute(intent.action, intent.type, shared, hasConsent(this),
                downloadNotificationsAvailable(this), IncomingSharePrefs.get(this))
            var queuedId: String? = null
            if (route != IncomingShareRoute.MANUAL) {
                val link = (parseSharedClip(shared) as LinkResult.Accepted).link
                val queued = runCatching {
                    ClipQueue.addFromShare(applicationContext, link, rememberedDownloadQuality(this),
                        requireNotifications = route == IncomingShareRoute.BACKGROUND)
                }
                if (queued.isSuccess) {
                    if (route == IncomingShareRoute.BACKGROUND) return
                    queuedId = queued.getOrThrow()
                } else Toast.makeText(this, "Не удалось поставить в очередь. Повторите.", Toast.LENGTH_SHORT).show()
            }
            // In the default visible mode, the already queued ID is passed to the
            // ordinary Activity. Rotation/process recreation cannot enqueue it twice.
            // No NEW_TASK/finishAffinity: source task stays underneath.
            startActivity(Intent(this, ShareActivity::class.java).setAction(Intent.ACTION_SEND)
                .setType("text/plain").putExtra(Intent.EXTRA_TEXT, shared).putExtra("queued_id", queuedId))
        } finally {
            // Theme.NoDisplay Activities must finish before onResume.
            finish()
        }
    }
}
