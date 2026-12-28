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

import android.graphics.Typeface
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import java.util.regex.Pattern

    // Found anywhere, on each change of the script: a match of the whole text would backtrack over long scripts
    private val FUNCTION_BEFORE = Pattern.compile("\\bfunction\\s+before\\s*\\(")
    private val FUNCTION_AFTER = Pattern.compile("\\bfunction\\s+after\\s*\\(")

// The field of the script while its tab is shown
private class ScriptView {
    var editText: EditText? = null
    var highlighter: LuaHighlighter? = null
    var focused by mutableStateOf(false)
}

@Composable
internal fun ScriptTab(state: HookEditState) {
    val error = state.errors[HookField.Script]
    val view = remember { ScriptView() }
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
        // The list of functions scrolls when it is long, else a large font or a low window leaves no room for the script
        val apiHeight = maxHeight * 0.4f
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colorResource(R.color.c_code_background))
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.title_script_file),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = Mono,
                            fontSize = 12.sp,
                            color = colorResource(R.color.c_code_comment)
                        )
                    )
                    Text(
                        scriptInfo(state.form.script),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = Mono,
                            textDirection = TextDirection.Content,
                            fontSize = 12.sp,
                            color = colorResource(R.color.c_code_comment)
                        )
                    )
                }
                ScriptEditor(state, view, Modifier.weight(1f).fillMaxWidth())
            }
            if (error != null)
                Text(
                    error,
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.error
                    )
                )
            if (!view.focused)
                SelectionContainer {
                    Text(
                        stringResource(R.string.title_script_api),
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .heightIn(max = apiHeight)
                            .verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = Mono,
                            textDirection = TextDirection.Content,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
        }
    }

    LaunchedEffect(state.scriptFocusPending) {
        if (state.scriptFocusPending) {
            state.scriptFocusPending = false
            view.editText?.let { editText ->
                editText.requestFocus()
                state.scriptLine?.let { editText.setSelection(lineStart(editText.text, it)) }
            }
            state.scriptLine = null
        }
    }
}

@Composable
private fun scriptInfo(script: String): String {
    val functions = ArrayList<String>()
    if (FUNCTION_BEFORE.matcher(script).find())
        functions.add("before()")
    if (FUNCTION_AFTER.matcher(script).find())
        functions.add("after()")
    return if (functions.isEmpty())
        stringResource(R.string.title_script_no_function)
    else
        functions.joinToString(" · ")
}

@Composable
private fun ScriptEditor(state: HookEditState, view: ScriptView, modifier: Modifier) {
    val textColor = colorResource(R.color.c_code_text)
    val hintColor = colorResource(R.color.c_code_comment)
    val hint = stringResource(R.string.title_tab_script)
    val context = LocalContext.current
    val font = remember(context) {
        ResourcesCompat.getFont(context, R.font.plex_mono)
    }
    val density = LocalDensity.current
    val padding = with(density) { 14.dp.roundToPx() }

    AndroidView(
        factory = { ctx ->
            EditText(ctx).apply {
                background = null
                typeface = font ?: Typeface.MONOSPACE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.TOP or Gravity.START
                this.hint = hint
                setHintTextColor(hintColor.toArgb())
                setTextColor(textColor.toArgb())
                inputType = InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                setPadding(padding, 0, padding, padding)
                setHorizontallyScrolling(true)
                isVerticalScrollBarEnabled = true
                isHorizontalScrollBarEnabled = true
                textDirection = View.TEXT_DIRECTION_LTR
                // No drawable draws the cursor in the color of the text, which the dark background of the code
                // needs; before Android 10 it has the color of the theme
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                    textCursorDrawable = null
                setText(state.form.script)
                view.editText = this
                view.highlighter = LuaHighlighter(this).also { it.highlight() }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(
                        s: CharSequence,
                        start: Int,
                        count: Int,
                        after: Int
                    ) {
                    }

                    override fun onTextChanged(
                        s: CharSequence,
                        start: Int,
                        before: Int,
                        count: Int
                    ) {
                    }

                    override fun afterTextChanged(s: Editable) {
                        state.form.script = s.toString()
                        state.errors.remove(HookField.Script)
                    }
                })
                setOnFocusChangeListener { _, focused -> view.focused = focused }
            }
        },
        modifier = modifier,
        update = { editText ->
            if (!editText.text.contentEquals(state.form.script)) {
                editText.setText(state.form.script)
                view.highlighter?.highlight()
            }
        },
        onRelease = { editText ->
            if (view.editText === editText) {
                view.editText = null
                view.highlighter?.stop()
                view.highlighter = null
                view.focused = false
            }
        }
    )
}
