package app.falseheat.clips

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Local video viewer, vertical page snap. Only the settled page owns a VideoView.
 * Adjacent pages display thumbnails during drag, never a second playing decoder. */
class PlayerActivity : ComponentActivity() {
    private var videoView: VideoView? = null
    private var selectedId by mutableStateOf<String?>(null)
    private var savedPosition = 0
    private var userPaused by mutableStateOf(false)
    private var resumed = false
    private var playbackError by mutableStateOf(false)
    internal val currentClipId: String? get() = selectedId
    internal val activeVideoView: VideoView? get() = videoView
    internal fun playbackStateForTest(): String = "selected=$selectedId, resumed=$resumed, paused=$userPaused, error=$playbackError, view=${videoView!=null}, playing=${videoView?.isPlaying}, position=${videoView?.currentPosition}, duration=${videoView?.duration}, size=${videoView?.width}x${videoView?.height}"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        selectedId = savedInstanceState?.getString("selected_id") ?: intent.getStringExtra("id")
        savedPosition = savedInstanceState?.getInt("position") ?: 0
        userPaused = savedInstanceState?.getBoolean("paused") ?: false
        val query = intent.getStringExtra("query").orEmpty().take(100)
        val sort = runCatching { VideoSort.valueOf(intent.getStringExtra("sort").orEmpty()) }.getOrDefault(VideoSort.NEWEST)
        val filter = runCatching { GalleryFilter.valueOf(intent.getStringExtra("filter").orEmpty()) }.getOrDefault(GalleryFilter.ALL)
        val albumKey=intent.getStringExtra("album_key")
        setContent {
            KlipsTheme {
                val rows by produceState<List<ClipRecord>?>(null) {
                    value = withContext(Dispatchers.IO) {
                        val store = ClipStore.get(applicationContext)
                        val ordered = if(albumKey!=null)libraryAlbums(store.all(),store.albumData()).firstOrNull{it.key==albumKey}?.records.orEmpty()
                            else filteredGalleryVideos(store.all(), query, sort, filter)
                        val selected = selectedId
                        if (selected != null && ordered.none { it.id == selected })
                            store.find(selected)?.takeIf { it.state == ClipState.DONE && it.uri != null }?.let { listOf(it) }.orEmpty()
                        else ordered
                    }
                }
                val loaded = rows
                if (loaded == null) Box(Modifier.fillMaxSize().background(Color.Black))
                else if (loaded.isEmpty()) LaunchedEffect(Unit) { finish() }
                else ReelViewer(loaded)
            }
        }
    }

    private fun releaseVideo(view: VideoView) {
        if (videoView === view) {
            savedPosition = runCatching { view.currentPosition }.getOrDefault(savedPosition)
            videoView = null
        }
        // Obsolete surface callbacks must not poison the next page.
        view.setOnPreparedListener(null)
        view.setOnErrorListener(null)
        view.stopPlayback()
    }

    private fun togglePlayback() {
        val view = videoView ?: return
        userPaused = !userPaused
        if (userPaused) view.pause() else if (resumed) view.start()
    }

    @Composable
    private fun ReelViewer(rows: List<ClipRecord>) {
        val initialIndex = rows.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
        val pager = rememberPagerState(initialPage = initialIndex) { rows.size }
        var ready by remember { mutableStateOf(false) }
        var menu by remember { mutableStateOf(false) }
        var chooseAlbum by remember { mutableStateOf(false) }
        var confirmDelete by remember { mutableStateOf(false) }
        var deleting by remember { mutableStateOf(false) }
        var progress by remember { mutableFloatStateOf(0f) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) { pager.scrollToPage(initialIndex); ready = true }
        LaunchedEffect(ready, pager.settledPage) {
            if (ready) {
                val next = rows[pager.settledPage.coerceIn(0,rows.lastIndex)].id
                if (next != selectedId) {
                    videoView?.let(::releaseVideo)
                    selectedId = next
                    savedPosition = 0
                    userPaused = false
                    playbackError = false
                    progress = 0f
                    menu = false
                    confirmDelete = false
                }
            }
        }
        LaunchedEffect(selectedId, ready) {
            while (ready) {
                val view = videoView
                progress = if (view != null && view.duration > 0) (view.currentPosition.toFloat() / view.duration).coerceIn(0f,1f) else 0f
                delay(250)
            }
        }
        val row = rows[pager.settledPage.coerceIn(0,rows.lastIndex)]
        Box(Modifier.fillMaxSize().background(Color.Black).semantics {
            contentDescription = row.displayTitle
            customActions = buildList {
                if (pager.settledPage > 0) add(CustomAccessibilityAction("Предыдущее видео") {
                    scope.launch { pager.animateScrollToPage(pager.settledPage - 1) }; true
                })
                if (pager.settledPage < rows.lastIndex) add(CustomAccessibilityAction("Следующее видео") {
                    scope.launch { pager.animateScrollToPage(pager.settledPage + 1) }; true
                })
            }
        }) {
            // The one native player belongs to the viewer, not a recycled
            // lazy pager child. Drag pages are previews; after settling a new
            // keyed native surface is created with the correct URI.
            val settled=ready && !pager.isScrollInProgress && selectedId==row.id
            if(settled)key(row.id){ ReelVideo(row) }
            VerticalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { rows[it].id },
                beyondViewportPageCount = 1) { page ->
                val item = rows[page]
                val active = settled && page == pager.settledPage
                ReelPage(item, active)
            }

            // Minimal visible controls, safe insets and no simulated social metrics.
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                Box(Modifier.align(Alignment.TopStart).padding(KlipsSpace.gutter)) {
                    ReelAction(R.drawable.ic_back, "Назад") { finish() }
                }
                Column(Modifier.align(Alignment.BottomEnd).zIndex(1f).padding(end = 12.dp, bottom = 64.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ReelAction(R.drawable.ic_share, if(row.silent)"Поделиться без звука" else "Поделиться") {
                        val uri = row.uri?.let(Uri::parse) ?: return@ReelAction
                        userPaused = true
                        videoView?.pause()
                        if (ClipGallery.share(this@PlayerActivity, uri)) ClipQueue.markShareOpened(this@PlayerActivity, row.id)
                        else Toast.makeText(this@PlayerActivity, "Не удалось открыть меню отправки.", Toast.LENGTH_SHORT).show()
                    }
                    ReelAction(R.drawable.ic_album_add,"В альбом") {
                        userPaused=true;videoView?.pause();chooseAlbum=true
                    }
                    Box {
                        ReelAction(R.drawable.ic_more, "Действия с видео") { menu = true }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Открыть в галерее") }, onClick = {
                                menu = false
                                row.uri?.let { ClipGallery.open(this@PlayerActivity, Uri.parse(it)) }
                            })
                            DropdownMenuItem(text = { Text("Удалить", color = Omb.colors.error) }, onClick = { menu = false; confirmDelete = true })
                        }
                    }
                }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .8f))))
                    .padding(start = KlipsSpace.gutter, end = 68.dp, top = 36.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(row.displayTitle, color = Color.White, style = Omb.text.rowTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val stamp = Instant.ofEpochMilli(row.created).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("dd.MM · HH:mm"))
                    val source = sourcePlatformForBadge(row.link)?.label ?: "Источник не определён"
                    Text("$source · $stamp" + if(row.silent) " · Без звука" else "", color = Color.White, style = Omb.text.rowSub)
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(),
                        color = Color.White, trackColor = Color.White.copy(alpha = .25f))
                }
            }
        }
        if(chooseAlbum)AlbumChooserDialog(row.id){chooseAlbum=false}
        if (confirmDelete) AlertDialog(
            onDismissRequest = { if(!deleting) confirmDelete=false },
            title = { Text("Удалить видео?") },
            text = { Text("Ролик будет удалён из Клипса и галереи.") },
            confirmButton = { TextButton(enabled=!deleting,onClick={
                deleting=true; userPaused=true; videoView?.pause()
                scope.launch {
                    val deleted=ClipGallery.deleteSaved(this@PlayerActivity,row.id)
                    deleting=false;confirmDelete=false
                    if(deleted) finish() else Toast.makeText(this@PlayerActivity,"Не удалось удалить видео.",Toast.LENGTH_SHORT).show()
                }
            }) { Text("Удалить",color=Omb.colors.error) } },
            dismissButton = { TextButton(enabled=!deleting,onClick={confirmDelete=false}) { Text("Отмена") } }
        )
    }

    @Composable
    private fun ReelVideo(row: ClipRecord) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val ratio = if(row.width>0 && row.height>0) row.width.toFloat()/row.height else 9f/16f
            val fitted = if(maxWidth.value/maxHeight.value > ratio)
                Modifier.height(maxHeight).width(maxHeight*ratio)
                else Modifier.fillMaxWidth().height(maxWidth/ratio)
            if(row.uri!=null&&!playbackError){
                AndroidView(factory = { context ->
                    VideoView(context).also { view ->
                        videoView = view
                        view.setOnPreparedListener { player ->
                            if(videoView===view&&selectedId==row.id){
                                player.isLooping = true
                                if (savedPosition > 0) view.seekTo(savedPosition)
                                if (resumed && !userPaused) view.start()
                            }
                        }
                        view.setOnErrorListener { _,_,_ ->
                            if(videoView===view&&selectedId==row.id)playbackError=true
                            true
                        }
                        // Listeners must be installed before opening the URI.
                        view.setVideoURI(Uri.parse(row.uri))
                        // VideoView preserves target STARTED even before its
                        // Surface is prepared, unless explicitly paused.
                        if(resumed&&!userPaused)view.start()
                    }
                }, modifier=fitted, onReset = null, onRelease = ::releaseVideo)
            } else Text("Видео недоступно",color=Color.White,style=Omb.text.body)
        }
    }

    @Composable
    private fun ReelPage(row: ClipRecord, active: Boolean) {
        val preview by produceState<Preview?>(null,row.uri) {
            value = row.uri?.let { withContext(Dispatchers.IO) { GalleryPreviews.get(this@PlayerActivity,it) } }
        }
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val ratio = if(row.width>0 && row.height>0) row.width.toFloat()/row.height else 9f/16f
            val fitted = if(maxWidth.value/maxHeight.value > ratio)
                Modifier.height(maxHeight).width(maxHeight*ratio)
                else Modifier.fillMaxWidth().height(maxWidth/ratio)
            if(active) {
                Box(Modifier.fillMaxSize().clickable(onClickLabel = if(userPaused) "Воспроизвести" else "Пауза") { togglePlayback() },
                    contentAlignment=Alignment.Center) {
                    if(userPaused) Box(Modifier.size(64.dp).background(Color.Black.copy(alpha=.6f),KlipsShapes.pill),
                        contentAlignment=Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_play),contentDescription=null,tint=Color.White,modifier=Modifier.size(30.dp))
                    }
                }
            } else if (preview?.bitmap != null) {
                Image(preview!!.bitmap!!.asImageBitmap(),contentDescription=null,modifier=fitted,contentScale=ContentScale.Fit)
            }
        }
    }

    @Composable
    private fun ReelAction(icon:Int,label:String,onClick:()->Unit) {
        IconButton(onClick=onClick) {
            Surface(color=Color.Black.copy(alpha=.68f),shape=KlipsShapes.pill,modifier=Modifier.size(42.dp)) {
                Box(contentAlignment=Alignment.Center) {
                    Icon(painterResource(icon),contentDescription=label,tint=Color.White,modifier=Modifier.size(22.dp))
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if(!userPaused) videoView?.start()
    }
    override fun onPause() {
        resumed = false
        savedPosition = videoView?.currentPosition ?: savedPosition
        videoView?.pause()
        super.onPause()
    }
    override fun onSaveInstanceState(outState:Bundle) {
        outState.putInt("position",videoView?.currentPosition?:savedPosition)
        outState.putString("selected_id",selectedId)
        outState.putBoolean("paused",userPaused)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() { videoView?.stopPlayback();videoView=null;super.onDestroy() }

    companion object {
        internal fun open(context:Context,id:String,query:String="",sort:VideoSort=VideoSort.NEWEST,filter:GalleryFilter=GalleryFilter.ALL,albumKey:String?=null) {
            context.startActivity(Intent(context,PlayerActivity::class.java).putExtra("id",id)
                .putExtra("query",query).putExtra("sort",sort.name).putExtra("filter",filter.name).putExtra("album_key",albumKey))
        }
    }
}
