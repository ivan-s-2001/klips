package app.falseheat.clips

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

internal class UpdateController(private val context: Context, private val scope: CoroutineScope) {
    var candidate by mutableStateOf<UpdateInfo?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var progress by mutableStateOf(-1)
        private set
    var downloaded by mutableStateOf<File?>(null)
        private set
    val available = Updates.available(context)

    fun check(manual: Boolean) {
        if (!available || busy) return
        val settings = context.getSharedPreferences("preferences", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!manual && now - settings.getLong("update_checked", 0L) < 24 * 60 * 60 * 1000) return
        busy = true
        progress = -1
        if (manual) message = "Проверяем обновления…"
        scope.launch {
            try {
                val update = Updates.check(context)
                candidate = update
                settings.edit().putLong("update_checked", now).apply()
                if (update == null && manual) message = "Установлена последняя версия."
                else message = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (manual) message = "Сервер обновлений недоступен. Повторите позже." }
            finally { busy = false }
        }
    }

    fun downloadOrInstall() {
        val update = candidate ?: return
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                val file = downloaded ?: Updates.download(context, update) { p ->
                    scope.launch(Dispatchers.Main) { progress = p }
                }.also { downloaded = it }
                progress = -1
                if (!Updates.canInstall(context)) {
                    message = "Разрешите установку обновлений для Клипса и вернитесь к кнопке."
                    if (!Updates.openPermission(context)) message = "Откройте настройки установки приложений вручную."
                } else if (!Updates.install(context, file, update)) {
                    message = "Не удалось открыть установщик. Проверьте APK и повторите."
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { downloaded = null; message = "Обновление не прошло проверку или не скачалось." }
            finally { busy = false; progress = -1 }
        }
    }
}

@Composable
internal fun rememberUpdates(): UpdateController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember(context, scope) { UpdateController(context, scope) }
    LaunchedEffect(controller) { controller.check(false) }
    return controller
}

@Composable
internal fun UpdateCard(controller: UpdateController) {
    val candidate = controller.candidate
    val message = controller.message
    if (candidate == null && message == null) return
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (candidate != null) {
                Text("Обновление ${candidate.versionName}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("История и настройки останутся на месте.", style = MaterialTheme.typography.bodyMedium)
                if (controller.busy && controller.progress >= 0)
                    LinearProgressIndicator(progress = { controller.progress / 100f }, modifier = Modifier.fillMaxWidth())
                Button(onClick = controller::downloadOrInstall, enabled = !controller.busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (controller.downloaded != null) "Установить обновление" else "Скачать обновление")
                }
            }
            if (message != null) Text(message, style = MaterialTheme.typography.bodySmall)
            if (candidate == null && !controller.busy) TextButton(onClick = { controller.check(true) }) { Text("Проверить ещё раз") }
        }
    }
}
