package app.falseheat.clips

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberAlbumData(): AlbumData {
    val context=LocalContext.current
    val store=remember(context){ClipStore.get(context)}
    val flow=remember(store){store.changes.map{withContext(Dispatchers.IO){store.albumData()}}}
    return flow.collectAsStateWithLifecycle(initialValue=AlbumData()).value
}

@Composable
private fun AlbumCover(album:LibraryAlbum,modifier:Modifier=Modifier) {
    val context=LocalContext.current
    val first=album.records.firstOrNull()
    val preview by produceState<Preview?>(null,first?.uri){value=first?.uri?.let{withContext(Dispatchers.IO){GalleryPreviews.get(context,it)}}}
    Box(modifier.clip(KlipsShapes.inner),contentAlignment=Alignment.Center) {
        Surface(color=Omb.colors.surfaceContainer,modifier=Modifier.fillMaxSize()) {
            if(preview?.bitmap!=null)Image(preview!!.bitmap!!.asImageBitmap(),contentDescription=null,
                modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            else Box(contentAlignment=Alignment.Center){
                Icon(painterResource(R.drawable.ic_albums),contentDescription=null,tint=Omb.colors.textSecondary,modifier=Modifier.size(36.dp))
            }
        }
        if(album.source!=null && first!=null)SourceBadge(first.link,Modifier.align(Alignment.TopStart).padding(6.dp))
    }
}

@Composable
internal fun AlbumsOverview(albums:List<LibraryAlbum>,onOpen:(String)->Unit) {
    val source=albums.filter{it.source!=null}
    val custom=albums.filter{it.customId!=null}
    LazyVerticalGrid(columns=GridCells.Adaptive(minSize=if(LocalDensity.current.fontScale>=1.3f)180.dp else 132.dp),
        modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(KlipsSpace.gutter),
        horizontalArrangement=Arrangement.spacedBy(KlipsSpace.gap),verticalArrangement=Arrangement.spacedBy(KlipsSpace.gap)) {
        fun section(title:String,list:List<LibraryAlbum>) {
            item(span={GridItemSpan(maxLineSpan)}){Text(title,style=Omb.text.cardTitle,color=Omb.colors.text)}
            items(list,key={it.key}){album->
                Column(Modifier.fillMaxWidth().clip(KlipsShapes.inner).clickable{onOpen(album.key)}.testTag("album-${album.key}"),
                    verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    AlbumCover(album,Modifier.fillMaxWidth().aspectRatio(1f))
                    Text(album.title,style=Omb.text.rowTitle,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text(album.records.size.toString(),style=Omb.text.meta,color=Omb.colors.textSecondary)
                }
            }
        }
        if(source.isNotEmpty())section("Источники",source)
        section("Мои альбомы",custom)
        if(custom.isEmpty())item(span={GridItemSpan(maxLineSpan)}) {
            KlipsGroup { Text("Создайте первый альбом",style=Omb.text.cardTitle);Text("Ролики останутся в общей ленте.",style=Omb.text.rowSub,color=Omb.colors.textSecondary) }
        }
    }
}

@Composable
internal fun AlbumDetailGrid(album:LibraryAlbum) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val sections=remember(album.records){gallerySections(album.records,VideoSort.NEWEST)}
    LazyVerticalStaggeredGrid(columns=StaggeredGridCells.Adaptive(minSize=105.dp),
        modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(KlipsSpace.gutter),
        horizontalArrangement=Arrangement.spacedBy(4.dp),verticalItemSpacing=4.dp) {
        if(album.records.isEmpty())item(span=StaggeredGridItemSpan.FullLine) {
            KlipsGroup{Text("Альбом пуст",style=Omb.text.cardTitle);Text("Добавьте видео из ленты.",style=Omb.text.rowSub,color=Omb.colors.textSecondary)}
        }
        sections.forEach{section->
            if(section.label!=null)item(key="album-date-${section.key}",span=StaggeredGridItemSpan.FullLine) {
                Text(section.label,style=Omb.text.cardTitle,modifier=Modifier.padding(top=8.dp,bottom=4.dp))
            }
            items(section.records,key={it.id}){row->
                val remove: (() -> Unit)? = album.customId?.let { albumId ->
                    {
                        scope.launch(Dispatchers.IO) { ClipStore.get(context).updateAlbumMembers(albumId,emptySet(),setOf(row.id)) }
                        Unit
                    }
                }
                VideoTile(row,compact=true,open={PlayerActivity.open(context,row.id,albumKey=album.key)},removeFromAlbum=remove)
            }
        }
    }
}

/** Reusable name editor for create and rename. No files are touched. */
@Composable
internal fun AlbumNameDialog(initial:String="",onDismiss:()->Unit,onSaved:suspend(String)->Boolean) {
    var name by rememberSaveable(initial){mutableStateOf(initial)}
    var busy by remember{mutableStateOf(false)}
    var failed by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},
        title={Text(if(initial.isEmpty())"Новый альбом" else "Переименовать альбом",style=Omb.text.barTitle)},
        text={Column(verticalArrangement=Arrangement.spacedBy(KlipsSpace.smallGap)) {
            TextField(value=name,onValueChange={name=it.take(60);failed=false},label={Text("Название")},
                singleLine=true,modifier=Modifier.fillMaxWidth().testTag("album-name"),shape=KlipsShapes.inner,colors=klipsFilledFieldColors())
            if(failed)Text("Такое название уже используется или недопустимо.",color=Omb.colors.error,style=Omb.text.rowSub)
        }},
        confirmButton={TextButton(enabled=!busy&&cleanAlbumName(name)!=null,onClick={
            busy=true;scope.launch{
                val ok=withContext(Dispatchers.IO){onSaved(name)}
                busy=false;if(ok)onDismiss()else failed=true
            }
        }){Text(if(initial.isEmpty())"Создать" else "Сохранить")}},
        dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text("Отмена")}})
}

@Composable
private fun PickerClipRow(row:ClipRecord,checked:Boolean,enabled:Boolean,toggle:()->Unit) {
    val context=LocalContext.current
    val preview by produceState<Preview?>(null,row.uri){value=row.uri?.let{withContext(Dispatchers.IO){GalleryPreviews.get(context,it)}}}
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clip(KlipsShapes.small).clickable(enabled=enabled,onClick=toggle),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Surface(color=Omb.colors.surfaceContainer,shape=KlipsShapes.small,modifier=Modifier.size(48.dp)) {
            if(preview?.bitmap!=null)Image(preview!!.bitmap!!.asImageBitmap(),contentDescription=null,modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            else Box(contentAlignment=Alignment.Center){Icon(painterResource(R.drawable.ic_play),contentDescription=null)}
        }
        Column(Modifier.weight(1f)){Text(row.displayTitle,style=Omb.text.rowTitle,maxLines=2,overflow=TextOverflow.Ellipsis)}
        Checkbox(checked=checked,enabled=enabled,onCheckedChange={toggle()})
    }
}

/** Edit membership of one custom album. A clip can be in many albums. */
@Composable
internal fun AlbumPickerDialog(albumId:String,records:List<ClipRecord>,initial:Set<String>,onDismiss:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var selected by remember(albumId){mutableStateOf(initial.toSet())}
    var busy by remember{mutableStateOf(false)}
    var failed by remember{mutableStateOf(false)}
    val saved=libraryVideos(records,"",VideoSort.NEWEST)
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},title={Text("Добавить видео",style=Omb.text.barTitle)},
        text={LazyColumn(Modifier.fillMaxWidth().heightIn(max=400.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            items(saved,key={it.id}){row->PickerClipRow(row,row.id in selected,!busy){selected=if(row.id in selected)selected-row.id else selected+row.id}}
            if(saved.isEmpty())item{Text("В ленте пока нет видео.")}
            if(failed)item{Text("Не удалось сохранить альбом.",color=Omb.colors.error)}
        }},
        confirmButton={TextButton(enabled=!busy,onClick={
            busy=true;val snapshot=selected
            scope.launch{
                val ok=withContext(Dispatchers.IO){ClipStore.get(context).updateAlbumMembers(albumId,snapshot-initial,initial-snapshot)}
                busy=false;if(ok)onDismiss()else failed=true
            }
        }){Text("Готово")}},dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text("Отмена")}})
}

/** From a video, select custom albums without changing the source collections. */
@Composable
internal fun AlbumChooserDialog(clipId:String,onDismiss:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val data=rememberAlbumData()
    val initial=data.memberships.filterValues{clipId in it}.keys
    var edited by remember(clipId){mutableStateOf<Set<String>?>(null)}
    val selected=edited?:initial
    var newAlbum by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var failed by remember{mutableStateOf(false)}
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},title={Text("В альбом",style=Omb.text.barTitle)},
        text={Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
            TextButton(onClick={newAlbum=true}){Icon(painterResource(R.drawable.ic_plus),contentDescription=null);Text("Новый альбом")}
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=340.dp)){
                items(data.albums,key={it.id}){album->
                    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable{
                        edited=if(album.id in selected)selected-album.id else selected+album.id
                    },verticalAlignment=Alignment.CenterVertically){
                        Text(album.name,modifier=Modifier.weight(1f),style=Omb.text.rowTitle)
                        Checkbox(checked=album.id in selected,onCheckedChange={
                            edited=if(album.id in selected)selected-album.id else selected+album.id
                        })
                    }
                }
                if(data.albums.isEmpty())item{Text("Соберите первый альбом.",style=Omb.text.rowSub)}
            }
            if(failed)Text("Не удалось сохранить альбомы.",color=Omb.colors.error)
        }},
        confirmButton={TextButton(enabled=!busy,onClick={
            busy=true;val snapshot=selected
            scope.launch{
                val ok=withContext(Dispatchers.IO){ClipStore.get(context).updateClipAlbums(clipId,snapshot-initial,initial-snapshot)}
                busy=false;if(ok)onDismiss()else failed=true
            }
        }){Text("Готово")}},
        dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text("Отмена")}})
    if(newAlbum)AlbumNameDialog(onDismiss={newAlbum=false}){name->
        val id=ClipStore.get(context).createAlbum(name)?:return@AlbumNameDialog false
        // New album appears in the parent and is selected; user confirms once.
        withContext(Dispatchers.Main){edited=selected+id}
        true
    }
}
