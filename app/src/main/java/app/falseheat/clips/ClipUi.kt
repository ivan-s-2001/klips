package app.falseheat.clips

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { KlipsTheme { LibraryHome { notifications() } } }
    }
    private fun notifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            val preferences = getSharedPreferences("preferences", Context.MODE_PRIVATE)
            if (!preferences.getBoolean("notifications_asked", false)) {
                preferences.edit().putBoolean("notifications_asked", true).apply()
                requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

class ShareActivity : ComponentActivity() {
    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain")
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty() else ""
        enableEdgeToEdge()
        setContent {
            KlipsTheme {
                ShareScreen(shared, close = ::finish, notifications = {
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        val preferences = getSharedPreferences("preferences", Context.MODE_PRIVATE)
                        if (!preferences.getBoolean("notifications_asked", false)) {
                            preferences.edit().putBoolean("notifications_asked", true).apply()
                            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                })
            }
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
}

/** Direct Activity PendingIntent target from a user-tapped notification.
 * Theme.NoDisplay is intentional: launch only the real system chooser.
 */
class ShareResultActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val id = intent.getStringExtra("id")
            if (savedInstanceState != null || id == null ||
                !runCatching { java.util.UUID.fromString(id).toString() == id }.getOrDefault(false)) return
            val row = ClipStore.get(applicationContext).find(id)
            val uri = row?.uri?.let(Uri::parse)
            if (row != null && row.state == ClipState.DONE && uri != null && uri.scheme == "content" && uri.authority == "media" &&
                ClipGallery.pending(contentResolver, uri) == false) {
                if (ClipGallery.share(this, uri)) ClipQueue.markShareOpened(this, row.id)
                else Toast.makeText(this, "Не удалось открыть меню отправки.", Toast.LENGTH_SHORT).show()
            } else Toast.makeText(this, "Видео больше не доступно.", Toast.LENGTH_SHORT).show()
        } finally { finish() }
    }
}

@Composable
internal fun KlipsTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferred by remember(context) { ThemePrefs.flow(context) }.collectAsStateWithLifecycle()
    val dark = when (preferred) { ClipTheme.SYSTEM -> isSystemInDarkTheme(); ClipTheme.LIGHT -> false; ClipTheme.DARK -> true }
    val light = lightColorScheme(
        primary = Color(0xFF2447C5), onPrimary = Color.White,
        primaryContainer = Color(0xFFDCE4FF), onPrimaryContainer = Color(0xFF11275E),
        secondaryContainer = Color(0xFFD2F4E2), onSecondaryContainer = Color(0xFF114B35),
        background = Color(0xFFF5F6F9), surface = Color(0xFFFDFDFF), surfaceContainer = Color(0xFFEBEEF5),
        onSurface = Color(0xFF141A27), onSurfaceVariant = Color(0xFF505A6D), error = Color(0xFFAE2631)
    )
    val night = darkColorScheme(
        primary = Color(0xFFAEC2FF), onPrimary = Color(0xFF10276F),
        primaryContainer = Color(0xFF263B77), onPrimaryContainer = Color(0xFFE0E7FF),
        secondaryContainer = Color(0xFF164A37), onSecondaryContainer = Color(0xFFB4EBD1),
        background = Color(0xFF11141D), surface = Color(0xFF191E29), surfaceContainer = Color(0xFF232A38),
        onSurface = Color(0xFFF0F1F8), onSurfaceVariant = Color(0xFFB9C1D3)
    )
    MaterialTheme(colorScheme = if (dark) night else light, content = content)
}

@Composable
internal fun clips(): List<ClipRecord> {
    val context = LocalContext.current
    val store = remember(context) { ClipStore.get(context) }
    val flow = remember(store) { store.changes.map { withContext(Dispatchers.IO) { store.all() } } }
    val state by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    LaunchedEffect(store) { ClipQueue.recover(context) }
    return state
}

@Composable
internal fun Header(subtitle: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.ic_klips), contentDescription = null, modifier = Modifier.size(38.dp))
        Column {
            Text("Клипс", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadForm(initial: String, share: Boolean, notifications: () -> Unit, onQueued: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var text by rememberSaveable(initial) { mutableStateOf(initial.take(12000)) }
    var quality by rememberSaveable { mutableStateOf(context.getSharedPreferences("preferences", Context.MODE_PRIVATE).getString("download_quality", Quality.AUTO.name).orEmpty().takeIf { name -> Quality.entries.any { it.name == name } } ?: Quality.AUTO.name) }
    var qualityExpanded by rememberSaveable { mutableStateOf(!share) }
    var agreed by rememberSaveable { mutableStateOf(hasConsent(context)) }
    var consentVisible by rememberSaveable { mutableStateOf(!hasConsent(context)) }
    var submitting by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf(false) }
    val parsed = remember(text) { parseSharedClip(text) }
    val link = (parsed as? LinkResult.Accepted)?.link
    val selectedQuality = Quality.valueOf(quality)
    LaunchedEffect(Unit) { submitting = false }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!share) Text("Скачать и поделиться", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        if (!share || link == null) {
            TextField(
                value = text,
                onValueChange = { text = it.take(12000); error = false },
                modifier = Modifier.fillMaxWidth().testTag("link-input"),
                label = { Text("Ссылка на ролик") },
                placeholder = { Text("YouTube, Reels, TikTok…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                trailingIcon = {
                    TextButton(onClick = { clipboard.getText()?.text?.let { text = it.take(12000) }; error = false }, enabled = !submitting) {
                        Text("Вставить")
                    }
                },
                shape = RoundedCornerShape(18.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                )
            )
        } else {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(link.platform.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Видео со звуком", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (link != null && !share) Text(link.platform.label + " · Видео со звуком", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        else if (text.isNotBlank() && link == null) {
            val warning = when ((parsed as? LinkResult.Rejected)?.reason) {
                LinkFailure.MULTIPLE -> "Добавьте одну ссылку за раз."
                LinkFailure.UNSUPPORTED -> "Нужна публичная ссылка на отдельный ролик."
                else -> "Не получилось распознать HTTPS-ссылку."
            }
            Text(warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (share) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Качество", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { qualityExpanded = !qualityExpanded }, enabled = !submitting) {
                    Text(selectedQuality.label + if (qualityExpanded) "  −" else "  +")
                }
            }
        } else Text("Качество", style = MaterialTheme.typography.labelLarge)
        if (qualityExpanded) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Quality.entries.forEach { option ->
                FilterChip(selected = selectedQuality == option, onClick = {
                    quality = option.name
                    context.getSharedPreferences("preferences", Context.MODE_PRIVATE).edit().putString("download_quality", quality).apply()
                    if (share) qualityExpanded = false
                }, label = { Text(option.label) }, enabled = !submitting)
            }
        }
        if (consentVisible) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = agreed, onCheckedChange = { agreed = it; saveConsent(context, it) })
                Text("Видео и звук мои или разрешены к скачиванию.",
                    modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (error) Text("Не удалось поставить в очередь. Повторите.", color = MaterialTheme.colorScheme.error)
        Button(
            enabled = link != null && agreed && !submitting,
            onClick = {
                if (link == null || submitting) return@Button
                submitting = true
                error = false
                notifications()
                scope.launch {
                    try {
                        saveConsent(context, agreed)
                        val id = ClipQueue.add(context, link, selectedQuality, sharePending = share)
                        consentVisible = false
                        onQueued(id)
                        if (!share) text = ""
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { error = true } finally { submitting = false }
                }
            },
            modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp)
        ) { Text(if (submitting) "Добавляем…" else if (share) "Скачать и поделиться" else "Скачать видео", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }

    }
}

@Composable
private fun ShareScreen(shared: String, close: () -> Unit, notifications: () -> Unit) {
    val context = LocalContext.current
    val records = clips()
    val scope = rememberCoroutineScope()
    var waitingId by rememberSaveable { mutableStateOf<String?>(null) }
    var autoOpen by rememberSaveable { mutableStateOf(true) }
    val owner = LocalLifecycleOwner.current
    val lifecycleState by owner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val row = records.firstOrNull { it.id == waitingId }
    DisposableEffect(owner, waitingId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && waitingId != null) autoOpen = false
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(row?.state, lifecycleState, autoOpen) {
        if (autoOpen && lifecycleState.isAtLeast(Lifecycle.State.RESUMED) && row?.state == ClipState.DONE && row.uri != null && !row.silent) {
            autoOpen = false
            if (ClipGallery.share(context, Uri.parse(row.uri))) {
                ClipQueue.markShareOpened(context, row.id)
                close()
            }
        }
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Image(painterResource(R.drawable.ic_klips), contentDescription = null, modifier = Modifier.size(36.dp))
                    Text("Клипс", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = close) { Text("Закрыть") }
            }
            if (waitingId == null) DownloadForm(shared, true, notifications) { waitingId = it }
            else if (row != null) {
                val status = when (row.state) {
                    ClipState.QUEUED -> "Подготовка"
                    ClipState.ACTIVE -> if (row.progress >= 100) "Обработка видео и звука" else if (row.progress >= 0) "Загрузка · ${row.progress}%" else "Загрузка"
                    ClipState.PUBLISHING -> "Сохраняем видео"
                    ClipState.DONE -> if (row.silent) "Источник только без звука" else "Готово"
                    ClipState.FAILED -> row.error?.label ?: "Не удалось скачать видео"
                    ClipState.CANCELED -> "Отменено"
                }
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(row.link.platform.label + " · " + row.quality.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(status, style = MaterialTheme.typography.bodyMedium, color = if (row.state == ClipState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!row.state.terminal) {
                            if (row.progress !in 0..99 || row.state == ClipState.PUBLISHING) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else LinearProgressIndicator(progress = { row.progress / 100f }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                when (row.state) {
                    ClipState.DONE -> Button(onClick = {
                        if (row.uri?.let { ClipGallery.share(context, Uri.parse(it)) } == true) {
                            ClipQueue.markShareOpened(context, row.id); close()
                        } else Toast.makeText(context, "Видео больше не доступно.", Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp)) {
                        Text(if (row.silent) "Поделиться без звука" else "Поделиться")
                    }
                    ClipState.FAILED, ClipState.CANCELED -> {
                        Button(onClick = {
                            autoOpen = true
                            scope.launch(Dispatchers.IO) { ClipQueue.retry(context, row.id) }
                        }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp)) { Text("Повторить") }
                        TextButton(onClick = { waitingId = null; autoOpen = true }) { Text("Другая ссылка") }
                    }
                    else -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Можно закрыть: продолжим в фоне.", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { scope.launch(Dispatchers.IO) { ClipQueue.cancel(context, row.id) } }) { Text("Отмена") }
                    }
                }
            } else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        }
    }
}

internal fun openGallery(context: Context, latest: String?) {
    val gallery = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY)
    if (runCatching { context.startActivity(gallery) }.isSuccess) return
    if (latest != null && ClipGallery.open(context, Uri.parse(latest))) return
    Toast.makeText(context, "Откройте приложение «Галерея» на телефоне.", Toast.LENGTH_SHORT).show()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClipItem(row: ClipRecord, compact: Boolean = false, onOpen: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmForget by rememberSaveable(row.id) { mutableStateOf(false) }
    val status = when (row.state) {
        ClipState.QUEUED -> "В очереди"
        ClipState.ACTIVE -> if (row.progress >= 0) "Загрузка · ${row.progress}%" else "Подготовка…"
        ClipState.PUBLISHING -> "Сохраняем в галерею"
        ClipState.DONE -> if (row.silent) "Источник только без звука" else "Готово к отправке"
        ClipState.FAILED -> row.error?.label ?: "Не удалось сохранить"
        ClipState.CANCELED -> "Отменено"
    }
    Surface(shape = RoundedCornerShape(20.dp), color = if (compact) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(row.link.platform.label + " · " + row.quality.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(status, style = MaterialTheme.typography.bodyMedium, color = when (row.state) {
                ClipState.DONE -> MaterialTheme.colorScheme.primary
                ClipState.FAILED -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            })
            if (!row.state.terminal) {
                if (row.progress < 0 || row.state == ClipState.PUBLISHING) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { row.progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
            if (!compact) {
                val date = Instant.ofEpochMilli(row.created).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM · HH:mm"))
                Text(date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (row.state) {
                    ClipState.DONE -> {
                        Button(onClick = {
                            if (row.uri?.let { ClipGallery.share(context, Uri.parse(it)) } == true) { ClipQueue.markShareOpened(context, row.id); onOpen() }
                            else Toast.makeText(context, "Видео больше не доступно в галерее.", Toast.LENGTH_SHORT).show()
                        }) { Text(if (row.silent) "Поделиться без звука" else "Поделиться") }
                        if (!compact) TextButton(onClick = { row.uri?.let { ClipGallery.open(context, Uri.parse(it)) } }) { Text("Открыть") }
                    }
                    ClipState.CANCELED, ClipState.FAILED -> Button(onClick = {
                        scope.launch(Dispatchers.IO) { ClipQueue.retry(context, row.id) }
                    }) { Text("Повторить") }
                    else -> TextButton(onClick = { scope.launch(Dispatchers.IO) { ClipQueue.cancel(context, row.id) } }) { Text("Отмена") }
                }
                if (!compact && row.state.terminal) {
                    TextButton(onClick = { confirmForget = true }) { Text("Убрать") }
                }
            }
        }
    }
    if (confirmForget) AlertDialog(
        onDismissRequest = { confirmForget = false },
        title = { Text("Убрать из истории?") },
        text = { Text("Сохранённое видео останется в галерее.") },
        confirmButton = { TextButton(onClick = {
            confirmForget = false
            scope.launch(Dispatchers.IO) { ClipStore.get(context).forget(row.id) }
        }) { Text("Убрать") } },
        dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Отмена") } }
    )
}
