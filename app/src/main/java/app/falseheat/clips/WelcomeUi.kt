package app.falseheat.clips

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

internal const val WELCOME_VERSION=1
internal fun shouldShowWelcome(seenVersion:Int,updatedInstallation:Boolean,existingUserState:Boolean):Boolean =
    seenVersion<WELCOME_VERSION&&!updatedInstallation&&!existingUserState

internal object WelcomePrefs {
    private const val SEEN="welcome_seen_version"
    private fun prefs(c:Context)=c.getSharedPreferences("preferences",Context.MODE_PRIVATE)
    fun shouldShow(c:Context):Boolean {
        val p=prefs(c)
        val info=runCatching{c.packageManager.getPackageInfo(c.packageName,0)}.getOrNull()
        val updated=info?.let{it.firstInstallTime>0&&it.lastUpdateTime>it.firstInstallTime}==true
        val existing=p.contains("rights")||p.contains("video_sort")||p.contains("theme")||c.getDatabasePath("clips.db").isFile
        val show=shouldShowWelcome(p.getInt(SEEN,0),updated,existing)
        if(!show&&p.getInt(SEEN,0)<WELCOME_VERSION)complete(c)
        return show
    }
    fun complete(c:Context) { prefs(c).edit().putInt(SEEN,WELCOME_VERSION).apply() }
}

/** Real parser support; one reusable horizontal shelf. */
@Composable
internal fun SupportedPlatformStrip(modifier:Modifier=Modifier) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("supported-platforms"),
        horizontalArrangement=Arrangement.spacedBy(KlipsSpace.smallGap),verticalAlignment=Alignment.CenterVertically) {
        ClipPlatform.entries.forEach{platform->
            Surface(color=Omb.colors.surfaceContainer,shape=KlipsShapes.pill,modifier=Modifier.heightIn(min=48.dp)) {
                Row(Modifier.padding(horizontal=12.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(sourceIcon(platform)),contentDescription=null,tint=Omb.colors.text,modifier=Modifier.size(20.dp))
                    Text(platform.label,style=Omb.text.chip)
                }
            }
        }
    }
}

@Composable
private fun WelcomeStep(number:String,title:String,detail:String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Top) {
        Surface(color=Omb.colors.primaryContainer,shape=KlipsShapes.pill,modifier=Modifier.size(36.dp)) {
            Box(contentAlignment=Alignment.Center){Text(number,style=Omb.text.figureS,color=Omb.colors.onPrimaryContainer)}
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(title,style=Omb.text.rowTitle)
            Text(detail,style=Omb.text.rowSub,color=Omb.colors.textSecondary)
        }
    }
}

@Composable
internal fun WelcomeScreen(replay:Boolean=false,onDone:()->Unit) {
    val context=LocalContext.current
    var agreed by rememberSaveable{mutableStateOf(hasConsent(context))}
    Surface(color=Omb.colors.surface,modifier=Modifier.fillMaxSize().testTag("welcome-screen")) {
        Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),contentAlignment=Alignment.TopCenter) {
            Column(Modifier.widthIn(max=550.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(KlipsSpace.gutter),
                verticalArrangement=Arrangement.spacedBy(KlipsSpace.gap)) {
                KlipsRootHeader(if(replay)"Как пользоваться" else "Клипс")
                if(!replay)Text("Короткие видео — в вашей галерее",style=Omb.text.cardTitle,color=Omb.colors.text)
                Text("Поддерживаемые платформы",style=Omb.text.rowTitle)
                SupportedPlatformStrip()
                KlipsGroup {
                    Text("Три простых шага",style=Omb.text.cardTitle)
                    WelcomeStep("1","Поделиться ссылкой","В приложении с роликом откройте «Поделиться».")
                    WelcomeStep("2","Выбрать Клипс","Видео сохраняется со звуком, если он доступен.")
                    WelcomeStep("3","Отправить видео","Откроется системное меню отправки. В фоне — уведомление.")
                }
                Text("Доступность зависит от платформы. Приватные и защищённые ролики недоступны; исходные отметки сохраняются.",
                    style=Omb.text.rowSub,color=Omb.colors.textSecondary)
                if(!replay)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(checked=agreed,onCheckedChange={agreed=it},modifier=Modifier.testTag("welcome-rights"))
                    Text("Скачиваю только свои видео или с разрешением.",modifier=Modifier.weight(1f),style=Omb.text.body)
                }
                KlipsPillButton(onClick={
                    if(!replay){saveConsent(context,agreed);WelcomePrefs.complete(context)}
                    onDone()
                },enabled=replay||agreed,modifier=Modifier.fillMaxWidth().heightIn(min=54.dp).testTag("welcome-done")) {
                    Text(if(replay)"Готово" else "Начать",style=Omb.text.cardTitle)
                }
            }
        }
    }
}
