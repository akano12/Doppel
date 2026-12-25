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

import kotlin.math.max
import kotlin.math.min

// What differs between the real and the fake value of a restriction, when both are long texts of which the hook replaced
// some parts only, like the text of WifiInfo: the rest of it, which is most, tells nothing about the restriction
internal class ValueChanges private constructor(
    val parts: List<Part>, // All of both texts, in their order
    val complete: Boolean // Not when the service cut a text off, whose end can have changes too
) {
    // A part of both texts, which differs when it is changed; the label is the name of its field, empty when unknown
    class Part(val label: String, val real: String, val fake: String, val changed: Boolean)

    val changes: List<Part> = parts.filter { it.changed }

    companion object {
        private const val MIN_LENGTH = 40 // Shorter values are shown as they are
        private const val CUT_OFF = "…" // See XProvider.limit

        private val WORD = Regex("\\S+\\s*|^\\s+")
        private const val SEPARATORS = ",; "
        private const val BRACKETS = "{}[]()"
        private val BEFORE_NAME = "$BRACKETS ".toCharArray()

        // Null when a value is short, or when the values have so little in common that both are shown instead
        fun of(real: String?, fake: String?): ValueChanges? {
            if (real == null || fake == null || real.length < MIN_LENGTH || fake.length < MIN_LENGTH)
                return null
            val a = WORD.findAll(real).map { it.value }.toList()
            val b = WORD.findAll(fake).map { it.value }.toList()
            val common = common(a, b)
            if (2 * common[0][0] < min(a.size, b.size))
                return null

            val parts = ArrayList<Part>()
            var i = 0
            var j = 0
            var rest = "" // The separator after a change, which both texts have
            while (i < a.size || j < b.size) {
                val sameA = i
                val sameB = j
                while (i < a.size && j < b.size && same(a[i], b[j])) {
                    i++
                    j++
                }
                val changedA = i
                val changedB = j
                while ((i < a.size || j < b.size) && !(i < a.size && j < b.size && same(a[i], b[j])))
                    if (j == b.size || (i < a.size && common[i + 1][j] >= common[i][j + 1])) i++ else j++

                val before = a.subList(sameA, changedA)
                var old = a.subList(changedA, i).joinToString("")
                var new = b.subList(changedB, j).joinToString("")
                // Like cellIdentity=..., else the name is one or more words before the value
                val name = old.commonPrefixWith(new).substringBeforeLast('=', "")
                val prefix = if (name.isEmpty()) "" else "$name="
                val suffix = old.commonSuffixWith(new).takeLastWhile { it in SEPARATORS }
                old = old.removePrefix(prefix).removeSuffix(suffix)
                new = new.removePrefix(prefix).removeSuffix(suffix)

                val sameOld = rest + before.joinToString("") + prefix
                val sameNew = rest + b.subList(sameB, changedB).joinToString("") + prefix
                if (sameOld.isNotEmpty())
                    parts.add(Part("", sameOld, sameNew, false))
                if (old.isNotEmpty() || new.isNotEmpty())
                    parts.add(Part(if (name.isEmpty()) label(before) else name.trimStart(*BEFORE_NAME), old, new, true))
                rest = suffix
            }
            if (rest.isNotEmpty())
                parts.add(Part("", rest, rest, false))

            // A text which was cut off ends at another word than the other one, which is no change
            val complete = !real.endsWith(CUT_OFF) && !fake.endsWith(CUT_OFF)
            val last = parts.lastOrNull()
            if (!complete && last != null && last.changed)
                parts[parts.size - 1] = Part("", last.real, last.fake, false)
            return ValueChanges(parts, complete).takeIf { it.changes.isNotEmpty() }
        }

        // The last word can be without the space after it
        private fun same(a: String, b: String) = a.trimEnd() == b.trimEnd()

        // How many words the texts have in common from each word of both on, in the same order
        private fun common(a: List<String>, b: List<String>): Array<IntArray> {
            val lengths = Array(a.size + 1) { IntArray(b.size + 1) }
            for (i in a.indices.reversed())
                for (j in b.indices.reversed())
                    lengths[i][j] = if (same(a[i], b[j])) lengths[i + 1][j + 1] + 1
                    else max(lengths[i + 1][j], lengths[i][j + 1])
            return lengths
        }

        // The name of the field whose value follows these words, like Net ID: or LinkAddresses: [
        private fun label(before: List<String>): String {
            val words = before.map { it.trim() }.dropLastWhile { word -> word.all { it in BRACKETS } }
            val last = words.lastOrNull() ?: return ""
            if (!last.endsWith(':'))
                return ""
            val field = words.takeLast(words.size - 1 - words.dropLast(1).indexOfLast { it.endsWith(',') || it.endsWith(';') })
            // Without a separator between the fields only the last word is a part of the name for sure
            val name = if (field.dropLast(1).any { ':' in it || '=' in it }) last else field.joinToString(" ")
            return name.dropLast(1).trimStart(*BEFORE_NAME)
        }
    }
}
