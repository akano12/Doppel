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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// The apps which Fake values offers to stop after values for all apps were saved
public class OutdatedAppsTest {
    private static final String LATITUDE = "location.latitude";

    private final XHook id = hook("Id", FakeIds.ANDROID_ID);
    private final XHook location = hook("Location", "location.type", LATITUDE);
    private final XHook plain = hook("Plain");
    private final Map<String, Map<String, String>> own = new HashMap<>();

    @Test
    public void onlyAppsWithAHookWhichReadsAChangedValue() {
        List<XApp> apps = Arrays.asList(app("id", id, plain), app("location", location), app("plain", plain), app("none"));
        assertEquals("id", outdated(apps, FakeIds.ANDROID_ID));
        assertEquals("id", outdated(apps, FakeIds.ANDROID_ID + FakeIds.MODE));
        assertEquals("location", outdated(apps, LATITUDE, "location.type"));
        assertEquals("id location", outdated(apps, LATITUDE, FakeIds.ANDROID_ID));
        assertEquals("", outdated(apps, "value.email"));
    }

    @Test
    public void notAppsWithAValueOfTheirOwn() {
        List<XApp> apps = Arrays.asList(app("own", location), app("other", location));
        own.put("own", Collections.singletonMap(LATITUDE, "52.52"));
        // One of its other settings does not matter
        own.put("other", Collections.singletonMap(Data.NOTIFY, "true"));
        assertEquals("other", outdated(apps, LATITUDE));
        // Another value which changed too is the one of all apps
        assertEquals("own other", outdated(apps, LATITUDE, "location.type"));
    }

    @Test
    public void notAppsWhichAreNotStoppedAutomatically() {
        XApp persistent = app("persistent", id);
        persistent.persistent = true;
        XApp kept = app("kept", id);
        kept.forceStop = false;
        assertEquals("stopped", outdated(Arrays.asList(persistent, kept, app("stopped", id)), FakeIds.ANDROID_ID));
    }

    // An identifier has a mode beside its value, see FakeIds.getOwnMode
    @Test
    public void identifiersOfAnApp() {
        String value = FakeIds.ANDROID_ID, mode = FakeIds.ANDROID_ID + FakeIds.MODE;
        Map<String, String> settings = new HashMap<>();
        assertTrue(FakeIds.inherits(value, settings));
        assertTrue(FakeIds.inherits(mode, settings));
        // Fixed without a value of its own is the value of all apps
        settings.put(mode, FakeIds.FIXED);
        assertTrue(FakeIds.inherits(value, settings));
        assertFalse(FakeIds.inherits(mode, settings));
        settings.put(mode, FakeIds.BOOT);
        assertFalse(FakeIds.inherits(value, settings));
        assertFalse(FakeIds.inherits(mode, settings));
        // A value without a mode is fixed
        settings.remove(mode);
        settings.put(value, "4e7b19d0c25fa861");
        assertFalse(FakeIds.inherits(value, settings));
        assertFalse(FakeIds.inherits(mode, settings));
    }

    private String outdated(List<XApp> apps, String... changed) {
        List<String> names = new ArrayList<>();
        for (XApp app : Data.getOutdated(apps, Arrays.asList(id, location, plain), own, new HashSet<>(Arrays.asList(changed))))
            names.add(app.packageName);
        return String.join(" ", names);
    }

    private static XApp app(String name, XHook... hooks) {
        XApp app = new XApp();
        app.packageName = name;
        app.assignments = new ArrayList<>();
        for (XHook hook : hooks)
            app.assignments.add(new XAssignment(hook));
        return app;
    }

    private static XHook hook(String name, String... settings) {
        try {
            return XHook.fromJSON("{\"collection\": \"" + Util.COLLECTION_DEFAULT + "\", \"group\": \"Test\"," +
                    " \"name\": \"" + name + "\", \"author\": \"Test\", \"className\": \"android.location.Location\"," +
                    " \"parameterTypes\": [], \"minSdk\": 0, \"enabled\": true," +
                    " \"settings\": [" + (settings.length == 0 ? "" : "\"" + String.join("\", \"", settings) + "\"") + "]," +
                    " \"luaScript\": \"\"}");
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
