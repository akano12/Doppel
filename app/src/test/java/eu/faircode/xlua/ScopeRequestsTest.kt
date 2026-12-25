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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// The apps asked for the scope one after the other, of which the framework only keeps the last request
class ScopeRequestsTest {
    private val requests = ScopeRequests()

    private fun app(name: String) = XApp().apply { packageName = name }

    private fun ask(name: String) = requests.ask(listOf(app(name)))

    private fun names(apps: List<XApp>) = apps.map { it.packageName }

    private fun added(vararg names: String) = requests.added(names.toList())

    @Test fun nextRequestAsksForTheOpenOnesToo() {
        val first = ask("a")
        val second = ask("b")
        assertEquals(listOf("a"), names(first.apps))
        assertEquals(listOf("a", "b"), names(second.apps))
        // The framework drops the first one, whose app still waits
        assertFalse(requests.failed(first))
        assertEquals(setOf("a", "b"), requests.packages())
        // One approval for both
        assertEquals(listOf("a", "b"), names(added("a", "b").map { it.app }))
        assertEquals(emptySet<String>(), requests.packages())
        assertEquals(listOf("c"), names(ask("c").apps))
    }

    @Test fun eachAppAnsweredOnItsOwn() {
        ask("a")
        ask("b")
        assertEquals(listOf("a"), names(added("a").map { it.app }))
        assertEquals(setOf("b"), requests.packages())
        assertEquals(listOf("b"), names(added("b").map { it.app }))
    }

    @Test fun declinedAppsAreNotAskedForAgain() {
        ask("a")
        assertTrue(requests.failed(ask("b")))
        assertEquals(emptySet<String>(), requests.packages())
        assertEquals(listOf("c"), names(ask("c").apps))
    }

    // Vector answers for each app on its own
    @Test fun appApprovedAfterAnotherWasDeclinedIsRestricted() {
        val request = requests.ask(listOf(app("a"), app("b")), setOf("Location"))
        assertTrue(requests.failed(request))
        assertEquals(setOf("Location"), added("b").single().groups)
        // Once
        assertEquals(0, added("b").size)
    }

    @Test fun groupsAreKeptForEachApp() {
        ask("a")
        assertEquals(listOf("a", "b"), names(requests.ask(listOf(app("a"), app("b")), setOf("Location")).apps))
        requests.ask(listOf(app("b")), setOf("Sensors"))
        val (a, b) = added("a", "b")
        assertTrue(a.all)
        assertEquals(setOf("Location"), a.groups)
        assertFalse(b.all)
        assertEquals(setOf("Location", "Sensors"), b.groups)
    }

    @Test fun sameAppIsAskedForOnce() {
        ask("a")
        ask("b")
        assertEquals(listOf("a", "b"), names(ask("a").apps))
    }
}
