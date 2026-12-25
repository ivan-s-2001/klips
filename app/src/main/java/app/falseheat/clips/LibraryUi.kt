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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    VIDEOS("Видео", R.drawable.ic_library), ALBUMS("Альбомы", R.drawable.ic_albums),
    SETTINGS("Настройки", R.drawable.ic_settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryHome(notifications: () -> Unit) {
    val context = LocalContext.current
    val records = clips()
    val updater = rememberUpdates()
    var pageName by rememberSaveable { mutableStateOf(LibraryPage.VIDEOS.name) }
    val page = runCatching { LibraryPage.valueOf(pageName) }.getOrDefault(LibraryPage.VIDEOS)
    val albumData=rememberAlbumData()
    val albums=remember(records,albumData){libraryAlbums(records,albumData)}
    var selectedAlbumKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedAlbum=albums.firstOrNull{it.key==selectedAlbumKey}
    var createAlbum by rememberSaveable {mutableStateOf(false)}
    var renameAlbum by rememberSaveable {mutableStateOf(false)}
    var addAlbumMembers by rememberSaveable {mutableStateOf(false)}
    var deleteAlbum by rememberSaveable {mutableStateOf(false)}
    var albumMenu by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    LaunchedEffect(page) {
        if(page!=LibraryPage.ALBUMS) {
            createAlbum=false;renameAlbum=false;addAlbumMembers=false;deleteAlbum=false;albumMenu=false
        }
    }
    var adding by rememberSaveable { mutableStateOf(false) }
    var help by rememberSaveable { mutableStateOf(false) }
    val savedCount = records.count { it.redirectTo == null && it.state != ClipState.CANCELED }
    val preferences = remember(context) { context.getSharedPreferences("preferences", Context.MODE_PRIVATE) }
    var query by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var sortName by rememberSaveable { mutableStateOf(preferences.getString("video_sort", VideoSort.NEWEST.name) ?: VideoSort.NEWEST.name) }
    val sort = runCatching { VideoSort.valueOf(sortName) }.getOrDefault(VideoSort.NEWEST)
    var sorting by remember { mutableStateOf(false) }
    var filterName by rememberSaveable { mutableStateOf(preferences.getString("video_platform_filter", "ALL") ?: "ALL") }
    val platformFilter = runCatching { GalleryFilter.valueOf(filterName) }.getOrDefault(GalleryFilter.ALL)
    var gridModeName by rememberSaveable { mutableStateOf(preferences.getString("video_grid_mode", GalleryGridMode.COMPACT.name) ?: GalleryGridMode.COMPACT.name) }
    val gridMode = runCatching { GalleryGridMode.valueOf(gridModeName) }.getOrDefault(GalleryGridMode.COMPACT)
    val gridState = rememberLazyStaggeredGridState()
    var densityAnchorKey by rememberSaveable { mutableStateOf<String?>(null) }
    var densityAnchorOffset by rememberSaveable { mutableStateOf(0) }
    val navKey = "$query|${sort.name}|${platformFilter.name}"
    var lastNavKey by rememberSaveable { mutableStateOf(navKey) }
    LaunchedEffect(navKey) {
        if (lastNavKey != navKey) {
            lastNavKey = navKey
            gridState.scrollToItem(0)
        }
    }
    fun setFilter(value: GalleryFilter) {
        filterName = value.name
        preferences.edit().putString("video_platform_filter", value.name).apply()
    }
    if(help) {
        androidx.activity.compose.BackHandler { help=false }
        WelcomeScreen(replay=true,onDone={help=false})
        return
    }
    val focus = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    fun closeSearch() { focus.clearFocus(); searchOpen = false; query = "" }
    androidx.activity.compose.BackHandler(enabled = page != LibraryPage.VIDEOS && !adding) {
        if(page==LibraryPage.ALBUMS && selectedAlbumKey!=null)selectedAlbumKey=null
        else pageName=LibraryPage.VIDEOS.name
    }
    androidx.activity.compose.BackHandler(enabled = page == LibraryPage.VIDEOS && searchOpen && !adding) { closeSearch() }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp)) {
                if(page==LibraryPage.ALBUMS && selectedAlbum!=null) {
                    KlipsPushedHeader(selectedAlbum.title,onBack={selectedAlbumKey=null}) {
                        if(selectedAlbum.customId!=null) {
                            IconButton(onClick={addAlbumMembers=true}){Icon(painterResource(R.drawable.ic_plus),contentDescription="Добавить видео в альбом")}
                            Box {
                                IconButton(onClick={albumMenu=true}){Icon(painterResource(R.drawable.ic_more),contentDescription="Действия с альбомом")}
                                DropdownMenu(expanded=albumMenu,onDismissRequest={albumMenu=false}){
                                    DropdownMenuItem(text={Text("Переименовать")},onClick={albumMenu=false;renameAlbum=true})
                                    DropdownMenuItem(text={Text("Удалить альбом",color=Omb.colors.error)},onClick={albumMenu=false;deleteAlbum=true})
                                }
                            }
                        }
                    }
                } else KlipsRootHeader(if (page == LibraryPage.VIDEOS) "Клипс" else page.label) {
                    if (page == LibraryPage.VIDEOS && savedCount > 0) {
                        IconButton(onClick = { if (searchOpen) closeSearch() else searchOpen = true }) {
                            Icon(painterResource(if (searchOpen) R.drawable.ic_close else R.drawable.ic_search),
                                contentDescription = if (searchOpen) "Закрыть поиск" else "Поиск видео")
                        }
                        Box {
                            IconButton(onClick = { sorting = true }) {
                                Icon(painterResource(R.drawable.ic_sort), contentDescription = "Сортировка видео",
                                    tint = if (platformFilter != GalleryFilter.ALL) Omb.colors.primary else Omb.colors.text)
                            }
                            DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                                DropdownMenuItem(text = { Text("Порядок", style = Omb.text.meta, color = Omb.colors.primary) }, enabled = false, onClick = {})
                                VideoSort.entries.forEach { option ->
                                    DropdownMenuItem(text = {
                                        Text(option.label, fontWeight = if (option == sort) FontWeight.Bold else FontWeight.Normal)
                                    }, onClick = {
                                        sortName = option.name
                                        preferences.edit().putString("video_sort", sortName).apply()
                                        sorting = false
                                    })
                                }
                                androidx.compose.material3.HorizontalDivider()
                                DropdownMenuItem(text = { Text("Источник", style = Omb.text.meta, color = Omb.colors.primary) }, enabled = false, onClick = {})
                                GalleryFilter.entries.filter { value ->
                                    value == GalleryFilter.ALL || value == platformFilter ||
                                        records.any { it.redirectTo == null && it.state != ClipState.CANCELED && matchesGalleryFilter(it.link, value) }
                                }.forEach { value ->
                                    DropdownMenuItem(text = { Text(value.label, fontWeight = if (platformFilter == value) FontWeight.Bold else FontWeight.Normal) },
                                        onClick = { setFilter(value); sorting = false })
                                }
                                androidx.compose.material3.HorizontalDivider()
                                DropdownMenuItem(text = { Text("Размер миниатюр", style = Omb.text.meta, color = Omb.colors.primary) }, enabled = false, onClick = {})
                                GalleryGridMode.entries.forEach { mode ->
                                    DropdownMenuItem(text = { Text(mode.label, fontWeight = if (gridMode == mode) FontWeight.Bold else FontWeight.Normal) },
                                        onClick = {
                                            if(mode!=gridMode) {
                                                densityAnchorKey=gridState.layoutInfo.visibleItemsInfo.firstOrNull{it.index==gridState.firstVisibleItemIndex}?.key?.toString()
                                                densityAnchorOffset=gridState.firstVisibleItemScrollOffset
                                                gridModeName=mode.name
                                                preferences.edit().putString("video_grid_mode",mode.name).apply()
                                            }
                                            sorting=false
                                        })
                                }
                            }
                        }
                    }
                    if(page==LibraryPage.ALBUMS) {
                        IconButton(onClick={createAlbum=true}){
                            Surface(color=Omb.colors.primary,shape=KlipsShapes.pill,modifier=Modifier.size(38.dp)){
                                Box(contentAlignment=Alignment.Center){Icon(painterResource(R.drawable.ic_plus),contentDescription="Создать альбом",tint=Omb.colors.onPrimary)}
                            }
                        }
                    } else if (page != LibraryPage.SETTINGS) {
                        IconButton(onClick = { adding = true }, modifier = Modifier.testTag("add-link-action")) {
                            Surface(color = Omb.colors.primary, shape = KlipsShapes.pill, modifier = Modifier.size(38.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(painterResource(R.drawable.ic_plus), contentDescription = "Добавить ссылку", tint = Omb.colors.onPrimary)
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
                        shape = KlipsShapes.inner,
                        colors = klipsFilledFieldColors())
                    LaunchedEffect(Unit) { searchFocus.requestFocus() }
                }
                if (page == LibraryPage.VIDEOS && platformFilter != GalleryFilter.ALL) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(platformFilter.label, modifier = Modifier.weight(1f), color = Omb.colors.textSecondary, style = Omb.text.rowSub)
                        TextButton(onClick = { setFilter(GalleryFilter.ALL) }) { Text("Сбросить фильтр") }
                    }
                }
            }
        },
        bottomBar = {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact=maxWidth<390.dp && LocalDensity.current.fontScale>=1.3f
                NavigationBar(containerColor = Omb.colors.surfaceContainer) {
                    LibraryPage.entries.forEach { target ->
                        NavigationBarItem(selected = target == page, onClick = { pageName = target.name },
                            modifier=Modifier.testTag("nav-${target.name.lowercase()}"),
                            alwaysShowLabel=!compact,
                            colors=NavigationBarItemDefaults.colors(selectedIconColor=Omb.colors.primary,selectedTextColor=Omb.colors.primary,indicatorColor=Omb.colors.primaryContainer),
                            icon = { Icon(painterResource(target.icon), contentDescription = if(compact)target.label else null) },
                            label = { Text(target.label, style = Omb.text.navLabel, maxLines=1, overflow=TextOverflow.Ellipsis, textAlign=androidx.compose.ui.text.style.TextAlign.Center) })
                    }
                }
            }
        }
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).imePadding()) {
            when (page) {
                LibraryPage.VIDEOS -> VideoLibrary(records, updater, query, sort, platformFilter, gridMode, gridState,
                    onAdd = { adding = true }, densityAnchorKey=densityAnchorKey,densityAnchorOffset=densityAnchorOffset,
                    onDensityRestored={densityAnchorKey=null})
                LibraryPage.ALBUMS -> if(selectedAlbum==null) AlbumsOverview(albums){selectedAlbumKey=it} else AlbumDetailGrid(selectedAlbum)
                LibraryPage.SETTINGS -> SettingsPage(updater,onHelp={help=true})
            }
        }
    }
    if(createAlbum)AlbumNameDialog(onDismiss={createAlbum=false}){name->
        val id=ClipStore.get(context).createAlbum(name)?:return@AlbumNameDialog false
        withContext(Dispatchers.Main){selectedAlbumKey="custom/$id"}
        true
    }
    val customAlbum=selectedAlbum?.customId
    if(renameAlbum && customAlbum!=null)AlbumNameDialog(initial=selectedAlbum?.title.orEmpty(),onDismiss={renameAlbum=false}){name->
        ClipStore.get(context).renameAlbum(customAlbum,name)
    }
    if(addAlbumMembers && customAlbum!=null)AlbumPickerDialog(customAlbum,records,albumData.memberships[customAlbum].orEmpty()){addAlbumMembers=false}
    if(deleteAlbum && customAlbum!=null)AlertDialog(onDismissRequest={deleteAlbum=false},
        title={Text("Удалить альбом?")},text={Text("Все видео останутся в ленте и галерее.")},
        confirmButton={TextButton(onClick={
            deleteAlbum=false
            scope.launch{if(withContext(Dispatchers.IO){ClipStore.get(context).deleteAlbum(customAlbum)})selectedAlbumKey=null}
        }){Text("Удалить альбом",color=Omb.colors.error)}},
        dismissButton={TextButton(onClick={deleteAlbum=false}){Text("Отмена")}})
    if (adding) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { adding = false }, sheetState = state,
            containerColor = Omb.colors.surface, shape = KlipsShapes.sheet) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = KlipsSpace.gutter, vertical = KlipsSpace.gap)) {
                DownloadForm("", false, notifications, onClose = { adding = false }) { id ->
                    pageName = LibraryPage.VIDEOS.name
                    adding = false
                    scope.launch { gridState.scrollToItem(0) }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class,ExperimentalMaterial3Api::class)
@Composable
private fun VideoLibrary(records: List<ClipRecord>, updater: UpdateController, query: String, sort: VideoSort,
    filter: GalleryFilter, gridMode: GalleryGridMode, gridState: androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState,
    onAdd: () -> Unit,densityAnchorKey:String?,densityAnchorOffset:Int,onDensityRestored:()->Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val lifecycle by owner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val noNotifications = remember(lifecycle, records) { !downloadNotificationsAvailable(context) }
    val pendingShare = records.firstOrNull { it.state == ClipState.DONE && it.sharePending && it.uri != null }.takeIf { noNotifications }
    val visible = remember(records, query, sort, filter) { filteredGalleryFeed(records, query, sort, filter) }
    val sections = remember(visible, sort) { gallerySections(visible, sort) }
    val savedCount = records.count { it.redirectTo==null&&it.state == ClipState.DONE }
    var dateLevel by rememberSaveable { mutableStateOf<String?>(null) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var bulkDelete by rememberSaveable { mutableStateOf(false) }
    var bulkAlbum by rememberSaveable { mutableStateOf(false) }
    var confirmSilentBulk by rememberSaveable { mutableStateOf(false) }
    var preparingShare by remember { mutableStateOf(false) }
    LaunchedEffect(gridMode,densityAnchorKey) {
        val key=densityAnchorKey ?: return@LaunchedEffect
        val updateCount=if(updater.candidate!=null)1 else 0
        val extra=updateCount+(if(pendingShare!=null)1 else 0)
        val anchor=when {
            key=="available-update" && updateCount==1->0
            pendingShare!=null && key=="pending-share-"+pendingShare.id->updateCount
            else->galleryKeyIndex(sections,key)?.plus(extra)
        }
        if(anchor!=null)gridState.scrollToItem(anchor,densityAnchorOffset.coerceAtLeast(0))
        onDensityRestored()
    }
    val scope=rememberCoroutineScope()
    val chosen=visible.filter{it.state==ClipState.DONE&&it.id in selection}
    fun finishSelection(){ selecting=false;selection=arrayListOf() }
    fun shareChosen(){
        if(preparingShare)return
        if(chosen.size>200){Toast.makeText(context,"За раз можно отправить до 200 видео",Toast.LENGTH_SHORT).show();return}
        val uris=chosen.mapNotNull{it.uri?.let(Uri::parse)}
        if(uris.size!=chosen.size||uris.isEmpty())return
        preparingShare=true
        scope.launch {
            try {
                if(ClipGallery.shareMultiple(context,uris))finishSelection()
                else Toast.makeText(context,"Не удалось открыть выбранные видео",Toast.LENGTH_SHORT).show()
            } finally { preparingShare=false }
        }
    }
    androidx.activity.compose.BackHandler(selecting){finishSelection()}
    LaunchedEffect(visible.map{it.id}) { selection=ArrayList(selection.filter{id->visible.any{it.id==id&&it.state==ClipState.DONE}}) }
    Column(Modifier.fillMaxSize()) {
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Adaptive(minSize = if (gridMode == GalleryGridMode.COMPACT) 105.dp
            else if (LocalDensity.current.fontScale >= 1.3f) 188.dp else 152.dp),
        state = gridState,
        modifier = Modifier.fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(if (gridMode == GalleryGridMode.COMPACT) 4.dp else 8.dp),
        verticalItemSpacing = if (gridMode == GalleryGridMode.COMPACT) 4.dp else 8.dp
    ) {
        if (updater.candidate != null) item(key="available-update",span=StaggeredGridItemSpan.FullLine) { GalleryUpdateStrip(updater) }
        pendingShare?.let { row -> item(key="pending-share-"+row.id,span=StaggeredGridItemSpan.FullLine) { PendingShareCard(row) } }
        if (visible.isEmpty()) item(span = StaggeredGridItemSpan.FullLine) {
            if (savedCount == 0) EmptyLibrary(onAdd) else Surface(shape = KlipsShapes.banner, color = Omb.colors.surfaceContainer) {
                Text("Ничего не найдено.", Modifier.padding(22.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
        sections.forEach { section ->
            if (section.label != null) item(key = "date-${section.key}", span = StaggeredGridItemSpan.FullLine) {
                Text(section.label, style = Omb.text.cardTitle, color = Omb.colors.text,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
            }
            items(section.records, key = { it.id }) { row ->
                if(row.state==ClipState.DONE) VideoTile(row, compact = gridMode == GalleryGridMode.COMPACT,
                    open = { PlayerActivity.open(context, row.id, query, sort, filter) },
                    selecting=selecting,selected=row.id in selection,onSelect={
                        selection=ArrayList(if(row.id in selection)selection.filter{it!=row.id}else selection+row.id)
                    })
                else GalleryPendingTile(row,gridMode==GalleryGridMode.COMPACT)
            }
        }
    }
    if(selecting) {
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
            Text("Выбрано: "+chosen.size,modifier=Modifier.weight(1f),style=Omb.text.cardTitle)
            TextButton(onClick=::finishSelection){Text("Готово")}
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=8.dp),horizontalArrangement=Arrangement.SpaceEvenly){
            TextButton(enabled=chosen.isNotEmpty()&&!preparingShare,onClick={
                if(chosen.any{it.silent})confirmSilentBulk=true else shareChosen()
            }){Text(if(preparingShare)"Подготовка…" else "Поделиться")}
            TextButton(enabled=chosen.isNotEmpty(),onClick={bulkAlbum=true}){Text("В альбом")}
            TextButton(enabled=chosen.isNotEmpty(),onClick={bulkDelete=true}){Text("Удалить",color=Omb.colors.error)}
        }
    } else if(visible.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=8.dp,vertical=2.dp),horizontalArrangement=Arrangement.Center,
            verticalAlignment=Alignment.CenterVertically) {
            if(sort!=VideoSort.TITLE)TimelineLevel.entries.reversed().forEach { level ->
                TextButton(onClick={
                    if(level==TimelineLevel.ALL)scope.launch{gridState.animateScrollToItem(0)}
                    else dateLevel=level.name
                }){Text(level.label,style=Omb.text.rowSub,color=if(level==TimelineLevel.ALL)Omb.colors.primary else Omb.colors.textSecondary)}
            }
            if(visible.any{it.state==ClipState.DONE})TextButton(onClick={selecting=true}){Text("Выбрать")}
        }
    }
    }
    if(confirmSilentBulk)AlertDialog(onDismissRequest={confirmSilentBulk=false},title={Text("Не все видео со звуком")},
        text={Text("В выбранных роликах есть видео, для которых источник не предоставил звук.")},
        confirmButton={TextButton(onClick={confirmSilentBulk=false;shareChosen()}){Text("Поделиться")}},
        dismissButton={TextButton(onClick={confirmSilentBulk=false}){Text("Отмена")}})
    if(bulkDelete)AlertDialog(onDismissRequest={bulkDelete=false},title={Text("Удалить выбранные видео?")},
        text={Text("Будут удалены из Клипса и галереи: ${chosen.size}.")},
        confirmButton={TextButton(onClick={
            val ids=chosen.map{it.id};bulkDelete=false
            scope.launch {
                val removed=ids.count{ClipGallery.deleteSaved(context,it)}
                if(removed!=ids.size)Toast.makeText(context,"Удалено: $removed из ${ids.size}",Toast.LENGTH_SHORT).show()
                finishSelection()
            }
        }){Text("Удалить",color=Omb.colors.error)}},
        dismissButton={TextButton(onClick={bulkDelete=false}){Text("Отмена")}})
    if(bulkAlbum) {
        val albums=rememberAlbumData().albums
        AlertDialog(onDismissRequest={bulkAlbum=false},title={Text("Добавить в альбом")},text={
            Column(Modifier.verticalScroll(rememberScrollState())){
                if(albums.isEmpty())Text("Сначала создайте альбом во вкладке «Альбомы».")
                albums.forEach{album->TextButton(onClick={
                    val ids=chosen.map{it.id}.toSet()
                    scope.launch {
                        val ok=withContext(Dispatchers.IO){ClipStore.get(context).updateAlbumMembers(album.id,ids,emptySet())}
                        bulkAlbum=false
                        if(ok)finishSelection() else Toast.makeText(context,"Не удалось добавить видео",Toast.LENGTH_SHORT).show()
                    }
                },modifier=Modifier.fillMaxWidth()){Text(album.name)}}
            }
        },confirmButton={TextButton(onClick={bulkAlbum=false}){Text("Закрыть")}})
    }
    val chosenLevel=dateLevel?.let{runCatching{TimelineLevel.valueOf(it)}.getOrNull()}
    if(chosenLevel!=null) {
        val periods=remember(visible,chosenLevel){timelinePeriods(visible,chosenLevel,timestamp={it.activityAt})}
        val sheet=rememberModalBottomSheetState(skipPartiallyExpanded=true)
        ModalBottomSheet(onDismissRequest={dateLevel=null},sheetState=sheet,containerColor=Omb.colors.surface,shape=KlipsShapes.sheet) {
            Column(Modifier.fillMaxWidth().padding(horizontal=16.dp)) {
                KlipsSheetHeader(if(chosenLevel==TimelineLevel.YEARS)"Перейти к году" else "Перейти к месяцу"){dateLevel=null}
                LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false),contentPadding=PaddingValues(bottom=20.dp)) {
                    items(periods,key={it.key}){period->
                        Row(Modifier.fillMaxWidth().clickable {
                            dateLevel=null
                            val index=galleryAnchorIndex(sections,period.anchorId)
                            if(index!=null)scope.launch{
                                val extra=(if(updater.candidate!=null)1 else 0)+(if(pendingShare!=null)1 else 0)
                                gridState.scrollToItem(index+extra)
                            }
                        }.padding(vertical=16.dp,horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(period.label,modifier=Modifier.weight(1f),style=Omb.text.cardTitle)
                            Text(period.records.size.toString(),style=Omb.text.rowSub,color=Omb.colors.textSecondary)
                        }
                    }
                }
            }
        }
    }

}

@Composable
private fun PendingShareCard(record: ClipRecord) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Surface(shape = KlipsShapes.inner, color = MaterialTheme.colorScheme.secondaryContainer) {
        KlipsAdaptiveActionRow(Modifier.padding(KlipsSpace.gutter), label = {
            Column {
                Text(if (record.silent) "Источник без звука" else "Готово к отправке",
                    style = Omb.text.rowTitle)
                Text(record.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
        }, action = {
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
        })
    }
}

@Composable
private fun EmptyLibrary(onAdd: () -> Unit) {
    Surface(shape = KlipsShapes.hero, color = Omb.colors.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = KlipsShapes.group) {
                Icon(painterResource(R.drawable.ic_library), contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(20.dp).size(34.dp))
            }
            Text("Ваши видео будут здесь", style = Omb.text.hero)
            Text("Добавьте ссылку или отправьте ролик в Клипс из другого приложения.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            KlipsPillButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Text("Добавить ссылку") }
        }
    }
}

internal data class Preview(val exists: Boolean, val bitmap: Bitmap?)
internal object GalleryPreviews {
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VideoTile(record: ClipRecord, compact: Boolean, open: () -> Unit, removeFromAlbum: (() -> Unit)? = null,
    selecting:Boolean=false,selected:Boolean=false,onSelect:()->Unit={}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by rememberSaveable(record.id) { mutableStateOf(false) }
    var confirm by rememberSaveable(record.id) { mutableStateOf(false) }
    var chooseAlbum by rememberSaveable(record.id){mutableStateOf(false)}
    var deleting by remember { mutableStateOf(false) }
    val preview by produceState<Preview?>(null, record.uri, record.updated) {
        value = record.uri?.let { withContext(Dispatchers.IO) { GalleryPreviews.get(context, it) } }
    }
    val exists = preview?.exists == true
    Box(Modifier.fillMaxWidth().testTag("video-${record.id}").aspectRatio(if (compact) 3f/4f else record.aspectRatio)
        .clip(if (compact) KlipsShapes.mediaCompact else KlipsShapes.inner)
        .semantics { contentDescription = record.displayTitle + (if(record.silent) ", без звука" else "") + (if(preview?.exists == false) ", файл недоступен" else "") }
        .combinedClickable(onClickLabel = if(selecting)"Выбрать видео" else "Открыть видео", onLongClickLabel = if(selecting)"Выбрать видео" else "Действия с видео",
            onClick = { if(selecting)onSelect() else if (exists) open() }, onLongClick = { if(selecting)onSelect() else menu = true })) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
                if (preview?.bitmap != null) Image(preview!!.bitmap!!.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.fillMaxSize().testTag("thumbnail-${record.id}"), contentScale = ContentScale.Crop)
                else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (preview?.exists == false) Text("Нет файла", style = Omb.text.meta, color = Omb.colors.textSecondary)
                    else Icon(painterResource(R.drawable.ic_play), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
                }
            }
            SourceBadge(record.link, Modifier.align(Alignment.TopStart).padding(7.dp))
            Box(Modifier.align(Alignment.TopEnd)) {
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Открыть") }, enabled = exists, onClick = { menu = false; open() })
                    DropdownMenuItem(text = { Text(if (record.silent) "Поделиться без звука" else "Поделиться") }, enabled = exists,
                        onClick = { menu = false; record.uri?.let { if (ClipGallery.share(context, Uri.parse(it))) ClipQueue.markShareOpened(context, record.id) } })
                    DropdownMenuItem(text = { Text("В альбом") }, enabled=exists,onClick={menu=false;chooseAlbum=true})
                    if(removeFromAlbum!=null)DropdownMenuItem(text={Text("Убрать из альбома")},onClick={menu=false;removeFromAlbum()})
                    DropdownMenuItem(text = { Text("Удалить", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; confirm = true })
                }
            }
            record.durationLabel?.let { duration ->
                Surface(color = Color.Black.copy(alpha = .65f), shape = KlipsShapes.badge,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
                    Text(duration, Modifier.padding(horizontal = 5.dp, vertical = 2.dp), color = Color.White,
                        style = Omb.text.meta.copy(fontFamily = Bricolage))
                }
            }
            if(selecting)Surface(Modifier.align(Alignment.TopEnd).padding(5.dp),shape=CircleShape,color=Omb.colors.surface) {
                Checkbox(checked=selected,onCheckedChange={onSelect()},modifier=Modifier.size(42.dp))
            }
            if (!selecting && record.silent) Surface(color = Color.Black.copy(alpha = .7f), shape = KlipsShapes.badge,
                modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(23.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_muted), contentDescription = "Без звука", tint = Color.White, modifier = Modifier.size(15.dp))
                }
            }
    }
    if(chooseAlbum)AlbumChooserDialog(record.id){chooseAlbum=false}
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsPage(updater: UpdateController,onHelp:()->Unit) {
    val context = LocalContext.current
    val theme by remember(context) { ThemePrefs.flow(context) }.collectAsStateWithLifecycle()
    var agreed by remember { mutableStateOf(hasConsent(context)) }
    var showLicenses by remember { mutableStateOf(false) }
    var shareMode by remember { mutableStateOf(IncomingSharePrefs.get(context)) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(KlipsSpace.gap)) {
        KlipsGroup {
                Text("Оформление", style = Omb.text.cardTitle)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClipTheme.entries.forEach { mode -> KlipsChoice(label = mode.label, selected = theme == mode, onClick = { ThemePrefs.set(context, mode) }, onGroup = true) }
                }
        }
        KlipsGroup {
                Text("Версия ${BuildConfig.VERSION_NAME}", style = Omb.text.cardTitle)
                if (updater.available) KlipsPillButton(onClick = { updater.check(true) }, enabled = !updater.busy, modifier = Modifier.fillMaxWidth()) { Text("Проверить обновления") }
                else Text("Тестовая сборка. Обновления из Releases доступны в релизной версии.", style = MaterialTheme.typography.bodySmall)
                UpdateCard(updater)
        }
        KlipsGroup {
            Text("После загрузки", style = Omb.text.cardTitle)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(KlipsSpace.smallGap)) {
                IncomingShareMode.entries.forEach { mode ->
                    KlipsChoice(label = mode.label, selected = mode == shareMode, onClick = {
                        shareMode = mode
                        IncomingSharePrefs.set(context, mode)
                    }, onGroup = true)
                }
            }
            Text(if (shareMode == IncomingShareMode.IMMEDIATE)
                "Пока Клипс открыт, меню отправки появится само. Если закрыть экран — уведомление."
                else "Клипс не открывается. Нажмите «Поделиться» в уведомлении.",
                style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
        KlipsGroup {
                Text("Скачивание", style = Omb.text.cardTitle)
                Text("Только свои ролики или с разрешением. Исходные отметки сохраняются.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (agreed) TextButton(onClick = { agreed = false; ClipQueue.revokeConsent(context) }) { Text("Отозвать согласие") }
                Text("Локальный движок · сервер не требуется", style=Omb.text.rowSub, color=Omb.colors.textSecondary)
                Text("Папка Movies/Клипс", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        KlipsGroup {
            Text("Поддерживаемые платформы",style=Omb.text.cardTitle)
            SupportedPlatformStrip()
            TextButton(onClick=onHelp,modifier=Modifier.testTag("replay-welcome")){Text("Как пользоваться")}
        }
        Text("yt-dlp ${BuildConfig.ENGINE_VERSION} · GPLv3", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { showLicenses = true }) { Text("Лицензии открытого ПО") }
    }
    if (showLicenses) LicenseDialog { showLicenses = false }
}

/** A pending row occupies its future media position. Stable grid keys keep the tile
 * in place as the same durable row becomes a real thumbnail. */
@Composable
private fun GalleryPendingTile(record:ClipRecord,compact:Boolean) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var details by rememberSaveable(record.id){mutableStateOf(false)}
    val failed=record.state==ClipState.FAILED
    val status=when(record.state){
        ClipState.QUEUED->"В очереди"
        ClipState.PUBLISHING->"Сохранение"
        ClipState.FAILED->"Ошибка"
        else->if(record.progress>=0) "${record.progress}%" else "Загрузка"
    }
    Surface(Modifier.fillMaxWidth().aspectRatio(if(compact)3f/4f else record.aspectRatio)
        .testTag("video-"+record.id).clickable{details=true},
        shape=if(compact)KlipsShapes.mediaCompact else KlipsShapes.inner,color=Omb.colors.surfaceContainer) {
        Box(Modifier.fillMaxSize()) {
            SourceBadge(record.link,Modifier.align(Alignment.TopStart).padding(7.dp))
            Column(Modifier.align(Alignment.Center).padding(10.dp),horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(!failed) {
                    if(record.progress<0||record.state==ClipState.PUBLISHING)LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress={record.progress.coerceIn(0,100)/100f},modifier=Modifier.fillMaxWidth())
                }
                Text(status,style=Omb.text.meta,color=if(failed)Omb.colors.error else Omb.colors.textSecondary,maxLines=2)
            }
            IconButton(onClick={details=true},modifier=Modifier.align(Alignment.TopEnd)) {
                Icon(painterResource(R.drawable.ic_more),contentDescription="Действия с загрузкой")
            }
        }
    }
    if(details)AlertDialog(onDismissRequest={details=false},
        title={Text(record.link.platform.label)},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(if(failed)record.error?.label.orEmpty().ifBlank{"Не удалось загрузить видео"} else status)
                if(!failed)Text("Загрузка продолжится, если закрыть это окно.")
            }
        },confirmButton={TextButton(onClick={
            details=false
            scope.launch(Dispatchers.IO){if(failed)ClipQueue.retry(context,record.id) else ClipQueue.cancel(context,record.id)}
        }){Text(if(failed)"Повторить" else "Отменить загрузку",color=if(failed)Omb.colors.primary else Omb.colors.error)}},
        dismissButton={TextButton(onClick={
            details=false
            if(failed)scope.launch(Dispatchers.IO){ClipStore.get(context).forget(record.id)}
        }){Text(if(failed)"Убрать" else "Закрыть")}})
}

@Composable
private fun GalleryUpdateStrip(controller:UpdateController) {
    if(controller.candidate==null)return
    Surface(color=Omb.colors.primaryContainer,shape=KlipsShapes.inner) {
        KlipsAdaptiveActionRow(Modifier.padding(horizontal=12.dp,vertical=4.dp),label={
            Column {
                Text("Доступно обновление",style=Omb.text.rowSub,color=Omb.colors.onPrimaryContainer)
                if(controller.busy&&controller.progress>=0)LinearProgressIndicator(progress={controller.progress/100f},modifier=Modifier.fillMaxWidth())
            }
        },action={TextButton(onClick=controller::downloadOrInstall,enabled=!controller.busy){Text("Обновить")}})
    }
}
