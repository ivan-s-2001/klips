package app.falseheat.clips

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private data class LicenseEntry(val title: String, val path: String)
private val noticeFile = Regex("(LICENSE|LICENCE|COPYING|COPYRIGHT|NOTICE|PATENTS|AUTHORS)([._ -].*)?", RegexOption.IGNORE_CASE)

private fun licenseEntries(context: Context): List<LicenseEntry> {
    val assets = context.assets
    val entries = linkedMapOf<String, LicenseEntry>()
    fun add(title: String, path: String) {
        if (path.startsWith("licenses/") && !path.split('/').any { it == ".." || it == "." })
            entries.putIfAbsent(path, LicenseEntry(title, path))
    }
    add("Лицензия Клипса", "licenses/LICENSE")
    add("Компоненты и источники", "licenses/THIRD_PARTY.md")
    add("yt-dlp: уведомления", "licenses/yt-dlp-ejs-NOTICES.txt")
    add("OpenMemeBand — дизайн-компоненты", "licenses/OpenMemeBand-LICENSE.txt")
    add("Nunito и Bricolage Grotesque — шрифты", "licenses/Fonts-OFL-LICENSE.txt")
    add("Simple Icons — CC0 1.0", "licenses/SimpleIcons-LICENSE.md")
    add("Simple Icons — товарные знаки", "licenses/SimpleIcons-TRADEMARK-NOTICE.md")
    // Only readable notice files; never show archives or a large source-data file.
    fun walk(path: String, depth: Int) {
        if (depth > 10 || entries.size > 2000 || path == "licenses/runtime") return
        val list = assets.list(path).orEmpty().sorted()
        if (list.isEmpty()) {
            val name = path.substringAfterLast('/')
            if (noticeFile.matches(name) || name.contains("LICENSE", ignoreCase = true) ||
                name.contains("NOTICE", ignoreCase = true)) {
                if (name.endsWith(".txt") || name.endsWith(".md") || name.endsWith(".rst") ||
                    !name.contains('.') || name.startsWith("COPYING.")) {
                    add(path.removePrefix("licenses/"), path)
                }
            }
        } else list.forEach { child -> walk("$path/$child", depth + 1) }
    }
    walk("licenses", 0)
    // Runtime notice file names contain hashes; the verified generated index
    // supplies the human-readable dependency coordinate and original notice name.
    runCatching {
        val index = JSONObject(assets.open("licenses/runtime/RUNTIME-NOTICE-INDEX.json").bufferedReader().use { it.readText() })
        val rows = index.getJSONArray("artifacts")
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val notices = row.getJSONArray("notices")
            for (j in 0 until notices.length()) {
                val n = notices.getJSONObject(j)
                add(row.getString("coordinate") + " · " + n.getString("sourcePath").substringAfterLast('/'), n.getString("asset"))
            }
        }
    }
    return entries.values.toList()
}

@Composable
internal fun LicenseDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf<LicenseEntry?>(null) }
    val entries by produceState<List<LicenseEntry>?>(null, context) {
        value = withContext(Dispatchers.IO) { runCatching { licenseEntries(context) }.getOrElse { emptyList() } }
    }
    val selectedEntry = selected
    val notice by produceState<String?>(null, selectedEntry) {
        value = null
        if (selectedEntry != null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    context.assets.open(selectedEntry.path).buffered().use { input ->
                        val result = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        var count = input.read(buffer)
                        while (count >= 0) {
                            check(result.size() + count <= 2 * 1024 * 1024)
                            if (count > 0) result.write(buffer, 0, count)
                            count = input.read(buffer)
                        }
                        result.toByteArray().toString(Charsets.UTF_8)
                    }
                }.getOrElse { "Не удалось открыть текст лицензии." }
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (selected != null) selected = null else onClose() },
        title = { Text(selectedEntry?.title ?: "Лицензии открытого ПО", maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            if (selectedEntry != null) {
                Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                    Text(notice ?: "Загрузка…", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                val list = entries
                if (list == null) Text("Загрузка…")
                else if (list.isEmpty()) Text("Уведомления не найдены.")
                else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    items(list, key = { it.path }) { item ->
                        TextButton(onClick = { selected = item }, modifier = Modifier.fillMaxWidth()) {
                            Text(item.title, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (selected != null) selected = null else onClose() }) {
                Text(if (selected != null) "Назад" else "Закрыть")
            }
        }
    )
}
