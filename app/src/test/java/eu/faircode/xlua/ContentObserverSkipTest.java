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

package eu.faircode.xlua;

import org.junit.Test;
import org.luaj.vm2.Globals;
import org.luaj.vm2.Varargs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// Change observers of restricted providers are not registered, see contentobserver_skip
public class ContentObserverSkipTest {
    private static final String STUBS = String.join("\n",
            "function observe(variant, scheme, authority, observer, path)",
            "  local hook = { getName = function(self) return 'ContentResolver.registerContentObserver/' .. variant end }",
            "  local segments = {}",
            "  for segment in string.gmatch(path or '', '[^/]+') do table.insert(segments, segment) end",
            "  local uri = { getScheme = function(self) return scheme end, getAuthority = function(self) return authority end,",
            "    getPathSegments = function(self) return { size = function(self) return #segments end,",
            "      get = function(self, i) return segments[i + 1] end } end }",
            "  local param = { args = { [0] = uri, [1] = true, [2] = observer }, set = false }",
            "  param.getArgument = function(self, index) return self.args[index] end",
            "  param.setResult = function(self, value) self.set = true end",
            "  local done = before(hook, param)",
            "  return done, param.set",
            "end");

    private static boolean skipped(Globals globals, String variant, String scheme, String authority, String observer) {
        Varargs result = Scripts.run(globals, "return observe('" + variant + "', " + scheme + ", " + authority + ", " +
                observer + (observer.contains(",") ? "" : ", nil") + ")");
        assertEquals(result.arg(1).toboolean(), result.arg(2).toboolean());
        return result.arg(1).toboolean();
    }

    @Test
    public void observersOfRestrictedProvidersAreNotRegistered() throws Exception {
        Globals globals = Scripts.load("contentobserver_skip", STUBS);
        for (String authority : new String[]{"'call_log'", "'0@call_log'", "'call_log_shadow'", "'call_composer_locations'"})
            assertTrue(authority, skipped(globals, "call_log", "'content'", authority, "{}"));
        // All content, of apps targeting below Android 8
        assertTrue(skipped(globals, "call_log", "'content'", "nil", "{}"));
        // Other providers and schemes, another variant, and a missing observer, for which Android throws
        assertFalse(skipped(globals, "call_log", "'content'", "'com.android.contacts'", "{}"));
        assertFalse(skipped(globals, "call_log", "'file'", "nil", "{}"));
        assertFalse(skipped(globals, "other", "'content'", "'call_log'", "{}"));
        assertFalse(skipped(globals, "call_log", "'content'", "'call_log'", "nil"));

        // What the groups keep, and the roots, whose observers see all changes
        assertTrue(skipped(globals, "contacts", "'content'", "'com.android.contacts'", "{}, 'contacts'"));
        assertTrue(skipped(globals, "contacts", "'content'", "'com.android.contacts'", "{}, nil"));
        assertFalse(skipped(globals, "contacts", "'content'", "'com.android.contacts'", "{}, 'provider_status'"));
        assertTrue(skipped(globals, "calendars", "'content'", "'com.android.calendar'", "{}, 'events/1'"));
        assertFalse(skipped(globals, "calendars", "'content'", "'com.android.calendar'", "{}, 'properties'"));
        assertTrue(skipped(globals, "mmssms", "'content'", "'mms-sms'", "{}, 'conversations'"));
        assertTrue(skipped(globals, "mmssms", "'content'", "'cellbroadcasts'", "{}, 'history'"));
        assertTrue(skipped(globals, "blockednumber", "'content'", "'com.android.blockednumber'", "{}"));
        assertTrue(skipped(globals, "voicemail", "'content'", "'com.android.voicemail'", "{}"));
    }

    // The text of the next alarm changes when an alarm rings; the other settings and all content stay observed
    @Test
    public void observersOfTheNextAlarmAreNotRegistered() throws Exception {
        Globals globals = Scripts.load("contentobserver_skip", STUBS);
        assertTrue(skipped(globals, "next_alarm", "'content'", "'settings'", "{}, 'system/next_alarm_formatted'"));
        assertTrue(skipped(globals, "next_alarm", "'content'", "'0@settings'", "{}, 'system/next_alarm_formatted'"));
        assertFalse(skipped(globals, "next_alarm", "'content'", "'settings'", "{}, 'system/screen_brightness'"));
        assertFalse(skipped(globals, "next_alarm", "'content'", "'settings'", "{}, 'secure/next_alarm_formatted'"));
        assertFalse(skipped(globals, "next_alarm", "'content'", "'settings'", "{}, 'system'"));
        assertFalse(skipped(globals, "next_alarm", "'content'", "'call_log'", "{}"));
        assertFalse(skipped(globals, "next_alarm", "'content'", "nil", "{}"));
        assertFalse(skipped(globals, "call_log", "'content'", "'settings'", "{}, 'system/next_alarm_formatted'"));
    }
}
