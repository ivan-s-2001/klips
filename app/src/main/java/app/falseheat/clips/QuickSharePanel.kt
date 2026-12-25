package app.falseheat.clips

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Tiny ordinary Activity panel over the explicitly invoked source. It owns
 * no overlay permission or persistent window. System motion scale is respected
 * by Compose animation; the actual chooser starts as soon as the lifecycle permits. */
@Composable
internal fun QuickSharePanel(
    row:ClipRecord?, modifier:Modifier=Modifier,
    onBackground:()->Unit,onCancel:()->Unit,onShare:()->Unit,onRetry:()->Unit,
    onCancelBounds:((Rect)->Unit)?=null
) {
    val context=LocalContext.current
    val completed=row?.state==ClipState.DONE
    val failed=row?.state==ClipState.FAILED||row?.state==ClipState.CANCELED
    val raw=row?.progress?:-1
    val animated by animateFloatAsState(raw.coerceIn(0,100)/100f,label="quickTransferProgress")
    val preview by produceState<Preview?>(null,row?.uri,completed){
        value=if(completed)row?.uri?.let{withContext(Dispatchers.IO){GalleryPreviews.get(context,it)}}else null
    }
    val status=when(row?.state){
        ClipState.DONE->if(row?.silent==true)"Без звука" else "Готово"
        ClipState.FAILED->row?.error?.label?:"Ошибка загрузки"
        ClipState.CANCELED->"Отменено"
        ClipState.PUBLISHING->"Сохранение"
        ClipState.ACTIVE->if(raw>=0)"Загрузка · $raw%" else "Загрузка"
        else->"Подготовка"
    }
    Surface(modifier.widthIn(max=290.dp).testTag("quick-transfer-panel"),color=Omb.colors.surface,
        shape=KlipsShapes.banner,shadowElevation=10.dp) {
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                AnimatedContent(targetState=completed to failed,label="quickTransferState"){(done,error)->
                    when{
                        done->IconButton(onClick=onShare,modifier=Modifier.size(52.dp).testTag("quick-transfer-share")){
                            Icon(painterResource(R.drawable.ic_share),contentDescription=if(row?.silent==true)"Поделиться без звука" else "Поделиться",tint=Omb.colors.primary,modifier=Modifier.size(30.dp))
                        }
                        error->TextButton(onClick=onRetry){Text("Повторить")}
                        else->IconButton(onClick=onCancel,modifier=Modifier.size(48.dp).testTag("cancel-visible-download")
                            .then(if(onCancelBounds!=null)Modifier.onGloballyPositioned{onCancelBounds(it.boundsInWindow())}else Modifier)){
                            Icon(painterResource(R.drawable.ic_close),contentDescription="Отменить загрузку",tint=Omb.colors.textSecondary)
                        }
                    }
                }
                Box(Modifier.size(76.dp).semantics{contentDescription=status},contentAlignment=Alignment.Center){
                    if(!completed&&!failed){
                        if(raw<0 || row?.state==ClipState.PUBLISHING)CircularProgressIndicator(Modifier.fillMaxSize(),strokeWidth=3.dp,color=Omb.colors.primary)
                        else CircularProgressIndicator(progress={animated},modifier=Modifier.fillMaxSize(),strokeWidth=3.dp,color=Omb.colors.primary)
                    }
                    Box(Modifier.size(60.dp).clip(CircleShape).background(Omb.colors.surfaceContainer),contentAlignment=Alignment.Center){
                        if(preview?.bitmap!=null)Image(preview!!.bitmap!!.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                        else row?.let{SourceBadge(it.link)}
                        if(completed)Surface(shape=CircleShape,color=Omb.colors.primary,modifier=Modifier.size(34.dp)){
                            Box(contentAlignment=Alignment.Center){Icon(painterResource(R.drawable.ic_complete),contentDescription="Готово",tint=Omb.colors.onPrimary)}
                        }
                    }
                }

            }
            Text(status,style=Omb.text.meta,color=if(failed)Omb.colors.error else Omb.colors.textSecondary,modifier=Modifier.widthIn(max=245.dp).padding(horizontal=4.dp))
            if(!completed&&!failed)TextButton(onClick=onBackground,modifier=Modifier.testTag("quick-transfer-background")){
                Text("В фон",style=Omb.text.rowSub)
            } else if(failed)TextButton(onClick=onBackground){Text("Закрыть")}
        }
    }
}
