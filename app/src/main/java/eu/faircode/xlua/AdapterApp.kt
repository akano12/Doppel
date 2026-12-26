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

    Copyright 2017-2019 Marcel Bokhorst (M66B)
    Copyright 2026 akano12
 */

package eu.faircode.xlua

import android.text.format.DateUtils
import java.text.Collator
import java.util.EnumMap
import kotlin.math.roundToInt

// The rows, sections, order and summary of the Apps tab, apart from its screen for the unit tests
internal class AdapterApp private constructor() {
    enum class Filter {
        USER, SYSTEM, ALL;

        fun includes(app: XApp): Boolean = when (this) {
            USER -> !app.system
            SYSTEM -> app.system
            ALL -> true
        }
    }
    enum class Section { ATTENTION, NEW, RECENT, ALL }
    enum class Sort { NAME, RECENT, INSTALLED }
    // What the shield of an app tells: whether it is in the scope and how much of it is restricted
    enum class Shield { OUTSIDE, NONE, SOME, ALL, UNSCOPED }

    class Row {
        internal lateinit var app: XApp
        @JvmField var groups: Int = 0
        @JvmField var restricted: Int = 0
        @JvmField var used: Long = -1
        @JvmField var usedGroup: String? = null
        @JvmField var assigned: Long = -1
        @JvmField var error: Boolean = false
        // Whether the app is in the scope of the framework, null when it cannot be told or changed, see Scope.isIn
        @JvmField var inScope: Boolean? = null

        // Restricted, but outside the scope, so nothing is applied
        val unscoped: Boolean
            get() = restricted > 0 && inScope == false

        // An app without restrictions of which the scope is not known is shown like one outside it
        val shield: Shield
            get() = when {
                unscoped -> Shield.UNSCOPED
                restricted == 0 && inScope != true -> Shield.OUTSIDE
                restricted == 0 -> Shield.NONE
                allRestricted() -> Shield.ALL
                else -> Shield.SOME
            }

        private var haystack: Ui.Haystack? = null

        fun matches(query: Ui.Query): Boolean {
            if (haystack == null)
                haystack = Ui.Haystack(app.packageName, app.label)
            return haystack!!.has(query)
        }

        fun getSection(now: Long): Section {
            if (error)
                return Section.ATTENTION
            if (!app.system && restricted == 0 && groups > 0 && app.installed > 0 && now - app.installed < INSTALLED)
                return Section.NEW
            // Outside the scope nothing is restricted, whatever was changed or restricted before
            val recent = getRecent()
            if (inScope != false && recent > 0 && now - recent < RECENT)
                return Section.RECENT
            return Section.ALL
        }

        fun getRecent(): Long = if (restricted == 0) used else maxOf(used, assigned)

        fun isRestricted(): Boolean = restricted > 0 && !unscoped

        fun canRestrictAll(): Boolean {
            return !error && restricted == 0 && groups > 0 && !app.isSystemServer()
        }

        // Each group has a restriction
        fun allRestricted(): Boolean = restricted > 0 && restricted >= groups

        // The same row with another scope, for one changed or read after the rows were made; a new row, so the list
        // shows it
        fun withScope(inScope: Boolean?): Row {
            val row = Row()
            row.app = app
            row.groups = groups
            row.restricted = restricted
            row.used = used
            row.usedGroup = usedGroup
            row.assigned = assigned
            row.error = error
            row.inScope = inScope
            row.haystack = haystack
            return row
        }

        companion object {
            @JvmStatic
            fun summarize(app: XApp, availability: Availability): Row {
                val row = Row()
                row.app = app
                val groups = availability.groups(app.packageName)
                row.groups = groups.size

                val restricted = HashSet<String>()
                for (assignment in app.assignments) {
                    if (groups.contains(assignment.group))
                        restricted.add(assignment.group)
                    if (assignment.exception != null)
                        row.error = true
                    if (assignment.restricted && assignment.used > row.used) {
                        row.used = assignment.used
                        row.usedGroup = assignment.group
                    }
                    row.assigned = maxOf(row.assigned, assignment.assigned)
                }
                row.restricted = restricted.size
                return row
            }
        }
    }

    // The groups of which an app can have hooks, made once for the hooks and collections of a load instead of going
    // through all hooks for each app: a group with an available hook which leaves out no package is a group of every
    // app, only the others are looked at per app, by the hooks which leave out packages
    class Availability(hooks: List<XHook>, private val collection: List<String>) {
        private val always = HashSet<String>()
        private val excluding = HashMap<String, MutableList<XHook>>()

        init {
            for (hook in hooks)
                if (hook.isAvailable(null, collection)) {
                    if (hook.hasExcludePackages())
                        excluding.getOrPut(hook.group) { ArrayList() }.add(hook)
                    else
                        always.add(hook.group)
                }
            excluding.keys.removeAll(always)
        }

        fun groups(packageName: String): Set<String> {
            val groups = HashSet(always)
            for ((group, candidates) in excluding)
                if (candidates.any { it.isAvailable(packageName, collection) })
                    groups.add(group)
            return groups
        }
    }

    class Summary {
        @JvmField var total: Int = 0
        @JvmField var restricted: Int = 0
        @JvmField var review: Int = 0
        @JvmField var recent: Int = 0

        val percent: Int
            get() = if (total == 0) 0 else (100f * restricted / total).roundToInt()

        companion object {
            @JvmStatic
            fun of(rows: List<Row>, filter: Filter, now: Long): Summary {
                val summary = Summary()
                for (row in rows)
                    if (filter.includes(row.app)) {
                        summary.total++
                        if (row.isRestricted()) summary.restricted++
                        when (row.getSection(now)) {
                            Section.ATTENTION, Section.NEW -> summary.review++
                            Section.RECENT -> summary.recent++
                            Section.ALL -> Unit
                        }
                    }
                return summary
            }
        }
    }

    companion object {
        private const val INSTALLED = 7 * DateUtils.DAY_IN_MILLIS
        private const val RECENT = DateUtils.DAY_IN_MILLIS

        @JvmStatic
        fun setAssigned(app: XApp, available: List<XHook>, to: Set<String>) {
            val ids = available.mapTo(HashSet()) { it.id }
            val assignments = ArrayList<XAssignment>()
            // By id, since an app can have thousands of assignments and a group hundreds of hooks
            val kept = HashSet<String>()
            for (assignment in app.assignments)
                if (!ids.contains(assignment.id) || to.contains(assignment.id)) {
                    assignments.add(assignment)
                    kept.add(assignment.id)
                }
            for (hook in available)
                if (to.contains(hook.id) && kept.add(hook.id))
                    assignments.add(XAssignment(hook))
            app.assignments = assignments
        }

        @JvmStatic
        fun comparator(sort: Sort, collator: Collator): Comparator<Row> {
            val byName = Comparator<Row> { r1, r2 ->
                collator.compare(r1.app.getLabel(), r2.app.getLabel())
            }
            return when (sort) {
                Sort.RECENT -> Comparator { r1, r2 ->
                    val order = r2.getRecent().compareTo(r1.getRecent())
                    if (order == 0) byName.compare(r1, r2) else order
                }
                Sort.INSTALLED -> Comparator { r1, r2 ->
                    val order = r2.app.installed.compareTo(r1.app.installed)
                    if (order == 0) byName.compare(r1, r2) else order
                }
                Sort.NAME -> byName
            }
        }

        // The rows of each section in the order the tab shows them: the ones to look at by name, new apps by their
        // install time and recent ones by their last use, all apps in the chosen order. A row of another section is
        // also in All. Independent of the filter and the search, which only leave rows out of a list, so the sort is
        // done once for the rows and not for each letter typed; rows alike in a section stay in the chosen order
        @JvmStatic
        fun bySection(rows: List<Row>, sort: Sort, collator: Collator, now: Long): Map<Section, List<Row>> {
            val all = rows.sortedWith(comparator(sort, collator))
            val shown = all.groupBy { it.getSection(now) }
            return Section.entries.associateWithTo(EnumMap<Section, List<Row>>(Section::class.java)) { section ->
                val members = if (section == Section.ALL) all else shown[section].orEmpty()
                when (section) {
                    Section.ATTENTION -> members.sortedWith(comparator(Sort.NAME, collator))
                    Section.NEW -> members.sortedByDescending { it.app.installed }
                    Section.RECENT -> members.sortedByDescending { it.getRecent() }
                    Section.ALL -> members
                }
            }
        }
    }
}
