package app.falseheat.clips

// Shared roles adapted from OpenMemeBand components (MIT, source commit cee9eec048529736d842c415d21ecf5612049f84).
// Copy only UI primitives; no health or device logic.

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal object KlipsShapes {
    val hero = RoundedCornerShape(36.dp)
    val tile = RoundedCornerShape(32.dp)
    val group = RoundedCornerShape(28.dp)
    val banner = RoundedCornerShape(24.dp)
    val inner = RoundedCornerShape(20.dp)
    val small = RoundedCornerShape(16.dp)
    val sheet = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    val pill = CircleShape
    // Badge is content overlay, not a card; use a pill with compact text.
    val badge = CircleShape
    // Dense media differs from navigation/health cards: content, not a container.
    val mediaCompact = RoundedCornerShape(8.dp)
}

internal object KlipsSpace {
    val gutter = 16.dp
    val gap = 12.dp
    val smallGap = 8.dp
    val touch = 48.dp
}

@Composable
internal fun KlipsRootHeader(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stack = maxWidth < 400.dp && LocalDensity.current.fontScale >= 1.3f
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f).semantics { heading() }, style = Omb.text.screenTitle, color = Omb.colors.text)
                if (!stack) actions()
            }
            if (stack) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

@Composable
internal fun KlipsPushedHeader(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stack = maxWidth < 320.dp || (maxWidth < 440.dp && LocalDensity.current.fontScale >= 1.45f)
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                if(onBack!=null)androidx.compose.material3.IconButton(onClick=onBack) {
                    androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_back),contentDescription="Назад")
                }
                Text(title, modifier = Modifier.weight(1f).semantics { heading() }, style = Omb.text.barTitle, color = Omb.colors.text)
                if (!stack) actions()
            }
            if (stack) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

@Composable
internal fun KlipsPillButton(onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = KlipsSpace.touch), enabled = enabled,
        shape = KlipsShapes.pill, content = content)
}

@Composable
internal fun KlipsChoice(label: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true,
    onGroup: Boolean = false) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label, style = Omb.text.chip) },
        shape = KlipsShapes.pill, border = null, enabled = enabled, modifier = Modifier.heightIn(min = KlipsSpace.touch),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = if (onGroup) Omb.colors.surface else Omb.colors.surfaceContainer,
            labelColor = Omb.colors.text,
            selectedContainerColor = Omb.colors.primaryContainer,
            selectedLabelColor = Omb.colors.onPrimaryContainer))
}

@Composable
internal fun klipsFilledFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Omb.colors.surfaceContainer,
    unfocusedContainerColor = Omb.colors.surfaceContainer,
    focusedIndicatorColor = Omb.colors.primary,
    unfocusedIndicatorColor = Color.Transparent,
    cursorColor = Omb.colors.primary,
)

/** One shared content surface, never an outlined card. */
@Composable
internal fun KlipsGroup(modifier: Modifier = Modifier, color: Color = Omb.colors.surfaceContainer,
    content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = modifier.fillMaxWidth(), color = color, shape = KlipsShapes.group) {
        Column(Modifier.fillMaxWidth().padding(KlipsSpace.gutter),
            verticalArrangement = Arrangement.spacedBy(KlipsSpace.smallGap), content = content)
    }
}

/** At large text sizes, action moves below rather than cramping its label. */
@Composable
internal fun KlipsAdaptiveActionRow(modifier: Modifier = Modifier,
    label: @Composable () -> Unit, action: @Composable () -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val stack = maxWidth < 320.dp || (maxWidth < 440.dp && LocalDensity.current.fontScale >= 1.3f)
        if (stack) Column(verticalArrangement = Arrangement.spacedBy(KlipsSpace.smallGap)) {
            label()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { action() }
        } else Row(horizontalArrangement = Arrangement.spacedBy(KlipsSpace.smallGap), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { label() }
            action()
        }
    }
}

@Composable
internal fun KlipsSheetHeader(title: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = KlipsSpace.touch), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f).semantics { heading() }, style = Omb.text.sheetTitle, color = Omb.colors.text)
        androidx.compose.material3.IconButton(onClick = onClose) {
            androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_close),
                contentDescription = "Закрыть добавление ссылки")
        }
    }
}
