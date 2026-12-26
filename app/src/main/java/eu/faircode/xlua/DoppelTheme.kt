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
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.annotation.AttrRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

// The insets a screen keeps its content out of: the bars, the cutouts and the keyboard
@Composable
internal fun screenInsets(): WindowInsets {
    val bars = WindowInsets.systemBars
    val cutout = WindowInsets.displayCutout
    val ime = WindowInsets.ime
    return remember(bars, cutout, ime) { bars.union(cutout).union(ime) }
}

// The shared frame of a compact screen bar; callers provide only its screen-specific row content
@Composable
internal fun CompactBar(
    alpha: Float,
    startPadding: Dp = 20.dp,
    content: @Composable RowScope.() -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { this.alpha = alpha }
    ) {
        Column(Modifier.height(64.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(start = startPadding, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )
        }
    }
}

// Fades the compact bar in across the last 40% of the header; scrollOffset is how far the header is scrolled
internal fun compactHeaderAlpha(
    scrollOffset: Int,
    headerHeight: Int,
    pastHeader: Boolean = false
): Float = when {
    pastHeader -> 1f
    headerHeight <= 0 -> 0f
    else -> ((scrollOffset - headerHeight * 0.6f) / (headerHeight * 0.4f)).coerceIn(0f, 1f)
}

// The search of a screen, which replaces the title while it is shown: its icon, a way to clear it, and the search key
// of the keyboard, which closes the keyboard; the list is filtered while typing
@Composable
internal fun SearchField(
    query: String,
    hint: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null
) {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .then(if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester)),
        textStyle = MaterialTheme.typography.bodyMedium,
        singleLine = true,
        placeholder = { Text(hint, style = MaterialTheme.typography.bodyMedium) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = if (query.isEmpty()) null else {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.title_clear_search)
                    )
                }
            }
        },
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        // Not corrected, since names of packages and hooks are searched too
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() })
    )
}

// The search of a screen: its field takes the focus and the keyboard opens when the search opens, not when the screen is
// created again with the search open, and the keyboard closes with the search
@Composable
internal fun SearchKeyboard(open: Boolean, focusRequester: FocusRequester) {
    val keyboard = LocalSoftwareKeyboardController.current
    // What the search was in the composition before, which the keyboard does not open for
    var wasOpen by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        if (open && !wasOpen) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
        if (!open)
            keyboard?.hide()
        wasOpen = open
    }
}

// The button which opens the search of a screen. The arrow before the field closes it: that of the screen, or of the search
// on a tab, which has no way back; a cross beside the field would look like the one in it, which clears the text
@Composable
internal fun SearchButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(R.drawable.ic_search), contentDescription = stringResource(R.string.menu_search))
    }
}

@Composable
internal fun SearchBackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.title_close_search))
    }
}

// The toolbar of a screen with a way back: its title, with a summary below it when there is one, or its search
@Composable
internal fun SearchToolbar(
    title: String,
    hint: String,
    searchOpen: Boolean,
    query: String,
    focus: FocusRequester,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onQuery: (String) -> Unit,
    summary: String? = null
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.title_back))
        }
        if (searchOpen)
            SearchField(
                query = query,
                hint = hint,
                onQueryChange = onQuery,
                modifier = Modifier.weight(1f).padding(start = 4.dp, end = 8.dp),
                focusRequester = focus
            )
        else {
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (summary != null)
                    Text(
                        summary,
                        Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
            }
            SearchButton(onSearch)
        }
    }
}

// The corners of a block of rows: rounded at the top of the first row and at the bottom of the last one
internal fun blockShape(first: Boolean, last: Boolean) = RoundedCornerShape(
    topStart = if (first) 20.dp else 0.dp,
    topEnd = if (first) 20.dp else 0.dp,
    bottomStart = if (last) 20.dp else 0.dp,
    bottomEnd = if (last) 20.dp else 0.dp
)

// The corners of a panel of rows inside a block or a card, like the hooks of a group
internal fun panelShape(first: Boolean, last: Boolean) = RoundedCornerShape(
    topStart = if (first) 14.dp else 0.dp,
    topEnd = if (first) 14.dp else 0.dp,
    bottomStart = if (last) 14.dp else 0.dp,
    bottomEnd = if (last) 14.dp else 0.dp
)

// The hairline between the rows of a block, a shade of the background of its rows, which differs by section
@Composable
internal fun blockDividerColor(background: Color): Color =
    lerp(background, MaterialTheme.colorScheme.onSurface, 0.08f)

// The hairline between the rows of a panel, whose rows are on the surface
@Composable
internal fun panelDividerColor(): Color = blockDividerColor(MaterialTheme.colorScheme.surface)

// The colors of the filter chips of the tabs and of Downloads: the selected one in the primary color
@Composable
internal fun chipColors() = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    selectedContainerColor = MaterialTheme.colorScheme.primary,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
)

// What back does while enabled, before what the screen does with it, like closing a search: the callback is added
// again when it is enabled or disabled, which puts it before the callbacks of the screen
@Composable
internal fun BackCallback(dispatcher: OnBackPressedDispatcher, enabled: Boolean, onBack: () -> Unit) {
    val current by rememberUpdatedState(onBack)
    DisposableEffect(dispatcher, enabled) {
        val callback = object : OnBackPressedCallback(enabled) {
            override fun handleOnBackPressed() {
                current()
            }
        }
        dispatcher.addCallback(callback)
        onDispose { callback.remove() }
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

// The spinner of a screen which is loading, which screen readers announce once
@Composable
internal fun Loading(modifier: Modifier = Modifier) {
    val description = stringResource(R.string.title_loading)
    CircularProgressIndicator(
        modifier.semantics {
            contentDescription = description
            liveRegion = LiveRegionMode.Polite
        }
    )
}

// The title of a section of a screen, in capitals of the language shown, which screen readers name a heading; a text
// beside it, like a count, has the same look without being a heading
@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier, heading: Boolean = true) {
    val locale = LocalConfiguration.current.locales[0]
    Text(
        text.uppercase(locale),
        if (heading) modifier.semantics { heading() } else modifier,
        style = MaterialTheme.typography.labelMedium.copy(
            color = MaterialTheme.colorScheme.primary,
            letterSpacing = 0.08.em
        )
    )
}

// What a screen says in the middle of it when it has nothing to show
@Composable
internal fun EmptyMessage(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(32.dp),
        style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
        textAlign = TextAlign.Center
    )
}

// A line about a whole screen, below its header
@Composable
internal fun Notice(text: Int, modifier: Modifier = Modifier) {
    Row(
        modifier.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painterResource(R.drawable.ic_info),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(text),
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }
}

// What a screen says in the middle of it when it could not load and has nothing to show, with a way to try again
@Composable
internal fun LoadFailed(text: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
            textAlign = TextAlign.Center
        )
        OutlinedButton(onClick = onRetry, modifier = Modifier.padding(top = 12.dp)) {
            Text(stringResource(R.string.title_retry))
        }
    }
}

// A round label of an app, like that it is a system app, of the shape of the pills beside it; codes, like its uid, in
// the monospace font
@Composable
internal fun AppBadge(text: String, description: String? = null, code: Boolean = false) {
    Box(Modifier.padding(end = 6.dp)) {
        Text(
            text,
            Modifier
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(
                    if (description == null) Modifier
                    else Modifier.clearAndSetSemantics { contentDescription = description }
                )
                .padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = if (code) Mono else null
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// A switch of a group or a hook: part of a group shows the icon of a partial state on a track of its own, and one which
// waits for the scope a dashed outline. In a row which
// toggles as a whole it has no description and no action, else screen readers get the row and the switch; it keeps the room
@Composable
internal fun AppSwitch(
    checked: Boolean,
    partial: Boolean,
    modifier: Modifier = Modifier,
    description: String? = null,
    waiting: Boolean = false,
    onCheckedChange: ((Boolean) -> Unit)? = null
) {
    val primary = MaterialTheme.colorScheme.primary
    val waits = waiting && !checked
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier
            .then(if (onCheckedChange == null) Modifier.minimumInteractiveComponentSize() else Modifier)
            .then(if (description == null) Modifier else Modifier.semantics { contentDescription = description })
            .then(if (waits) Modifier.dashedOutline(primary, DpSize(52.dp, 32.dp), 16.dp) else Modifier),
        thumbContent = if (partial) {
            {
                Icon(
                    painterResource(R.drawable.ic_partial),
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize)
                )
            }
        } else null,
        colors = if (waits) SwitchDefaults.colors(
            uncheckedThumbColor = primary,
            uncheckedTrackColor = Color.Transparent,
            uncheckedBorderColor = Color.Transparent
        ) else SwitchDefaults.colors(
            checkedTrackColor = if (partial) primary.copy(alpha = 0x80 / 255f) else primary,
            // The default is as light or dark as the thumb it is on in most palettes
            checkedIconColor = primary
        )
    )
}

// The outline of a switch or box which waits for an answer, in the middle of it, since its touch target is larger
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

// Whether all, some or none of something is restricted, for a row which toggles it
internal fun toggleState(checked: Boolean, partial: Boolean): ToggleableState = when {
    partial -> ToggleableState.Indeterminate
    else -> ToggleableState(checked)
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
        // The palette has no attributes for these three, which are the ends of the scale of surfaces in Material 3: the
        // variant is as light as the highest container in the light theme, the bright surface is the surface itself in
        // the light theme and as light as the highest container in the dark theme, the dim surface the other way round
        // (Material 1.14: m3_sys_color_light_surface_variant is neutral 90, _light_surface_container_highest 90,
        // _light_surface_bright 98 like _light_surface, _light_surface_dim 87; _dark_surface 6, _dark_surface_dim 6,
        // _dark_surface_bright 24, _dark_surface_container_highest 22)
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
