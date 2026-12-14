package sh.kettu.android.theme

import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.kettu.android.ui.common.isSystemAnimationEnabled
import sh.kettu.kit.model.KettuResolvedBackground
import sh.kettu.kit.model.KettuThemeBackgroundFit
import sh.kettu.kit.model.KettuThemeBackgroundRegion
import sh.kettu.kit.model.KettuThemeMode
import java.io.File
import java.util.Collections

/** Lightweight LRU memory cache for decoded theme background bitmaps. */
internal object ThemeBackgroundImageCache {
    private const val MAX_ENTRIES = 8
    private val map = Collections.synchronizedMap(
        object : LinkedHashMap<String, ImageBitmap>(12, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
                size > MAX_ENTRIES
        },
    )

    fun peek(key: String): ImageBitmap? = synchronized(map) { map[key] }

    suspend fun load(file: File): ImageBitmap? {
        if (!file.isFile) return null
        val key = "${file.absolutePath}:${file.lastModified()}:${file.length()}"
        peek(key)?.let { return it }
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                if (opts.outWidth <= 0 || opts.outHeight <= 0) return@runCatching null
                val maxDim = 2048
                var sample = 1
                while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(file.absolutePath, decodeOpts)?.asImageBitmap()
            }.getOrNull()
        } ?: return null
        synchronized(map) { map[key] = decoded }
        return decoded
    }

    fun clear() {
        synchronized(map) { map.clear() }
    }
}

/**
 * Renders a theme package's raster background image and tint overlay for [region] (or
 * [fallbackRegion]), respecting reduced motion, reduced transparency, and protected trust surfaces.
 * Video backgrounds and window translucency are cleanly ignored on Android.
 */
@Composable
fun ThemeBackgroundLayer(
    region: KettuThemeBackgroundRegion,
    fallbackRegion: KettuThemeBackgroundRegion? = null,
    modifier: Modifier = Modifier,
) {
    if (LocalProtectedSurface.current) return
    val store = LocalThemeStore.current ?: return
    val themeState by store.state.collectAsState()
    val colors = Palette.colors
    val context = LocalContext.current
    val animationsEnabled = remember(context) { isSystemAnimationEnabled(context) }
    val reduceMotion = !animationsEnabled
    val mode = if (colors.isDark) KettuThemeMode.DARK else KettuThemeMode.LIGHT

    val resolved: KettuResolvedBackground = remember(
        themeState.selectedId,
        themeState.installed,
        themeState.activeSnapshot,
        themeState.brokenActiveTheme,
        themeState.generation,
        mode,
        reduceMotion,
        region,
        fallbackRegion,
    ) {
        val full = themeState.resolveTheme(
            isDark = colors.isDark,
            reduceTransparency = false,
            reduceMotion = reduceMotion,
        )
        full.backgrounds[region] ?: fallbackRegion?.let { full.backgrounds[it] }
    } ?: return

    val assetFile = remember(themeState.cachedAssets, resolved.assetPath) {
        themeState.cachedAssets[resolved.assetPath]
    } ?: return

    val bitmap by produceState<ImageBitmap?>(
        initialValue = ThemeBackgroundImageCache.peek(
            "${assetFile.absolutePath}:${assetFile.lastModified()}:${assetFile.length()}",
        ),
        key1 = assetFile.absolutePath,
        key2 = assetFile.lastModified(),
    ) {
        value = ThemeBackgroundImageCache.load(assetFile)
    }

    val loaded = bitmap ?: return
    val blurDp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && resolved.blur > 0.0) {
        resolved.blur.toFloat().dp
    } else {
        0.dp
    }
    val alignment = remember(resolved.position) { parseBackgroundAlignment(resolved.position) }
    val imageModifier = Modifier
        .fillMaxSize()
        .alpha(resolved.opacity.toFloat().coerceIn(0f, 1f))
        .then(if (blurDp > 0.dp) Modifier.blur(blurDp) else Modifier)

    Box(modifier = modifier.fillMaxSize().clipToBounds()) {
        if (resolved.fit == KettuThemeBackgroundFit.TILE) {
            val brush = remember(loaded) {
                ShaderBrush(ImageShader(loaded, TileMode.Repeated, TileMode.Repeated))
            }
            Canvas(modifier = imageModifier) {
                drawRect(brush = brush)
            }
        } else {
            val contentScale = when (resolved.fit) {
                KettuThemeBackgroundFit.COVER -> ContentScale.Crop
                KettuThemeBackgroundFit.CONTAIN -> ContentScale.Fit
                KettuThemeBackgroundFit.FILL -> ContentScale.FillBounds
                KettuThemeBackgroundFit.TILE -> ContentScale.Crop
            }
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = contentScale,
                alignment = alignment,
                modifier = imageModifier,
            )
        }

        resolved.overlay?.let { overlay ->
            val effectiveAlpha = (overlay.clampedA * resolved.overlayOpacity).toFloat().coerceIn(0f, 1f)
            if (effectiveAlpha > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(overlay.toComposeColor().copy(alpha = effectiveAlpha)),
                )
            }
        }
    }
}

private fun parseBackgroundAlignment(position: String): Alignment =
    when (position.trim().lowercase()) {
        "top" -> Alignment.TopCenter
        "bottom" -> Alignment.BottomCenter
        "left" -> Alignment.CenterStart
        "right" -> Alignment.CenterEnd
        "top left", "left top" -> Alignment.TopStart
        "top right", "right top" -> Alignment.TopEnd
        "bottom left", "left bottom" -> Alignment.BottomStart
        "bottom right", "right bottom" -> Alignment.BottomEnd
        else -> Alignment.Center
    }
