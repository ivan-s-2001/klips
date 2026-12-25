package app.falseheat.clips

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import kotlin.math.abs
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Native fullscreen playback of a saved Klips content URI only. */
class PlayerActivity : ComponentActivity() {
    private var videoView: VideoView? = null
    private var savedPosition = 0
    private var selectedId by mutableStateOf<String?>(null)
    private var orderedIds by mutableStateOf<List<String>>(emptyList())

    internal val currentClipId: String? get() = selectedId
    private fun navigate(direction: Int): Boolean {
        val current = selectedId ?: return false
        val next = adjacentGalleryId(orderedIds, current, direction) ?: return false
        videoView?.stopPlayback()
        savedPosition = 0
        selectedId = next
        return true
    }
    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        savedPosition = savedInstanceState?.getInt("position") ?: 0
        selectedId = savedInstanceState?.getString("selected_id") ?: intent.getStringExtra("id")
        val query = intent.getStringExtra("query").orEmpty().take(100)
        val sort = runCatching { VideoSort.valueOf(intent.getStringExtra("sort").orEmpty()) }.getOrDefault(VideoSort.NEWEST)
        val filter = runCatching { GalleryFilter.valueOf(intent.getStringExtra("filter").orEmpty()) }.getOrDefault(GalleryFilter.ALL)
        setContent {
            KlipsTheme {
                var record by remember { mutableStateOf<ClipRecord?>(null) }
                LaunchedEffect(Unit) {
                    val ids = withContext(Dispatchers.IO) {
                        filteredGalleryVideos(ClipStore.get(applicationContext).all(), query, sort, filter).map { it.id }
                    }
                    val current = selectedId
                    orderedIds = if (current != null && current !in ids) listOf(current) else ids
                }
                LaunchedEffect(selectedId) {
                    record = null
                    record = withContext(Dispatchers.IO) { selectedId?.let { ClipStore.get(applicationContext).find(it) }?.takeIf { it.state == ClipState.DONE } }
                    if (record?.uri == null) finish()
                }
                val row = record
                Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().semantics {
                    contentDescription = row?.displayTitle ?: "Видео"
                    customActions = buildList {
                        if (selectedId?.let { adjacentGalleryId(orderedIds, it, -1) } != null)
                            add(CustomAccessibilityAction("Предыдущее видео") { navigate(-1) })
                        if (selectedId?.let { adjacentGalleryId(orderedIds, it, 1) } != null)
                            add(CustomAccessibilityAction("Следующее видео") { navigate(1) })
                    }
                }) {
                    row?.uri?.let { address ->
                        key(address) {
                        AndroidView(
                            factory = { context ->
                                VideoView(context).also { view ->
                                    videoView = view
                                    val controller = MediaController(context)
                                    controller.setAnchorView(view)
                                    view.setMediaController(controller)
                                    val density = context.resources.displayMetrics.density
                                    val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
                                        override fun onDown(e: MotionEvent): Boolean = true
                                        override fun onSingleTapUp(e: MotionEvent): Boolean {
                                            if (controller.isShowing) controller.hide() else controller.show()
                                            return true
                                        }
                                        override fun onFling(first: MotionEvent?, last: MotionEvent, vx: Float, vy: Float): Boolean {
                                            val start = first ?: return false
                                            val dx = last.x - start.x
                                            val dy = last.y - start.y
                                            return abs(dx) >= 80 * density && abs(dx) > abs(dy) * 1.5f &&
                                                abs(vx) >= 100 * density && navigate(if(dx < 0) 1 else -1)
                                        }
                                    })
                                    view.setOnTouchListener { _, event -> gestures.onTouchEvent(event) }
                                    view.setVideoURI(Uri.parse(address))
                                    view.setOnPreparedListener {
                                        if (savedPosition > 0) view.seekTo(savedPosition)
                                        view.start()
                                    }
                                    view.setOnErrorListener { _, _, _ ->
                                        Toast.makeText(context, "Видео не воспроизводится в Клипсе.", Toast.LENGTH_SHORT).show()
                                        ClipGallery.open(context, Uri.parse(address))
                                        finish()
                                        true
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                            onRelease = { view -> view.stopPlayback(); if (videoView === view) videoView = null }
                        )
                        }
                        FlowRow(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(KlipsSpace.gutter),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(KlipsSpace.smallGap)) {
                            Surface(color = Color.Black.copy(alpha = .7f), shape = KlipsShapes.pill) {
                                TextButton(onClick = ::finish) { Text("Закрыть", color = Color.White) }
                            }
                            KlipsPillButton(onClick = { videoView?.pause(); ClipGallery.share(this@PlayerActivity, Uri.parse(address)) }) {
                                Text(if (row?.silent == true) "Поделиться без звука" else "Поделиться")
                            }
                        }
                    }
                }
            }
        }
    }
    override fun onPause() {
        savedPosition = videoView?.currentPosition ?: savedPosition
        videoView?.pause()
        super.onPause()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("position", videoView?.currentPosition ?: savedPosition)
        outState.putString("selected_id", selectedId)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() { videoView?.stopPlayback(); videoView = null; super.onDestroy() }

    companion object {
        internal fun open(context: Context, id: String, query: String = "", sort: VideoSort = VideoSort.NEWEST,
            filter: GalleryFilter = GalleryFilter.ALL) {
            context.startActivity(Intent(context, PlayerActivity::class.java).putExtra("id", id)
                .putExtra("query", query).putExtra("sort", sort.name).putExtra("filter", filter.name))
        }
    }
}
