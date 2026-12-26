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

import android.view.View
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

// Whether the bar of the tabs and the button to add a hook float over the tabs: they make room while a tab is scrolled down
// and come back when it is scrolled up. One for all tabs, which ActivityMain has
internal class NavBarState {
    var shown by mutableStateOf(true)
        private set

    // Neither floats over the little room which the keyboard leaves
    var keyboard by mutableStateOf(false)

    // How far a tab was scrolled in one direction, in pixels
    private var moved = 0f

    fun show() {
        shown = true
        moved = 0f
    }

    // The content of a tab moved by so many pixels, up when negative, which is scrolling down; a movement of less than least
    // changes nothing, like of a finger which is not held still
    fun scrolled(pixels: Float, least: Float) {
        moved = if (moved * pixels < 0) pixels else moved + pixels
        if (moved <= -least)
            shown = false
        else if (moved >= least)
            shown = true
    }

    // The keyboard changes the height of the window at once
    fun <T> animation(): AnimationSpec<T> = if (keyboard) snap() else tween(durationMillis = 200)
}

// Tells the bar how a tab is scrolled, for the nestedScroll of its content. At the top, also after a jump to it, the bar
// always shows. Without a bar, like above another screen, it does nothing
@Composable
internal fun rememberNavBarScroll(bar: NavBarState?, scroll: ScrollableState): NestedScrollConnection {
    val least = with(LocalDensity.current) { 24.dp.toPx() }
    LaunchedEffect(bar, scroll) {
        snapshotFlow { scroll.canScrollBackward }.collect { if (!it) bar?.show() }
    }
    return remember(bar, least) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                bar?.scrolled(consumed.y, least)
                return Offset.Zero
            }
        }
    }
}

// What messages are shown above: a view of the size of the box, since a Snackbar takes a view only. A message which is
// shown looks where the view is when the window is laid out, see Ui.message, which moving the box does not cause
@Composable
internal fun BoxScope.MessageAnchor(onAnchor: (View) -> Unit) {
    var anchor by remember { mutableStateOf<View?>(null) }
    var top by remember { mutableFloatStateOf(Float.NaN) }
    AndroidView(
        factory = { context ->
            View(context).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                anchor = this
                onAnchor(this)
            }
        },
        modifier = Modifier
            .matchParentSize()
            .onGloballyPositioned { place ->
                val now = place.positionInRoot().y
                if (now != top) {
                    top = now
                    anchor?.rootView?.requestLayout()
                }
            }
    )
}
