package app.falseheat.clips

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/** Display only a verified source, never guess from title or arbitrary substrings.
 * Existing canonical aliases are normalized by the same strict, local parser.
 */
internal fun sourcePlatformForBadge(link: ClipLink): ClipPlatform? =
    (parseSharedClip(link.url) as? LinkResult.Accepted)?.link?.platform?.takeIf { it == link.platform }

@DrawableRes
internal fun sourceIcon(platform: ClipPlatform): Int = when (platform) {
    ClipPlatform.YOUTUBE -> R.drawable.ic_source_youtube
    ClipPlatform.INSTAGRAM -> R.drawable.ic_source_instagram
    ClipPlatform.TIKTOK -> R.drawable.ic_source_tiktok
    ClipPlatform.FACEBOOK -> R.drawable.ic_source_facebook
}

/** An unobtrusive contrast scrim, not a clickable badge or a duplicate source label.
 * Logos identify the source only; Klips is not affiliated with any platform.
 */
@Composable
internal fun SourceBadge(link: ClipLink, modifier: Modifier = Modifier) {
    val source = sourcePlatformForBadge(link) ?: return
    Surface(color = Color.Black.copy(alpha = .7f), shape = KlipsShapes.badge, modifier = modifier.size(25.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(sourceIcon(source)), contentDescription = "Источник: ${source.label}",
                tint = Color.White, modifier = Modifier.size(15.dp))
        }
    }
}
