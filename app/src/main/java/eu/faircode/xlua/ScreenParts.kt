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
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.launch

// What the screens have in common around their content: the view they are in, their bars and headers, the search, the chips and
// menus which filter, and what they say when there is nothing to show; the parts of their rows are in RowParts.kt

// The view of a screen, or of a part of it, in Compose and in the look of Doppel; its content goes with the screen it is on
internal fun composeView(context: Context, content: @Composable () -> Unit) = ComposeView(context).apply {
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    setContent { DoppelTheme(content) }
}

// The insets a screen keeps its content out of: the bars, the cutouts and the keyboard
@Composable
internal fun screenInsets(): WindowInsets {
    val bars = WindowInsets.systemBars
    val cutout = WindowInsets.displayCutout
    val ime = WindowInsets.ime
    return remember(bars, cutout, ime) { bars.union(cutout).union(ime) }
}

// The whole of a screen on its background, out of the insets; the tabs leave those to the main screen
@Composable
internal fun Screen(insets: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .then(if (insets) Modifier.windowInsetsPadding(screenInsets()) else Modifier),
        content = content
    )
}

// A font so large that what is beside each other or on two lines at the default size has no room for it
@Composable
internal fun isLargeText(): Boolean = LocalDensity.current.fontScale > 1.3f

// A small text beside or below another one, like a summary or a hint
@Composable
internal fun secondaryText(): TextStyle =
    MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)

// For a text of one line which gets smaller when it has no room, like a long label in a large font
internal fun shrinking(style: TextStyle): TextAutoSize =
    TextAutoSize.StepBased(minFontSize = style.fontSize * 0.6f, maxFontSize = style.fontSize)

// An icon which does something, named for screen readers
@Composable
internal fun ActionButton(@DrawableRes icon: Int, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(icon), contentDescription = description)
    }
}

@Composable
internal fun BackButton(onClick: () -> Unit) =
    ActionButton(R.drawable.ic_arrow_back, stringResource(R.string.title_back), onClick = onClick)

// The title of a bar, with a summary below it when there is one, a line each
@Composable
internal fun BarTitle(title: String, summary: String?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            title,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (summary != null)
            Text(summary, style = secondaryText(), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// The toolbar of a screen with a way back: its title, and what can be done
@Composable
internal fun Toolbar(title: String, summary: String?, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit) =
    ToolbarRow(onBack) {
        BarTitle(title, summary, Modifier.weight(1f).padding(horizontal = 8.dp))
        actions()
    }

// The toolbar of a screen which can be searched: its search takes the place of all but the way back, which closes it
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
    summary: String? = null,
    actions: @Composable RowScope.() -> Unit = {}
) = ToolbarRow(onBack) {
    if (searchOpen)
        SearchField(
            query = query,
            hint = hint,
            onQueryChange = onQuery,
            modifier = Modifier.weight(1f).padding(start = 4.dp, end = 12.dp),
            focusRequester = focus
        )
    else {
        BarTitle(title, summary, Modifier.weight(1f).padding(horizontal = 8.dp))
        SearchButton(onSearch)
        actions()
    }
}

@Composable
private fun ToolbarRow(onBack: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BackButton(onBack)
        content()
    }
}

// The large title of a screen with a way back, which scrolls away with its content
@Composable
internal fun LargeToolbar(@StringRes title: Int, summary: String?, onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 4.dp, top = 26.dp, end = 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BackButton(onBack)
        Column(Modifier.padding(start = 8.dp)) {
            LargeTitle(title)
            if (summary != null)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
        }
    }
}

// The title of a tab, or of a screen whose title scrolls away
@Composable
internal fun LargeTitle(@StringRes title: Int, modifier: Modifier = Modifier) {
    Text(
        stringResource(title),
        modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineMedium.copy(color = MaterialTheme.colorScheme.onSurface)
    )
}

// The header of a list, which scrolls away with it and fades out while the compact bar fades in over the last part of it.
// The fade is read where it is drawn only, else the whole screen would be made again for each frame of it
@Stable
internal class FadingHeader(private val offset: () -> Int, private val passed: () -> Boolean) {
    private var height by mutableIntStateOf(0)
    private val alpha by derivedStateOf { compactHeaderAlpha(offset(), height, passed()) }

    // Whether there is anything to see of the compact bar
    val compact by derivedStateOf { alpha > 0.01f }

    // Of the header
    val fadingOut = Modifier.graphicsLayer { alpha = 1f - this@FadingHeader.alpha }.onSizeChanged { height = it.height }

    // Of the compact bar
    val fadingIn = Modifier.graphicsLayer { alpha = this@FadingHeader.alpha }
}

// The header is the first item of the list
@Composable
internal fun rememberFadingHeader(list: LazyListState): FadingHeader =
    remember(list) { FadingHeader({ list.firstVisibleItemScrollOffset }, { list.firstVisibleItemIndex > 0 }) }

@Composable
internal fun rememberFadingHeader(scroll: ScrollState): FadingHeader =
    remember(scroll) { FadingHeader({ scroll.value }, { false }) }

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

// The bar over a list whose header is scrolled away: the title with a summary, and what the header can do. It has a fixed
// height, in which a large font has no room for the summary
@Composable
internal fun CompactBar(
    header: FadingHeader,
    title: String,
    summary: String,
    onBack: (() -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    if (!header.compact)
        return
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().then(header.fadingIn)
    ) {
        Column(Modifier.height(64.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(start = if (onBack == null) 20.dp else 4.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    BackButton(onBack)
                    Spacer(Modifier.width(8.dp))
                }
                icon?.invoke()
                BarTitle(title, if (isLargeText()) null else summary, Modifier.weight(1f))
                actions()
            }
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )
        }
    }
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

// Opens the search from the compact bar: its field is in the header, which takes the focus once it is back in view. Not to
// be called in the compact bar itself, which is gone by then, and the scroll with it
@Composable
internal fun rememberSearchOpener(list: LazyListState, open: () -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(open)
    return remember(list, scope) {
        {
            scope.launch {
                list.animateScrollToItem(0)
                current()
            }
        }
    }
}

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

// A chip of a filter or a choice, in the primary color when it is selected
@Composable
internal fun ChoiceChip(
    selected: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = modifier,
        enabled = enabled,
        leadingIcon = leadingIcon,
        shape = CircleShape,
        colors = choiceChipColors(),
        border = null
    )
}

@Composable
internal fun choiceChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    selectedContainerColor = MaterialTheme.colorScheme.primary,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
    selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimary
)

// The filters of a list as chips in its header, in a row which scrolls
@Composable
internal fun <T> FilterChips(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(),
    onSelect: (T) -> Unit
) {
    Row(
        modifier
            .horizontalScroll(rememberScrollState())
            .padding(padding),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { option ->
            ChoiceChip(option == selected, label(option)) { onSelect(option) }
        }
    }
}

// An icon which opens a menu of choices, of which the selected one has a tick, like the filters in the compact bar
@Composable
internal fun <T> ChoiceMenu(
    @DrawableRes icon: Int,
    description: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit
) = IconMenu(icon, description) { close ->
    options.forEach { option ->
        DropdownMenuItem(
            text = { Text(label(option)) },
            onClick = {
                close()
                onSelect(option)
            },
            trailingIcon = if (option == selected) {
                { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
            } else null
        )
    }
}

internal class MenuAction(@StringRes val title: Int, val enabled: Boolean = true, val onClick: () -> Unit)

// What else a screen can do, behind the three dots
@Composable
internal fun MoreMenu(vararg actions: MenuAction) =
    IconMenu(R.drawable.ic_more, stringResource(R.string.title_more)) { close ->
        actions.forEach { action ->
            DropdownMenuItem(
                text = { Text(stringResource(action.title)) },
                enabled = action.enabled,
                onClick = {
                    close()
                    action.onClick()
                }
            )
        }
    }

@Composable
private fun IconMenu(@DrawableRes icon: Int, description: String, items: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ActionButton(icon, description) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items { open = false }
        }
    }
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

// The middle of a screen while it loads, or when it could not load and has nothing to show
@Composable
internal fun BoxScope.LoadState(loading: Boolean, failure: String?, onRetry: () -> Unit) {
    if (loading)
        Loading(Modifier.align(Alignment.Center))
    else if (failure != null)
        LoadFailed(failure, onRetry, Modifier.align(Alignment.Center))
}
