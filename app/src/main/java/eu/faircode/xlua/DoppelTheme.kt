/*
    This file is part of Doppel.

    Doppel is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Doppel is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with Doppel.  If not, see <http://www.gnu.org/licenses/>.

    Copyright 2026 akano12
 */

package eu.faircode.xlua

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The colors of the XML theme, which the dialogs use too, and the fonts and text styles of the Compose screens, which are
// those of the text appearances of the theme (see XLua.TextAppearance in styles.xml); the palette and the black
// background are overlays of the theme, see ApplicationEx.applyPalette
private val Sans = FontFamily(Font(R.font.plex_sans))
private val SansTitle = FontFamily(Font(R.font.plex_sans_title))
internal val Mono = FontFamily(Font(R.font.plex_mono))

private val BaseTypography = Typography()
private val DoppelTypography = BaseTypography.copy(
    headlineLarge = BaseTypography.headlineLarge.copy(fontFamily = SansTitle, letterSpacing = (-0.01).em),
    headlineMedium = BaseTypography.headlineMedium.copy(fontFamily = SansTitle, letterSpacing = (-0.01).em),
    headlineSmall = BaseTypography.headlineSmall.copy(fontFamily = SansTitle),
    titleLarge = BaseTypography.titleLarge.copy(fontFamily = SansTitle),
    titleMedium = BaseTypography.titleMedium.copy(fontFamily = SansTitle),
    titleSmall = BaseTypography.titleSmall.copy(fontFamily = SansTitle),
    bodyLarge = BaseTypography.bodyLarge.copy(fontFamily = Sans),
    bodyMedium = BaseTypography.bodyMedium.copy(fontFamily = Sans),
    bodySmall = BaseTypography.bodySmall.copy(fontFamily = Sans),
    labelLarge = BaseTypography.labelLarge.copy(fontFamily = SansTitle),
    labelMedium = BaseTypography.labelMedium.copy(fontFamily = SansTitle),
    labelSmall = BaseTypography.labelSmall.copy(fontFamily = SansTitle)
)

// A color of the theme of a context, like the swatch of a palette which is not applied
internal fun resolveColor(context: Context, @AttrRes attr: Int): Color {
    val value = TypedValue()
    if (!context.theme.resolveAttribute(attr, value, true))
        return Color.Unspecified
    return Color(value.data)
}

// A color of the theme, like ?attr/colorError, for the Compose screens
@Composable
internal fun themeColor(@AttrRes attr: Int): Color {
    val context = LocalContext.current
    return remember(context, attr) { resolveColor(context, attr) }
}

@Composable
internal fun rememberNavSpace(): Dp {
    val resources = LocalResources.current
    val density = LocalDensity.current
    return with(density) {
        (resources.getDimensionPixelSize(R.dimen.nav_floating_height) +
                resources.getDimensionPixelSize(R.dimen.nav_floating_margin)).toDp()
    }
}

// The app icons drawn, by package, icon and size, so a row which scrolls back into view shows its icon at once instead
// of asking the package manager and drawing it again; at most a part of the memory of the app. An update of an app can
// change its icon with the same resource id, so the Apps tab clears them when it resumes and when packages change.
internal object AppIcons {
    // Counts the clears, so the icons in view load again
    var generation by mutableIntStateOf(0)
        private set

    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 16).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    fun key(packageName: String, icon: Int, pixels: Int): String = "$packageName:$icon:$pixels"

    fun get(key: String): Bitmap? = cache.get(key)

    fun put(key: String, bitmap: Bitmap) {
        cache.put(key, bitmap)
    }

    fun clear() {
        cache.evictAll()
        generation++
    }
}

// Lists and maps of definitions as one load read them, which equal only themselves: XHook.equals compares the id only,
// and Compose compares states, remember keys and some parameters by equals, so screens kept showing the definitions of
// before a reload
internal class LoadedList<T>(list: List<T>) : List<T> by list

internal class LoadedMap<K, V>(map: Map<K, V>) : Map<K, V> by map

// The app icon from its resources, rasterized at the size of the row
@Composable
internal fun AppIcon(packageName: String, icon: Int, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val pixels = with(density) { size.roundToPx() }
    val key = AppIcons.key(packageName, icon, pixels)
    val bitmap by produceState(AppIcons.get(key), key, AppIcons.generation) {
        // The state keeps the value of the key before, so it is set for each key
        value = AppIcons.get(key)
            ?: withContext(Dispatchers.IO) {
                if (icon <= 0) null else runCatching {
                    val drawable = context.packageManager.getApplicationIcon(packageName)
                    val bitmap = createBitmap(pixels, pixels)
                    drawable.setBounds(0, 0, pixels, pixels)
                    drawable.draw(Canvas(bitmap))
                    bitmap
                }.getOrNull()
            }?.also { AppIcons.put(key, it) }
    }
    val current = bitmap
    Box(
        modifier
            .size(size)
            .clearAndSetSemantics {}
    ) {
        if (current == null)
            Icon(painterResource(R.drawable.ic_apps), null, Modifier.fillMaxSize())
        else
            Image(current.asImageBitmap(), null, Modifier.fillMaxSize())
    }
}

// The errors of hooks in full, selectable
@Composable
internal fun ErrorDialog(title: String, text: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            SelectionContainer {
                Text(
                    text = text,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        }
    )
}

// The outline of a box which waits for an answer, in the middle of it, since its touch target is larger
internal fun Modifier.dashedOutline(color: Color, outline: DpSize, radius: Dp): Modifier = drawWithContent {
    drawContent()
    val stroke = 2.dp.toPx()
    val box = Size(outline.width.toPx() - stroke, outline.height.toPx() - stroke)
    drawRoundRect(
        color = color,
        topLeft = Offset((size.width - box.width) / 2, (size.height - box.height) / 2),
        size = box,
        cornerRadius = CornerRadius(radius.toPx() - stroke / 2),
        style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
    )
}

// The color scheme of the screens: the roles of the XML theme, read once for a context and the light or dark theme
private fun doppelColorScheme(context: Context, night: Boolean): ColorScheme {
    fun color(@AttrRes attr: Int) = resolveColor(context, attr)
    val surface = color(com.google.android.material.R.attr.colorSurface)
    val highest = color(com.google.android.material.R.attr.colorSurfaceContainerHighest)
    // The roles which the theme does not have, like the scrim, keep the values of the base scheme
    return (if (night) darkColorScheme() else lightColorScheme()).copy(
        primary = color(androidx.appcompat.R.attr.colorPrimary),
        onPrimary = color(com.google.android.material.R.attr.colorOnPrimary),
        primaryContainer = color(com.google.android.material.R.attr.colorPrimaryContainer),
        onPrimaryContainer = color(com.google.android.material.R.attr.colorOnPrimaryContainer),
        inversePrimary = color(com.google.android.material.R.attr.colorPrimaryInverse),
        secondary = color(com.google.android.material.R.attr.colorSecondary),
        onSecondary = color(com.google.android.material.R.attr.colorOnSecondary),
        secondaryContainer = color(com.google.android.material.R.attr.colorSecondaryContainer),
        onSecondaryContainer = color(com.google.android.material.R.attr.colorOnSecondaryContainer),
        tertiary = color(com.google.android.material.R.attr.colorTertiary),
        onTertiary = color(com.google.android.material.R.attr.colorOnTertiary),
        tertiaryContainer = color(com.google.android.material.R.attr.colorTertiaryContainer),
        onTertiaryContainer = color(com.google.android.material.R.attr.colorOnTertiaryContainer),
        background = surface,
        onBackground = color(com.google.android.material.R.attr.colorOnSurface),
        surface = surface,
        onSurface = color(com.google.android.material.R.attr.colorOnSurface),
        // The palette has no attributes for these three, which come from the scale of surfaces in Material 3. The variant is
        // as light as the highest container in the light theme and somewhat lighter in the dark one, where the highest
        // container is the nearest color there is. The bright surface is the surface itself in the light theme and about as
        // light as the highest container in the dark theme, the dim surface the other way round
        // (Material 1.14: m3_sys_color_light_surface_variant is neutral variant 90, _light_surface_container_highest 90,
        // _light_surface_bright 98 like _light_surface, _light_surface_dim 87; _dark_surface_variant neutral variant 30,
        // _dark_surface 6, _dark_surface_dim 6, _dark_surface_bright 24, _dark_surface_container_highest 22)
        surfaceVariant = highest,
        onSurfaceVariant = color(com.google.android.material.R.attr.colorOnSurfaceVariant),
        surfaceTint = color(androidx.appcompat.R.attr.colorPrimary),
        inverseSurface = color(com.google.android.material.R.attr.colorSurfaceInverse),
        inverseOnSurface = color(com.google.android.material.R.attr.colorOnSurfaceInverse),
        outline = color(com.google.android.material.R.attr.colorOutline),
        outlineVariant = color(com.google.android.material.R.attr.colorOutlineVariant),
        surfaceBright = if (night) highest else surface,
        surfaceDim = if (night) surface else highest,
        surfaceContainer = color(com.google.android.material.R.attr.colorSurfaceContainer),
        surfaceContainerHigh = color(com.google.android.material.R.attr.colorSurfaceContainerHigh),
        surfaceContainerHighest = highest,
        surfaceContainerLow = color(com.google.android.material.R.attr.colorSurfaceContainerLow),
        surfaceContainerLowest = color(com.google.android.material.R.attr.colorSurfaceContainerLowest),
        error = color(androidx.appcompat.R.attr.colorError),
        onError = color(com.google.android.material.R.attr.colorOnError),
        errorContainer = color(com.google.android.material.R.attr.colorErrorContainer),
        onErrorContainer = color(com.google.android.material.R.attr.colorOnErrorContainer)
    )
}

@Composable
internal fun DoppelTheme(content: @Composable () -> Unit) {
    // A change of the night mode recreates the screen, which reads the colors of the theme again
    val context = LocalContext.current
    val night = ApplicationEx.isNight(LocalConfiguration.current)
    val scheme = remember(context, night) { doppelColorScheme(context, night) }
    MaterialTheme(colorScheme = scheme, typography = DoppelTypography) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
            content()
        }
    }
}
