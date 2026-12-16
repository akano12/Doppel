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

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.database.Cursor;
import android.os.Bundle;
import android.os.Process;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeTrue;

// The app of a work profile or a secondary user reads and changes the settings and restrictions of its own user only,
// never those of the owner, nor the custom definitions, which all users share. Runs in such a user only
// (am instrument --user <id>), skipped in the owner; needs the module running. What it stores is removed again.
@RunWith(AndroidJUnit4.class)
public class ProfileTest {
    private static final String SETTING = "profile_test";
    // An app every user has
    private static final String PACKAGE = "com.android.settings";

    @Test
    public void profileActsForItsOwnUserOnly() throws Throwable {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        int user = Util.getUserId(Process.myUid());
        assumeTrue("Runs in the owner", user != 0);
        assumeTrue("Module not running", Data.isAvailable(context));
        ApplicationInfo ai = context.getPackageManager().getApplicationInfo(PACKAGE, 0);
        int owner = Util.getUserUid(0, Util.getAppId(ai.uid));
        assumeTrue("Has restrictions: " + PACKAGE, !Data.hasAssignments(context, PACKAGE, ai.uid));
        ArrayList<String> ids = new ArrayList<>(Arrays.asList("Privacy.WifiInfo.getSSID", "Privacy.WifiInfo.getBSSID"));
        ContentResolver resolver = context.getContentResolver();

        try {
            // Its own
            Data.putSetting(context, Data.GLOBAL, SETTING, "1");
            assertEquals("1", Data.getSetting(context, Data.GLOBAL, SETTING));
            assertEquals(2, Data.assignHooks(context, ids, PACKAGE, ai.uid, false, false, false));
            assertNotNull(Data.getApp(context, PACKAGE, ai.uid));

            // Of the owner: no answer, like a call which failed
            assertThrows(IllegalStateException.class, () -> Data.getSetting(context, 0, Data.GLOBAL, SETTING));
            Bundle put = new Bundle();
            put.putInt("user", 0);
            put.putString("category", Data.GLOBAL);
            put.putString("name", SETTING);
            put.putString("value", "owner");
            assertNull(resolver.call(XProvider.getURI(), XProvider.METHOD, "putSetting", put));
            assertThrows(IllegalStateException.class, () ->
                    Data.assignHooks(context, ids, PACKAGE, owner, false, false, false));
            assertThrows(IllegalStateException.class, () -> Data.clearApp(context, PACKAGE, owner, true));
            assertThrows(IllegalStateException.class, () -> Data.clearData(context, 0, false));
            assertThrows(IllegalStateException.class, () -> Data.clearData(context, user, true));
            // The definitions are of all users
            assertThrows(IllegalStateException.class, () -> Data.putHook(context, "Test.profile", null));
            for (String method : new String[]{"getSettings", "getBootValues", "getAssignedHooks2", "getAssignments"})
                try (Cursor cursor = resolver.query(XProvider.getURI(), new String[]{XProvider.COLUMN + method}, null,
                        new String[]{PACKAGE, Integer.toString(owner)}, null)) {
                    assertNull(method, cursor);
                }
            // The apps are of its own user
            assertNull(Data.getApp(context, PACKAGE, owner));
        } finally {
            Data.putSetting(context, Data.GLOBAL, SETTING, null);
            Data.assignHooks(context, ids, PACKAGE, ai.uid, true, false, false);
        }
        assertNull(Data.getSetting(context, Data.GLOBAL, SETTING));
    }
}
