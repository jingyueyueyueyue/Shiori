package org.galplayer.launcher.ui

import org.galplayer.launcher.BuildConfig

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.galplayer.launcher.artwork.ImageCodec
import org.galplayer.launcher.model.GameEntry
import java.net.HttpURLConnection
import java.net.URL

// A null result means loading. A completed failure permits icon fallback.
private data class ArtworkResult(val image: ImageBitmap?)

@Composable
private fun artwork(source: String?, maximumSide: Int, revision: Long): ArtworkResult? {
    if (source.isNullOrBlank()) return ArtworkResult(null)
    val key = remember(source, maximumSide, revision) { ImageCodec.Key(source, maximumSide, revision) }
    var result by remember(key) {
        mutableStateOf(ImageCodec.cached(key)?.let { ArtworkResult(it.asImageBitmap()) })
    }
    if (result == null) {
        LaunchedEffect(key) {
            val remote = source.startsWith("http://") || source.startsWith("https://")
            val bitmap = ImageCodec.load(key, remote) {
                if (!remote) return@load ImageCodec.decodeFile(source, maximumSide)
                runCatching {
                    val connection = URL(source).openConnection() as HttpURLConnection
                    try {
                        connection.connectTimeout = 12_000
                        connection.readTimeout = 18_000
                        connection.setRequestProperty("User-Agent", "Shiori/${BuildConfig.VERSION_NAME} (Android)")
                        val bytes = connection.inputStream.use { ImageCodec.readLimited(it, 24 * 1024 * 1024) }
                        ImageCodec.decode(bytes, maximumSide)
                    } finally {
                        connection.disconnect()
                    }
                }.getOrNull()
            }
            result = ArtworkResult(bitmap?.asImageBitmap())
        }
    }
    return result
}

@Composable
fun rememberArtwork(source: String?, maximumSide: Int = 900, revision: Long = 0): ImageBitmap? =
    artwork(source, maximumSide, revision)?.image

@Composable
internal fun coverSize() = with(LocalDensity.current) { 200.dp.roundToPx().coerceIn(240, 640) }

@Composable
fun GameArtwork(
    game: GameEntry,
    adultProtection: Boolean,
    modifier: Modifier = Modifier,
    posterMode: Boolean = true,
) {
    val protected = adultProtection && game.coverSensitive && (posterMode || game.iconPath == null)
    val canBlur = android.os.Build.VERSION.SDK_INT >= 31
    val showCover = (posterMode || game.iconPath == null) && (!protected || canBlur)
    val loaded = artwork(if (showCover) game.coverPath else null, coverSize(), game.artworkRevision)
    val cover = loaded?.image
    val icon = if (loaded != null && cover == null && !protected) {
        val iconSize = with(LocalDensity.current) { 82.dp.roundToPx().coerceIn(96, 320) }
        rememberArtwork(game.iconPath, iconSize, game.artworkRevision)
    } else null
    val colors = MaterialTheme.colorScheme
    // Placeholder ramp stays inside one hue. Mixing primary, secondary and
    // tertiary produced the same muddy blend as the old page backdrop, and a
    // light dark-mode accent left the white engine label unreadable. Anchoring
    // the ramp on a darkened accent keeps it decorative but always legible.
    val base = lerp(colors.primary, Color.Black, 0.28f)
    val deep = lerp(colors.primary, Color.Black, 0.58f)
    val placeholderBrush = Brush.linearGradient(listOf(base, lerp(base, deep, 0.6f), deep))
    Box(modifier.clip(RoundedCornerShape(Radius.artwork)).background(placeholderBrush)) {
        when {
            cover != null -> {
                Image(
                    bitmap = cover,
                    contentDescription = game.displayTitle,
                    modifier = Modifier.fillMaxSize().then(if (protected) Modifier.blur(24.dp) else Modifier),
                    contentScale = ContentScale.Crop,
                )
            }
            icon != null -> {
                Box(
                    Modifier.fillMaxSize().background(Brush.radialGradient(listOf(base, deep))),
                    contentAlignment = Alignment.Center,
                ) {
                    SurfaceIcon(icon)
                }
            }
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    game.engine.displayName,
                    color = Color.White.copy(alpha = 0.88f),
                    style = if (posterMode) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (protected) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                Text("敏感封面", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun SurfaceIcon(icon: ImageBitmap) {
    Box(
        Modifier.padding(Space.xl).clip(RoundedCornerShape(Radius.card)).background(Color.White.copy(alpha = 0.82f)).padding(Space.lg),
        contentAlignment = Alignment.Center,
    ) {
        Image(icon, null, Modifier.size(82.dp), contentScale = ContentScale.Fit)
    }
}
