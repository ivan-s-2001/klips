package app.falseheat.clips
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction

@Composable
internal fun CobaltSettingsGroup(){
    val c=LocalContext.current
    var selected by remember{mutableStateOf(CobaltPrefs.selected(c))}
    var editing by rememberSaveable{mutableStateOf(false)}
    KlipsGroup{
        Text("Загрузчик",style=Omb.text.cardTitle)
        KlipsAdaptiveActionRow(label={
            Text(if(selected==null)"Встроенный" else "Свой Cobalt",style=Omb.text.rowTitle)
            Text(selected?.uri?.host?:"Работает на телефоне. Сервер не нужен.",style=Omb.text.rowSub,color=Omb.colors.textSecondary)
        },action={TextButton(onClick={editing=true},modifier=Modifier.testTag("cobalt-configure")){Text("Выбрать")}})
        Text("Применяется к новым загрузкам и повторам.",style=Omb.text.rowSub,color=Omb.colors.textSecondary)
    }
    if(editing){
        var address by rememberSaveable{mutableStateOf(CobaltPrefs.configured(c)?.value.orEmpty())}
        var authorized by rememberSaveable{mutableStateOf(false)}
        var failed by remember{mutableStateOf(false)}
        val parsed=CobaltEndpoint.parse(address)
        val keyboard=LocalSoftwareKeyboardController.current
        AlertDialog(onDismissRequest={editing=false},title={Text("Мой сервер Cobalt",style=Omb.text.barTitle)},
            text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(KlipsSpace.smallGap)){
                Text("Необязательно. Ссылка передаётся только указанному HTTPS-серверу.",style=Omb.text.rowSub)
                TextField(value=address,onValueChange={address=it.take(512);failed=false},singleLine=true,
                    label={Text("Адрес HTTPS")},placeholder={Text("https://cobalt.example.com/")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri,imeAction=ImeAction.Done),keyboardActions=KeyboardActions(onDone={keyboard?.hide()}),
                    colors=klipsFilledFieldColors(),shape=KlipsShapes.inner,modifier=Modifier.fillMaxWidth().testTag("cobalt-endpoint"))
                if(address.isNotBlank()&&parsed==null)Text("Нужен адрес своего HTTPS-сервера. Публичный Cobalt API не используется.",style=Omb.text.rowSub,color=Omb.colors.error)
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=authorized,onCheckedChange={authorized=it},modifier=Modifier.testTag("cobalt-authorized"))
                    Text("Это мой сервер или у меня есть разрешение.",style=Omb.text.body,modifier=Modifier.weight(1f))}
                if(failed)Text("Не удалось сохранить настройку.",color=Omb.colors.error,style=Omb.text.rowSub)
            }},
            confirmButton={TextButton(enabled=parsed!=null&&authorized,onClick={
                if(parsed!=null&&CobaltPrefs.save(c,parsed,authorized)){selected=parsed;editing=false}else failed=true
            }){Text("Подключить")}},
            dismissButton={TextButton(onClick={CobaltPrefs.disable(c);selected=null;editing=false}){Text("Встроенный")}})
    }
}
