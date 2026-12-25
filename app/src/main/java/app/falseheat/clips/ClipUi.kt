package app.falseheat.clips

import android.Manifest
import android.app.NotificationManager
import android.app.KeyguardManager
import android.os.PowerManager
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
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
        val initialWelcome=WelcomePrefs.shouldShow(this)
        setContent {
            KlipsTheme {
                var welcome by rememberSaveable { mutableStateOf(initialWelcome) }
                if(welcome)WelcomeScreen(onDone={welcome=false})
                else LibraryHome { notifications() }
            }
        }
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

internal class ShareFlowState : ViewModel() {
    var initialized = false
    var autoOpen by mutableStateOf(true)
}

class ShareActivity : ComponentActivity() {
    private val flowState by viewModels<ShareFlowState>()
    private var focused by mutableStateOf(false)
    internal var cancelButtonBoundsForTest: androidx.compose.ui.geometry.Rect? = null
    internal fun shareVisibilityForTest(): String =
        "auto=${flowState.autoOpen}, focus=$focused/${hasWindowFocus()}, lifecycle=${lifecycle.currentState}, changing=$isChangingConfigurations, locked=${getSystemService(KeyguardManager::class.java).isDeviceLocked}"
    override fun onStop() {
        // Rotation retains the ViewModel's decision; leaving the screen does not.
        if (!isChangingConfigurations && flowState.initialized) flowState.autoOpen = false
        super.onStop()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focused = hasFocus
    }
    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain")
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty() else ""
        val queuedId = intent.getStringExtra("queued_id")?.takeIf {
            runCatching { java.util.UUID.fromString(it).toString() == it }.getOrDefault(false)
        }
        // ViewModel survives configuration recreation, but not process death.
        // Never restore a formerly automatic action after a killed process.
        if (!flowState.initialized && savedInstanceState != null) flowState.autoOpen = false
        flowState.initialized = true
        enableEdgeToEdge()
        setContent {
            KlipsTheme {
                ShareScreen(this@ShareActivity, shared, queuedId, flowState, focused, close = ::finish, notifications = {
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
            when (ClipQueue.openPendingShare(this, id, allowSilent = true)) {
                PendingShareOpen.OPENED, PendingShareOpen.ALREADY_CLAIMED -> Unit
                PendingShareOpen.FAILED -> Toast.makeText(this, "Не удалось открыть меню отправки.", Toast.LENGTH_SHORT).show()
                else -> Toast.makeText(this, "Видео больше не доступно.", Toast.LENGTH_SHORT).show()
            }
        } finally { finish() }
    }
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
            Text("Клипс", style = Omb.text.barTitle)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadForm(initial: String, share: Boolean, notifications: () -> Unit,
    onClose: (() -> Unit)? = null, onQueued: (String) -> Unit) {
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
    val immediate = IncomingSharePrefs.get(context) == IncomingShareMode.IMMEDIATE
    LaunchedEffect(Unit) { submitting = false }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!share) {
            if (onClose != null) KlipsSheetHeader("Скачать и поделиться", onClose)
            else Text("Скачать и поделиться", style = Omb.text.sheetTitle)
        }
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
                shape = KlipsShapes.inner,
                colors = klipsFilledFieldColors()
            )
        } else {
            Surface(shape = KlipsShapes.inner, color = Omb.colors.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(link.platform.label, style = Omb.text.cardTitle)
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
                KlipsChoice(label = option.label, selected = selectedQuality == option, onClick = {
                    quality = option.name
                    context.getSharedPreferences("preferences", Context.MODE_PRIVATE).edit().putString("download_quality", quality).apply()
                    if (share) qualityExpanded = false
                }, enabled = !submitting)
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
        KlipsPillButton(
            enabled = link != null && agreed && !submitting,
            onClick = {
                if (link == null || submitting) return@KlipsPillButton
                submitting = true
                error = false
                notifications()
                scope.launch {
                    try {
                        saveConsent(context, agreed)
                        val id = ClipQueue.add(context, link, selectedQuality, sharePending = true)
                        consentVisible = false
                        onQueued(id)
                        if (!share) text = ""
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { error = true } finally { submitting = false }
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)
        ) { Text(if (submitting) "Добавляем…" else if (share || immediate) "Скачать и поделиться" else "Скачать видео", style = Omb.text.cardTitle) }

    }
}

@Composable
private fun ShareScreen(activity: ShareActivity, shared: String, queuedId: String?, flowState: ShareFlowState,
    focused: Boolean, close: () -> Unit, notifications: () -> Unit) {
    val context = LocalContext.current
    val records = clips()
    val scope = rememberCoroutineScope()
    var waitingId by rememberSaveable { mutableStateOf(queuedId) }
    val owner = LocalLifecycleOwner.current
    val lifecycleState by owner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val row = waitingId?.let { id -> effectiveGalleryRecord(records,id) }
    LaunchedEffect(row?.state, lifecycleState, flowState.autoOpen, focused) {
        // Android background Activity launch restrictions: only a truly visible,
        // focused, unlocked Activity may open the chooser automatically.
        val unlocked = !activity.getSystemService(KeyguardManager::class.java).isDeviceLocked
        val interactive = activity.getSystemService(PowerManager::class.java).isInteractive
        if (canAutoOpenShare(flowState.autoOpen,
                lifecycleState == Lifecycle.State.RESUMED && activity.lifecycle.currentState == Lifecycle.State.RESUMED,
                focused && activity.hasWindowFocus(), unlocked, interactive,
                row?.state == ClipState.DONE && row.uri != null, row?.silent == true) && row != null) {
            flowState.autoOpen = false
            when (ClipQueue.openPendingShare(activity, row.id, allowSilent = false)) {
                PendingShareOpen.OPENED, PendingShareOpen.ALREADY_CLAIMED -> close()
                else -> Unit // show explicit action; preserve pending result if start failed
            }
        }
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(KlipsSpace.gutter), verticalArrangement = Arrangement.spacedBy(KlipsSpace.gap)) {
            KlipsPushedHeader("Клипс") {
                TextButton(onClick = close) { Text(if (waitingId != null && row?.state?.terminal != true) "В фон" else "Закрыть") }
            }
            if (waitingId == null) DownloadForm(shared, true, notifications) { waitingId = it }
            else if (row != null) {
                val status = when (row.state) {
                    ClipState.QUEUED -> "Подготовка"
                    ClipState.ACTIVE -> if (row.progress >= 100) "Сохраняем видео" else if (row.progress >= 0) "Загрузка · ${row.progress}%" else "Загрузка"
                    ClipState.PUBLISHING -> "Сохраняем видео"
                    ClipState.DONE -> if (row.silent) "Источник только без звука" else "Готово"
                    ClipState.FAILED -> row.error?.label ?: "Не удалось скачать видео"
                    ClipState.CANCELED -> "Отменено"
                }
                Surface(shape = KlipsShapes.inner, color = Omb.colors.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(row.link.platform.label + " · " + row.quality.label, style = Omb.text.cardTitle)
                        Text(status, style = MaterialTheme.typography.bodyMedium, color = if (row.state == ClipState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!row.state.terminal) {
                            if (row.progress !in 0..99 || row.state == ClipState.PUBLISHING) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else LinearProgressIndicator(progress = { row.progress / 100f }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                when (row.state) {
                    ClipState.DONE -> KlipsPillButton(onClick = {
                        when (ClipQueue.openPendingShare(activity, row.id, allowSilent = true)) {
                            PendingShareOpen.OPENED -> close()
                            PendingShareOpen.ALREADY_CLAIMED -> {
                                // Explicit re-share is allowed, but automatic claim does not repeat.
                                if (row.uri?.let { ClipGallery.share(context, Uri.parse(it)) } == true) close()
                            }
                            else -> Toast.makeText(context, "Не удалось открыть меню отправки.", Toast.LENGTH_SHORT).show()
                        }
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                        Text(if (row.silent) "Поделиться без звука" else "Поделиться")
                    }
                    ClipState.FAILED, ClipState.CANCELED -> {
                        KlipsPillButton(onClick = {
                            flowState.autoOpen = true
                            scope.launch(Dispatchers.IO) { ClipQueue.retry(context, row.id) }
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text("Повторить") }
                        TextButton(onClick = { waitingId = null; flowState.autoOpen = true }) { Text("Другая ссылка") }
                    }
                    else -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (downloadNotificationsAvailable(context)) "Можно закрыть: продолжим в фоне." else "Результат останется в галерее Клипса.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { scope.launch(Dispatchers.IO) { ClipQueue.cancel(context, row.id) } },
                            modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("cancel-visible-download")
                                .then(if(BuildConfig.DEBUG)Modifier.onGloballyPositioned{activity.cancelButtonBoundsForTest=it.boundsInWindow()}else Modifier)) { Text("Отменить загрузку") }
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
    KlipsGroup {
            Text(row.link.platform.label + " · " + row.quality.label, style = Omb.text.cardTitle)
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
                        KlipsPillButton(onClick = {
                            if (row.uri?.let { ClipGallery.share(context, Uri.parse(it)) } == true) { ClipQueue.markShareOpened(context, row.id); onOpen() }
                            else Toast.makeText(context, "Видео больше не доступно в галерее.", Toast.LENGTH_SHORT).show()
                        }) { Text(if (row.silent) "Поделиться без звука" else "Поделиться") }
                        if (!compact) TextButton(onClick = { row.uri?.let { ClipGallery.open(context, Uri.parse(it)) } }) { Text("Открыть") }
                    }
                    ClipState.CANCELED, ClipState.FAILED -> KlipsPillButton(onClick = {
                        scope.launch(Dispatchers.IO) { ClipQueue.retry(context, row.id) }
                    }) { Text("Повторить") }
                    else -> TextButton(onClick = { scope.launch(Dispatchers.IO) { ClipQueue.cancel(context, row.id) } }) { Text("Отмена") }
                }
                if (!compact && row.state.terminal) {
                    TextButton(onClick = { confirmForget = true }) { Text("Убрать") }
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
