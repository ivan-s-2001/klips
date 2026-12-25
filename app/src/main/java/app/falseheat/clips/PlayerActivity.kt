package app.falseheat.clips

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.media.MediaPlayer
import android.os.Bundle
import android.os.SystemClock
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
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
import kotlin.math.abs
import kotlin.math.roundToInt

/** Local video viewer, vertical page snap. Only the settled page owns a VideoView.
 * Adjacent pages display thumbnails during drag, never a second playing decoder. */
class PlayerActivity : ComponentActivity() {
    private var videoView: VideoView? = null
    private var preparedPlayer: MediaPlayer? = null
    private var pendingSeekPosition: Int? = null
    private var pendingSeekSince = 0L
    private var sourceSilent = false
    private var appliedMute: Boolean? = null
    private var selectedId by mutableStateOf<String?>(null)
    private var savedPosition = 0
    private var userPaused by mutableStateOf(false)
    private var resumed by mutableStateOf(false)
    private var playbackError by mutableStateOf(false)
    private var decoderRecoveryPending by mutableStateOf(false)
    private var decoderRetryUsed = false
    private var decoderErrorCode: String? = null
    private var playbackSpeed by mutableFloatStateOf(1f)
    private var muted by mutableStateOf(false)
    private var boosted by mutableStateOf(false)
    private var tapFeedback by mutableStateOf<Boolean?>(null)
    private var tapSequence by mutableIntStateOf(0)
    private val playerPrefs by lazy { getSharedPreferences("player", Context.MODE_PRIVATE) }
    internal val currentClipId: String? get() = selectedId
    internal val activeVideoView: VideoView? get() = videoView
    internal val actualPlaybackSpeed: Float? get() = runCatching { preparedPlayer?.playbackParams?.speed }.getOrNull()
    internal val appliedMuteForTest: Boolean? get() = appliedMute
    internal fun playbackStateForTest(): String = "selected=$selectedId, resumed=$resumed, paused=$userPaused, error=$playbackError, decoderError=$decoderErrorCode, retryPending=$decoderRecoveryPending, retryUsed=$decoderRetryUsed, view=${videoView!=null}, playing=${videoView?.isPlaying}, position=${videoView?.currentPosition}, duration=${videoView?.duration}, speed=$actualPlaybackSpeed, preferred=$playbackSpeed, boost=$boosted, mute=$appliedMute, size=${videoView?.width}x${videoView?.height}"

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
        playbackSpeed = playerPrefs.getFloat("speed", 1f).takeIf { it in PLAYER_SPEEDS } ?: 1f
        muted = playerPrefs.getBoolean("muted", false)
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

    private fun displayedPosition(): Int {
        val pending = pendingSeekPosition
        if(pending != null && SystemClock.elapsedRealtime() - pendingSeekSince < 1500L) return pending
        pendingSeekPosition = null
        return runCatching { videoView?.currentPosition }.getOrNull() ?: savedPosition
    }

    private fun releaseVideo(view: VideoView) {
        if (videoView === view) {
            savedPosition = displayedPosition()
            runCatching { preparedPlayer?.setOnSeekCompleteListener(null) }
            preparedPlayer = null
            pendingSeekPosition = null
            appliedMute = null
            sourceSilent = false
            boosted = false
            videoView = null
        }
        // Obsolete surface callbacks must not poison the next page.
        view.setOnPreparedListener(null)
        view.setOnErrorListener(null)
        view.stopPlayback()
    }

    /** PlaybackParams can start a paused MediaPlayer; only apply while playing.
     * On resume the preferred rate is applied again, never the temporary hold. */
    private fun applyPlaybackRate(): Boolean {
        if (!resumed || userPaused) return true
        val player = preparedPlayer ?: return true
        val wanted = if (boosted) 2f else playbackSpeed
        return runCatching {
            val params = player.playbackParams
            if (abs(params.speed - wanted) > .01f) player.playbackParams = params.setSpeed(wanted)
        }.isSuccess
    }

    private fun startPlayback() {
        if (!resumed || userPaused || preparedPlayer == null) return
        if (!applyMute() && (muted || sourceSilent)) {
            userPaused = true
            videoView?.pause()
            Toast.makeText(this, "Не удалось отключить звук.", Toast.LENGTH_SHORT).show()
            return
        }
        videoView?.start()
        if (!applyPlaybackRate()) {
            boosted = false
            playbackSpeed = 1f
            playerPrefs.edit().putFloat("speed", 1f).apply()
            applyPlaybackRate()
            Toast.makeText(this, "Эта скорость недоступна для видео.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun chooseSpeed(speed: Float) {
        if (speed !in PLAYER_SPEEDS) return
        val previous = playbackSpeed
        boosted = false
        playbackSpeed = speed
        if (!applyPlaybackRate()) {
            playbackSpeed = previous
            applyPlaybackRate()
            Toast.makeText(this, "Эта скорость недоступна для видео.", Toast.LENGTH_SHORT).show()
        } else playerPrefs.edit().putFloat("speed", speed).apply()
    }

    private fun beginBoost(id: String) {
        if (selectedId != id || !resumed || userPaused || preparedPlayer == null || videoView?.isPlaying != true) return
        boosted = true
        if (!applyPlaybackRate()) {
            boosted = false
            applyPlaybackRate()
        }
    }

    private fun endBoost(id: String? = selectedId) {
        if (id != selectedId || !boosted) return
        boosted = false
        applyPlaybackRate()
    }

    private fun applyMute(): Boolean {
        val player = preparedPlayer ?: return true
        return runCatching {
            val effectiveMute = muted || sourceSilent
            val volume = if (effectiveMute) 0f else 1f
            player.setVolume(volume, volume)
            appliedMute = effectiveMute
        }.isSuccess
    }

    private fun toggleMute() {
        val previous = muted
        muted = !muted
        if (!applyMute()) {
            muted = previous
            applyMute()
            Toast.makeText(this, "Не удалось изменить звук.", Toast.LENGTH_SHORT).show()
        } else playerPrefs.edit().putBoolean("muted", muted).apply()
    }

    private fun pauseForAction() {
        endBoost()
        userPaused = true
        videoView?.pause()
    }

    private fun togglePlayback() {
        videoView ?: return
        if (userPaused) {
            userPaused = false
            startPlayback()
        } else pauseForAction()
        tapFeedback = !userPaused
        tapSequence++
    }

    private fun seekToFraction(fraction: Float): Int? {
        val player = preparedPlayer ?: return null
        val duration = videoView?.duration?.takeIf { it > 0 } ?: return null
        val target = (fraction.coerceIn(0f,1f) * duration).roundToInt().coerceIn(0, duration - 1)
        val previous = displayedPosition()
        return runCatching {
            pendingSeekPosition = target
            pendingSeekSince = SystemClock.elapsedRealtime()
            savedPosition = target
            // Seek closest frame even while paused; VideoView.seekTo() only seeks
            // sync frames on many devices and makes short videos hard to scrub.
            player.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST)
            target
        }.getOrElse {
            pendingSeekPosition = null
            savedPosition = previous
            null
        }
    }

    @Composable
    private fun ReelViewer(rows: List<ClipRecord>) {
        val initialIndex = rows.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
        val pager = rememberPagerState(initialPage = initialIndex) { rows.size }
        var ready by remember { mutableStateOf(false) }
        var menu by remember { mutableStateOf(false) }
        var speedMenu by remember { mutableStateOf(false) }
        var chooseAlbum by remember { mutableStateOf(false) }
        var confirmDelete by remember { mutableStateOf(false) }
        var deleting by remember { mutableStateOf(false) }
        var positionMs by remember { mutableIntStateOf(0) }
        var durationMs by remember { mutableIntStateOf(0) }
        var scrubFraction by remember(selectedId) { mutableStateOf<Float?>(null) }
        var footerPx by remember { mutableIntStateOf(0) }
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) { pager.scrollToPage(initialIndex); ready = true }
        LaunchedEffect(ready, pager.settledPage) {
            if (ready) {
                val next = rows[pager.settledPage.coerceIn(0,rows.lastIndex)].id
                if (next != selectedId) {
                    endBoost()
                    videoView?.let(::releaseVideo)
                    selectedId = next
                    savedPosition = 0
                    userPaused = false
                    playbackError = false
                    decoderRecoveryPending = false
                    decoderRetryUsed = false
                    decoderErrorCode = null
                    positionMs = 0
                    durationMs = 0
                    tapFeedback = null
                    menu = false
                    speedMenu = false
                    confirmDelete = false
                }
            }
        }
        LaunchedEffect(selectedId, ready) {
            while (ready) {
                val view = videoView
                durationMs = view?.duration?.coerceAtLeast(0) ?: 0
                positionMs = displayedPosition().coerceIn(0, durationMs)
                delay(200)
            }
        }
        // VideoView error callback may occur while the native decoder is tearing
        // down after a page swap. Let Compose remove/release that view first,
        // then allow at most one recovery for the same selected clip.
        LaunchedEffect(selectedId,decoderRecoveryPending,resumed) {
            if(decoderRecoveryPending && resumed) {
                val retryId=selectedId
                delay(400)
                if(retryId!=null && selectedId==retryId && decoderRecoveryPending && resumed) {
                    decoderRecoveryPending=false
                    if(videoView==null) playbackError=false
                    else android.util.Log.w("KlipsPlayer","Decoder recovery skipped: previous view still owned")
                }
            }
        }
        LaunchedEffect(tapSequence) { if(tapFeedback != null) { delay(650); tapFeedback = null } }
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

            // The controls occupy their own touch targets; the paging surface
            // receives all other gestures. Short/landscape windows use a row,
            // not a rail that would cover the title or timeline.
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                val shortWindow = maxHeight < 420.dp || maxWidth > maxHeight
                if (playbackError) Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally) {
                    if(decoderRecoveryPending) Text("Повторное открытие видео…",color=Color.White,style=Omb.text.body)
                    else {
                        Text("Видео не удалось открыть",color=Color.White,style=Omb.text.body)
                        TextButton(onClick={
                            if(videoView==null && selectedId==row.id) {
                                decoderRetryUsed=true
                                playbackError=false
                            }
                        }) { Text("Повторить",color=Color.White) }
                    }
                }
                val bottomControlsHeight = if(footerPx>0) with(density) { footerPx.toDp() } else 120.dp
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    ReelAction(R.drawable.ic_back, "Назад") { finish() }
                    Spacer(Modifier.weight(1f))
                    Box {
                        Surface(color = Color.Black.copy(alpha=.68f), shape = KlipsShapes.pill,
                            modifier=Modifier.heightIn(min=48.dp).clickable { speedMenu = true }
                                .semantics { contentDescription = "Скорость воспроизведения, ${speedLabel(playbackSpeed)}" }
                                .testTag("reel-speed")) {
                            Box(Modifier.padding(horizontal=14.dp), contentAlignment=Alignment.Center) {
                                Text(speedLabel(playbackSpeed),color=Color.White,style=Omb.text.chip)
                            }
                        }
                        DropdownMenu(expanded=speedMenu,onDismissRequest={speedMenu=false}) {
                            PLAYER_SPEEDS.forEach { speed ->
                                DropdownMenuItem(
                                    text={Text(speedLabel(speed) + if(speed==1f) " · Обычная" else "", color=if(playbackSpeed==speed)Omb.colors.primary else Omb.colors.text)},
                                    onClick={chooseSpeed(speed);speedMenu=false},
                                    modifier=Modifier.semantics { selected = playbackSpeed==speed }.testTag("reel-rate-$speed")
                                )
                            }
                            DropdownMenuItem(text={Text("Удерживайте край видео для 2×",style=Omb.text.meta)},onClick={},enabled=false)
                        }
                    }
                    ReelAction(if(muted || row.silent) R.drawable.ic_muted else R.drawable.ic_player_volume,
                        if(row.silent) "Источник без звука" else if(muted) "Включить звук" else "Выключить звук",
                        enabled=!row.silent) { toggleMute() }
                }
                if(boosted) Surface(Modifier.align(Alignment.TopCenter).padding(top=62.dp), color=Color.Black.copy(alpha=.76f),shape=KlipsShapes.pill) {
                    Text("2×", modifier=Modifier.padding(horizontal=16.dp,vertical=7.dp),color=Color.White,style=Omb.text.chip)
                }

                val railActions: @Composable () -> Unit = {
                    ReelAction(R.drawable.ic_share, if(row.silent)"Поделиться без звука" else "Поделиться") {
                        val uri = row.uri?.let(Uri::parse) ?: return@ReelAction
                        pauseForAction()
                        if (ClipGallery.share(this@PlayerActivity, uri)) ClipQueue.markShareOpened(this@PlayerActivity, row.id)
                        else Toast.makeText(this@PlayerActivity, "Не удалось открыть меню отправки.", Toast.LENGTH_SHORT).show()
                    }
                    ReelAction(R.drawable.ic_album_add,"В альбом") {
                        pauseForAction();chooseAlbum=true
                    }
                    Box {
                        ReelAction(R.drawable.ic_more, "Действия с видео") { menu = true }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Открыть в галерее") }, onClick = {
                                menu = false
                                pauseForAction()
                                row.uri?.let { ClipGallery.open(this@PlayerActivity, Uri.parse(it)) }
                            })
                            DropdownMenuItem(text = { Text("Удалить", color = Omb.colors.error) }, onClick = { menu = false; confirmDelete = true })
                        }
                    }
                }
                val railModifier = Modifier.align(Alignment.BottomEnd).zIndex(1f)
                    .padding(end=8.dp,bottom=bottomControlsHeight+4.dp)
                if(shortWindow) Row(railModifier,horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically) { railActions() }
                else Column(railModifier,horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)) { railActions() }

                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .onSizeChanged { footerPx = it.height }
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .8f))))
                    .padding(start = KlipsSpace.gutter, end = KlipsSpace.gutter, top = 14.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(row.displayTitle,color=Color.White,style=Omb.text.rowTitle,maxLines=if(shortWindow) 1 else 2,overflow=TextOverflow.Ellipsis)
                    val stamp = Instant.ofEpochMilli(row.created).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("dd.MM · HH:mm"))
                    val source = sourcePlatformForBadge(row.link)?.label ?: "Источник не определён"
                    Text("$source · $stamp" + if(row.silent) " · Без звука" else "",color=Color.White,style=Omb.text.rowSub,maxLines=1,overflow=TextOverflow.Ellipsis)
                    val fraction = scrubFraction ?: if(durationMs>0) (positionMs.toFloat()/durationMs).coerceIn(0f,1f) else 0f
                    val displayTime = scrubFraction?.let { (it * durationMs).roundToInt() } ?: positionMs
                    Slider(value=fraction,
                        onValueChange={ scrubFraction=it },
                        onValueChangeFinished={
                            scrubFraction?.let { seekToFraction(it)?.let { target -> positionMs=target } }
                            scrubFraction=null
                        },
                        enabled=settled && durationMs>0 && !playbackError,
                        modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("reel-scrubber")
                            .clearAndSetSemantics {
                                // One actionable accessibility node: don't put the label
                                // on a separate wrapper from Slider's inner progress node.
                                contentDescription="Перемотка видео"
                                stateDescription="${timeLabel(displayTime)} из ${timeLabel(durationMs)}"
                                progressBarRangeInfo=ProgressBarRangeInfo(fraction,0f..1f,0)
                                if(settled && durationMs>0 && !playbackError) setProgress { requested ->
                                    if(!requested.isFinite()) false
                                    else {
                                        val target=seekToFraction(requested.coerceIn(0f,1f))
                                        if(target==null)false else {
                                            scrubFraction=null
                                            positionMs=target
                                            true
                                        }
                                    }
                                } else disabled()
                            },
                        colors=SliderDefaults.colors(thumbColor=Color.White,activeTrackColor=Color.White,
                            inactiveTrackColor=Color.White.copy(alpha=.28f),disabledThumbColor=Color.White.copy(alpha=.45f),
                            disabledActiveTrackColor=Color.White.copy(alpha=.45f),disabledInactiveTrackColor=Color.White.copy(alpha=.18f)))
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Text(timeLabel(displayTime),color=Color.White,style=Omb.text.meta)
                        Text(timeLabel(durationMs),color=Color.White.copy(alpha=.85f),style=Omb.text.meta)
                    }
                }
            }
        }
        if(chooseAlbum)AlbumChooserDialog(row.id){chooseAlbum=false}
        if (confirmDelete) AlertDialog(
            onDismissRequest = { if(!deleting) confirmDelete=false },
            title = { Text("Удалить видео?") },
            text = { Text("Ролик будет удалён из Клипса и галереи.") },
            confirmButton = { TextButton(enabled=!deleting,onClick={
                deleting=true; pauseForAction()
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
                                preparedPlayer = player
                                sourceSilent = row.silent
                                player.isLooping = true
                                player.setOnSeekCompleteListener { if(preparedPlayer===it) pendingSeekPosition=null }
                                if (savedPosition > 0) {
                                    pendingSeekPosition = savedPosition
                                    pendingSeekSince = SystemClock.elapsedRealtime()
                                    player.seekTo(savedPosition.toLong(), MediaPlayer.SEEK_CLOSEST)
                                }
                                startPlayback()
                            }
                        }
                        view.setOnErrorListener { _,what,extra ->
                            if(videoView===view&&selectedId==row.id){
                                decoderErrorCode="$what/$extra"
                                android.util.Log.w("KlipsPlayer","MediaPlayer error what=$what extra=$extra; retryUsed=$decoderRetryUsed")
                                // Explicit malformed, unsupported and I/O input failures are
                                // not transient. A generic decoder/server failure gets one
                                // bounded same-clip reprepare, never a new download.
                                val recoverable=(what==MediaPlayer.MEDIA_ERROR_UNKNOWN || what==MediaPlayer.MEDIA_ERROR_SERVER_DIED) &&
                                    extra!=MediaPlayer.MEDIA_ERROR_MALFORMED && extra!=MediaPlayer.MEDIA_ERROR_UNSUPPORTED && extra!=MediaPlayer.MEDIA_ERROR_IO
                                decoderRecoveryPending=recoverable&&!decoderRetryUsed
                                if(decoderRecoveryPending)decoderRetryUsed=true
                                playbackError=true
                                boosted=false
                                preparedPlayer=null
                                appliedMute=null
                            }
                            true
                        }
                        // Listeners must be installed before opening the URI.
                        view.setVideoURI(Uri.parse(row.uri))
                        // Wait for onPrepared so persisted mute is applied before
                        // playback starts, including after a page replacement.
                    }
                }, modifier=fitted, onReset = null, onRelease = ::releaseVideo)
            } else if(!playbackError) Text("Видео недоступно",color=Color.White,style=Omb.text.body)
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
                Box(Modifier.fillMaxSize()
                    .testTag("reel-gesture-surface")
                    .semantics { onClick(label=if(userPaused) "Воспроизвести" else "Пауза") { togglePlayback(); true } }
                    .pointerInput(row.id) {
                        detectTapGestures(
                            onPress = {
                                try { tryAwaitRelease() } finally { endBoost(row.id) }
                            },
                            onTap = { togglePlayback() },
                            onLongPress = { point ->
                                if (point.x <= size.width*.32f || point.x >= size.width*.68f) beginBoost(row.id)
                            }
                        )
                    },contentAlignment=Alignment.Center) {
                    if(!boosted && (tapFeedback!=null || userPaused)) Box(
                        Modifier.size(76.dp).background(Color.Black.copy(alpha=.6f),KlipsShapes.pill),
                        contentAlignment=Alignment.Center) {
                        Icon(painterResource(if(tapFeedback==false) R.drawable.ic_player_pause else R.drawable.ic_play),
                            contentDescription=null,tint=Color.White,modifier=Modifier.size(36.dp))
                    }
                }
            } else if (preview?.bitmap != null) {
                Image(preview!!.bitmap!!.asImageBitmap(),contentDescription=null,modifier=fitted,contentScale=ContentScale.Fit)
            }
        }
    }

    @Composable
    private fun ReelAction(icon:Int,label:String,enabled:Boolean=true,onClick:()->Unit) {
        IconButton(onClick=onClick,enabled=enabled) {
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
        startPlayback()
    }
    override fun onPause() {
        // Clear the hold before the next resume without touching playbackParams
        // on a potentially already paused MediaPlayer during lifecycle exit.
        resumed = false
        endBoost()
        savedPosition = displayedPosition()
        videoView?.pause()
        super.onPause()
    }
    override fun onSaveInstanceState(outState:Bundle) {
        outState.putInt("position",displayedPosition())
        outState.putString("selected_id",selectedId)
        outState.putBoolean("paused",userPaused)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() { videoView?.let(::releaseVideo);super.onDestroy() }

    companion object {
        private val PLAYER_SPEEDS = listOf(.5f,.75f,1f,1.25f,1.5f,2f)
        private fun speedLabel(speed:Float):String = speed.toString().removeSuffix(".0").replace('.',',')+"×"
        private fun timeLabel(ms:Int):String {
            val seconds=ms.coerceAtLeast(0)/1000
            return String.format(java.util.Locale.ROOT,"%d:%02d",seconds/60,seconds%60)
        }
        internal fun open(context:Context,id:String,query:String="",sort:VideoSort=VideoSort.NEWEST,filter:GalleryFilter=GalleryFilter.ALL,albumKey:String?=null) {
            context.startActivity(Intent(context,PlayerActivity::class.java).putExtra("id",id)
                .putExtra("query",query).putExtra("sort",sort.name).putExtra("filter",filter.name).putExtra("album_key",albumKey))
        }
    }
}
