package app.falseheat.clips

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class LibraryPage(val label: String, val icon: Int) {
    VIDEOS("Видео", R.drawable.ic_library), QUEUE("Загрузки", R.drawable.ic_queue), SETTINGS("Настройки", R.drawable.ic_settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryHome(notifications: () -> Unit) {
    val context = LocalContext.current
    val records = clips()
    val updater = rememberUpdates()
    var pageName by rememberSaveable { mutableStateOf(LibraryPage.VIDEOS.name) }
    val page = LibraryPage.valueOf(pageName)
    var adding by rememberSaveable { mutableStateOf(false) }
    val savedCount = records.count { it.state == ClipState.DONE }
    val preferences = remember(context) { context.getSharedPreferences("preferences", Context.MODE_PRIVATE) }
    var query by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var sortName by rememberSaveable { mutableStateOf(preferences.getString("video_sort", VideoSort.NEWEST.name) ?: VideoSort.NEWEST.name) }
    val sort = runCatching { VideoSort.valueOf(sortName) }.getOrDefault(VideoSort.NEWEST)
    var sorting by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    fun closeSearch() { focus.clearFocus(); searchOpen = false; query = "" }
    androidx.activity.compose.BackHandler(enabled = page != LibraryPage.VIDEOS && !adding) { pageName = LibraryPage.VIDEOS.name }
    androidx.activity.compose.BackHandler(enabled = page == LibraryPage.VIDEOS && searchOpen && !adding) { closeSearch() }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.ic_klips), contentDescription = null, modifier = Modifier.size(34.dp))
                    Text(if (page == LibraryPage.VIDEOS) "Клипс" else page.label,
                        modifier = Modifier.weight(1f).padding(start = 9.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (page == LibraryPage.VIDEOS && savedCount > 0) {
                        IconButton(onClick = { if (searchOpen) closeSearch() else searchOpen = true }) {
                            Icon(painterResource(if (searchOpen) R.drawable.ic_close else R.drawable.ic_search),
                                contentDescription = if (searchOpen) "Закрыть поиск" else "Поиск видео")
                        }
                        Box {
                            IconButton(onClick = { sorting = true }) {
                                Icon(painterResource(R.drawable.ic_sort), contentDescription = "Сортировка видео")
                            }
                            DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                                VideoSort.entries.forEach { option ->
                                    DropdownMenuItem(text = {
                                        Text(option.label, fontWeight = if (option == sort) FontWeight.Bold else FontWeight.Normal)
                                    }, onClick = {
                                        sortName = option.name
                                        preferences.edit().putString("video_sort", sortName).apply()
                                        sorting = false
                                    })
                                }
                            }
                        }
                    }
                }
                if (page == LibraryPage.VIDEOS && searchOpen && savedCount > 0) {
                    TextField(value = query, onValueChange = { query = it.take(100) },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).focusRequester(searchFocus).testTag("video-search"),
                        placeholder = { Text("Название или источник") }, singleLine = true,
                        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                        trailingIcon = if (query.isNotBlank()) ({ TextButton(onClick = { query = "" }) { Text("Очистить") } }) else null,
                        shape = RoundedCornerShape(18.dp),
                        colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent))
                    LaunchedEffect(Unit) { searchFocus.requestFocus() }
                }
            }
        },
        bottomBar = {
            NavigationBar {
                LibraryPage.entries.forEach { target ->
                    if (target == LibraryPage.QUEUE) {
                        NavigationBarItem(selected = false, onClick = { adding = true }, icon = {
                            Surface(color = MaterialTheme.colorScheme.primary, shape = CircleShape, modifier = Modifier.size(32.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(painterResource(R.drawable.ic_plus), contentDescription = "Добавить ссылку",
                                        tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(23.dp))
                                }
                            }
                        }, label = { Text("Добавить") })
                    }
                    NavigationBarItem(selected = target == page, onClick = { pageName = target.name },
                        icon = { Icon(painterResource(target.icon), contentDescription = null) },
                        label = { Text(target.label) })
                }
            }
        },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).imePadding()) {
            when (page) {
                LibraryPage.VIDEOS -> VideoLibrary(records, updater, query, sort, onAdd = { adding = true }, showQueue = { pageName = LibraryPage.QUEUE.name })
                LibraryPage.QUEUE -> QueuePage(records, onAdd = { adding = true })
                LibraryPage.SETTINGS -> SettingsPage(updater)
            }
        }
    }
    if (adding) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { adding = false }, sheetState = state,
            containerColor = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                DownloadForm("", false, notifications) {
                    pageName = LibraryPage.QUEUE.name
                    adding = false
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoLibrary(records: List<ClipRecord>, updater: UpdateController, query: String, sort: VideoSort, onAdd: () -> Unit, showQueue: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val lifecycle by owner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val noNotifications = remember(lifecycle, records) { !downloadNotificationsAvailable(context) }
    val pendingShare = records.firstOrNull { it.state == ClipState.DONE && it.sharePending && it.uri != null }.takeIf { noNotifications }
    val visible = remember(records, query, sort) { libraryVideos(records, query, sort) }
    val savedCount = records.count { it.state == ClipState.DONE }
    val active = records.count { !it.state.terminal }
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Adaptive(minSize = 152.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalItemSpacing = 16.dp
    ) {
        if (updater.candidate != null || updater.message != null || active > 0 || pendingShare != null) item(span = StaggeredGridItemSpan.FullLine) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (updater.candidate != null || updater.message != null) UpdateCard(updater)
                pendingShare?.let { PendingShareCard(it) }
                if (active > 0) Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().clickable(onClick = showQueue)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_queue), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text("Загрузки: $active", color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.SemiBold)
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 5.dp))
                        }
                        TextButton(onClick = showQueue) { Text("Открыть") }
                    }
                }
            }
        }
        if (visible.isEmpty()) item(span = StaggeredGridItemSpan.FullLine) {
            if (savedCount == 0) EmptyLibrary(onAdd) else Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                Text("Ничего не найдено.", Modifier.padding(22.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
        items(visible, key = { it.id }) { row -> VideoTile(row) }
    }
}

@Composable
private fun PendingShareCard(record: ClipRecord) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (record.silent) "Источник без звука" else "Готово к отправке",
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(record.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = {
                val uri = record.uri?.let(Uri::parse) ?: return@TextButton
                scope.launch {
                    val present = withContext(Dispatchers.IO) { ClipGallery.pending(context.contentResolver, uri) == false }
                    if (present && ClipGallery.share(context, uri)) ClipQueue.markShareOpened(context, record.id)
                    else Toast.makeText(context, "Видео больше не доступно.", Toast.LENGTH_SHORT).show()
                }
            }, modifier = Modifier.testTag("pending-share-${record.id}")) {
                Text(if (record.silent) "Отправить без звука" else "Поделиться")
            }
        }
    }
}

@Composable
private fun EmptyLibrary(onAdd: () -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(22.dp)) {
                Icon(painterResource(R.drawable.ic_library), contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(20.dp).size(34.dp))
            }
            Text("Ваши видео будут здесь", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Добавьте ссылку или отправьте ролик в Клипс из другого приложения.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Text("Добавить ссылку") }
        }
    }
}

private data class Preview(val exists: Boolean, val bitmap: Bitmap?)
private object GalleryPreviews {
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    fun get(context: Context, address: String): Preview {
        val uri = Uri.parse(address)
        val resolver = context.contentResolver
        val exists = runCatching { resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.moveToFirst() } == true }.getOrDefault(false)
        if (!exists) { cache.remove(address); return Preview(false, null) }
        val bitmap = cache.get(address) ?: (runCatching { resolver.loadThumbnail(uri, Size(320, 420), null) }.getOrNull()
            ?: runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?.coerceAtLeast(1) ?: 320
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?.coerceAtLeast(1) ?: 420
                    val scale = minOf(320f / w, 420f / h, 1f)
                    retriever.getScaledFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        (w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                } finally { retriever.release() }
            }.getOrNull())?.also { cache.put(address, it) }
        return Preview(true, bitmap)
    }
}

@Composable
private fun VideoTile(record: ClipRecord) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by rememberSaveable(record.id) { mutableStateOf(false) }
    var confirm by rememberSaveable(record.id) { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val preview by produceState<Preview?>(null, record.uri, record.updated) {
        value = record.uri?.let { withContext(Dispatchers.IO) { GalleryPreviews.get(context, it) } }
    }
    val exists = preview?.exists == true
    val open: () -> Unit = { if (exists) PlayerActivity.open(context, record.id) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().testTag("video-${record.id}").aspectRatio(record.aspectRatio).clip(RoundedCornerShape(20.dp)).clickable(enabled = exists, onClick = open)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
                if (preview?.bitmap != null) Image(preview!!.bitmap!!.asImageBitmap(), contentDescription = record.displayTitle,
                    modifier = Modifier.fillMaxSize().testTag("thumbnail-${record.id}"), contentScale = ContentScale.Crop)
                else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
                }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(2.dp)) {
                IconButton(onClick = { menu = true }, modifier = Modifier.testTag("video-menu-${record.id}")) {
                    Surface(color = Color.Black.copy(alpha = .45f), shape = CircleShape, modifier = Modifier.size(28.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_more), contentDescription = "Действия с видео",
                                tint = Color.White, modifier = Modifier.size(17.dp))
                        }
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Открыть") }, enabled = exists, onClick = { menu = false; open() })
                    DropdownMenuItem(text = { Text(if (record.silent) "Поделиться без звука" else "Поделиться") }, enabled = exists,
                        onClick = { menu = false; record.uri?.let { if (ClipGallery.share(context, Uri.parse(it))) ClipQueue.markShareOpened(context, record.id) } })
                    DropdownMenuItem(text = { Text("Удалить", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; confirm = true })
                }
            }
            record.durationLabel?.let { duration ->
                Surface(color = Color.Black.copy(alpha = .65f), shape = RoundedCornerShape(7.dp),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
                    Text(duration, Modifier.padding(horizontal = 5.dp, vertical = 2.dp), color = Color.White,
                        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Text(record.displayTitle, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(if (preview?.exists == false) "Файл недоступен" else record.link.platform.label + if (record.silent) " · Без звука" else "",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (confirm) AlertDialog(
        onDismissRequest = { if (!deleting) confirm = false },
        title = { Text("Удалить видео?") },
        text = { Text("Ролик будет удалён из Клипса и галереи.") },
        confirmButton = { TextButton(enabled = !deleting, onClick = {
            deleting = true
            scope.launch {
                val result = ClipGallery.deleteSaved(context, record.id)
                deleting = false; confirm = false
                if (!result) Toast.makeText(context, "Не удалось удалить видео.", Toast.LENGTH_SHORT).show()
            }
        }) { Text("Удалить", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(enabled = !deleting, onClick = { confirm = false }) { Text("Отмена") } }
    )
}

@Composable
private fun QueuePage(records: List<ClipRecord>, onAdd: () -> Unit) {
    val active = records.filter { !it.state.terminal }
    val failed = records.filter { it.state in setOf(ClipState.FAILED, ClipState.CANCELED) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (active.isEmpty()) item {
            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Очередь пуста", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onAdd) { Text("Добавить ссылку") }
                }
            }
        }
        items(active, key = { it.id }) { ClipItem(it) }
        if (failed.isNotEmpty()) item { Text("Не завершились", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        items(failed, key = { it.id }) { ClipItem(it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsPage(updater: UpdateController) {
    val context = LocalContext.current
    val theme by remember(context) { ThemePrefs.flow(context) }.collectAsStateWithLifecycle()
    var agreed by remember { mutableStateOf(hasConsent(context)) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Оформление", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClipTheme.entries.forEach { mode -> FilterChip(selected = theme == mode, onClick = { ThemePrefs.set(context, mode) }, label = { Text(mode.label) }) }
                }
            }
        }
        Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Версия ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (updater.available) Button(onClick = { updater.check(true) }, enabled = !updater.busy, modifier = Modifier.fillMaxWidth()) { Text("Проверить обновления") }
                else Text("Тестовая сборка. Обновления из Releases доступны в релизной версии.", style = MaterialTheme.typography.bodySmall)
                UpdateCard(updater)
            }
        }
        Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Скачивание", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Только свои ролики или с разрешением. Исходные отметки сохраняются.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (agreed) TextButton(onClick = { agreed = false; ClipQueue.revokeConsent(context) }) { Text("Отозвать согласие") }
                Text("Папка Movies/Клипс", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text("yt-dlp ${BuildConfig.ENGINE_VERSION} · GPLv3", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}
