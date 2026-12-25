package app.falseheat.clips

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class ClipTheme(val label: String) { SYSTEM("Системная"), LIGHT("Светлая"), DARK("Тёмная") }

internal object ThemePrefs {
    private val current = MutableStateFlow(ClipTheme.SYSTEM)
    private var loaded = false
    @Synchronized fun flow(context: Context): kotlinx.coroutines.flow.StateFlow<ClipTheme> {
        if (!loaded) {
            val name = context.getSharedPreferences("preferences", Context.MODE_PRIVATE).getString("theme", ClipTheme.SYSTEM.name)
            current.value = runCatching { ClipTheme.valueOf(name.orEmpty()) }.getOrDefault(ClipTheme.SYSTEM)
            loaded = true
        }
        return current.asStateFlow()
    }

    @Synchronized fun set(context: Context, theme: ClipTheme) {
        context.getSharedPreferences("preferences", Context.MODE_PRIVATE).edit().putString("theme", theme.name).apply()
        current.value = theme
    }
}
