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

import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

// What the service writes for the calls of hooked apps and at boot, on a database of its own like XDatabaseTest;
// SQLite and Bundle are part of Android, so this runs on a device, without the module
@RunWith(AndroidJUnit4.class)
public class XProviderDataTest {
    private static final String PKG = "com.example";
    private static final int UID = 10123;

    private File file;
    private XDatabase db;

    @Before
    public void setUp() throws Throwable {
        file = new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(), "xlua-provider-test.db");
        SQLiteDatabase.deleteDatabase(file);
        db = XDatabase.open(file);
    }

    @After
    public void tearDown() {
        if (db != null)
            db.close();
        SQLiteDatabase.deleteDatabase(file);
    }

    // The reports of a call are Bundles; a list of something else, which any app with assignments can send, is an
    // invalid call, not an error of the service, also after the binder, which delivers the list parceled
    @Test
    public void reportList() {
        Bundle report = new Bundle();
        report.putString("hook", "x");
        ArrayList<Bundle> reports = new ArrayList<>(Collections.singletonList(report));
        Bundle good = new Bundle();
        good.putParcelableArrayList("reports", reports);
        assertEquals(1, XProvider.reportList(good).size());
        assertEquals(1, XProvider.reportList(parceled(good)).size());

        assertNull(XProvider.reportList(new Bundle()));

        ArrayList<Intent> others = new ArrayList<>(Collections.singletonList(new Intent("x")));
        Bundle bad = new Bundle();
        bad.putParcelableArrayList("reports", others);
        assertThrows(IllegalArgumentException.class, () -> XProvider.reportList(bad));
        // From Android 14 the typed getter answers none for it after the binder, which reports refuses as missing
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
            assertNull(XProvider.reportList(parceled(bad)));
        else
            assertThrows(IllegalArgumentException.class, () -> XProvider.reportList(parceled(bad)));

        // Not a list: Bundle answers none, which reports refuses as missing
        Bundle string = new Bundle();
        string.putString("reports", "x");
        assertNull(XProvider.reportList(parceled(string)));
    }

    private static Bundle parceled(Bundle bundle) {
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(bundle);
            parcel.setDataPosition(0);
            return parcel.readBundle(XProviderDataTest.class.getClassLoader());
        } finally {
            parcel.recycle();
        }
    }

    // An app reports of itself only: with a report of another app or an incomplete one, none of the call is stored
    @Test
    public void reportsOfTheCallerOnly() {
        Map<String, XHook> hooks = hooks(hook("A", "G"));
        // A use the engine sends restricted, or failed: one which did not restrict would let the app clear its restriction
        // from the log
        Bundle restricted = new Bundle();
        restricted.putInt("restricted", 1);
        Bundle own = report(UID, "A", "use", restricted);
        Bundle other = report(UID + 1, "A", "use", restricted);
        Bundle invalid = report(UID, "A", "use", null);
        Bundle unrestricted = report(UID, "A", "use", new Bundle());

        assertEquals(1, XProvider.Report.all(Collections.singletonList(own), UID, hooks).size());
        assertThrows(SecurityException.class, () -> XProvider.Report.all(Arrays.asList(own, other), UID, hooks));
        assertThrows(SecurityException.class, () -> XProvider.Report.all(Arrays.asList(other, own), UID, hooks));
        assertThrows(IllegalArgumentException.class, () -> XProvider.Report.all(Arrays.asList(own, invalid), UID, hooks));
        assertThrows(IllegalArgumentException.class, () -> XProvider.Report.all(Arrays.asList(own, unrestricted), UID, hooks));
    }

    // The text of a report is limited; a failing hook is notified once, until the reset of the next start
    @Test
    public void reportsLimitTextAndNotifyTheFirstErrorOnly() throws Throwable {
        Map<String, XHook> hooks = hooks(hook("A", "G"));
        db.write(d -> {
            assign(d, PKG, UID, id("A"), -1);
            return null;
        });

        Bundle data = new Bundle();
        data.putString("exception", repeat(20000));
        data.putString("old", repeat(2000));
        XProvider.Report first = write(report(UID, "A", "use", data), hooks);
        assertTrue(first.firstError);
        XProvider.Report second = write(report(UID, "A", "use", data), hooks);
        assertFalse(second.firstError);
        db.read(d -> {
            try (Cursor c = d.rawQuery("SELECT exception, old FROM assignment", null)) {
                assertTrue(c.moveToFirst());
                assertEquals(16384 + 1, c.getString(0).length());
                assertEquals(1024 + 1, c.getString(1).length());
            }
            return null;
        });

        // No assignment, like for the package of another app: nothing stored, nothing notified
        XProvider.Report none = write(report(UID, "B", "use", data), hooks);
        assertNull(none.used);
        assertFalse(none.firstError);
    }

    // The engine tells that an app ran without its hooks with the hook id xlua, which has no assignment: only an app which
    // has assignments is told about, nothing is stored of it, and the report is of the engine only: an install with a text
    @Test
    public void engineReportsAreOfAnAssignedApp() throws Throwable {
        Map<String, XHook> hooks = hooks(hook("A", "G"));
        db.write(d -> {
            assign(d, PKG, UID, id("A"), -1);
            return null;
        });
        Bundle data = new Bundle();
        data.putString("exception", "The app ran with its real values");
        XProvider.Report first = write(engineReport(UID, "install", data), hooks);
        assertTrue(first.engine);
        assertFalse(first.firstError);
        assertFalse(first.notifiesUse());
        // No row of the hook in the assignments, which would show in backups and make the app answered
        assertEquals(Collections.singletonList(id("A") + ":-1"), rows("SELECT hook || ':' || installed FROM assignment"));
        assertEquals(Collections.emptyList(), rows("SELECT name FROM setting"));

        // An app without assignments, like another package of the uid, is not told about
        Bundle other = engineReport(UID, "install", data);
        other.putString("packageName", "other.app");
        XProvider.Report none = write(other, hooks);
        assertFalse(none.engine);

        // Only an install with a text, of the caller
        Bundle use = engineReport(UID, "use", data);
        assertThrows(IllegalArgumentException.class, () -> XProvider.Report.all(Collections.singletonList(use), UID, hooks));
        assertThrows(IllegalArgumentException.class, () -> XProvider.Report.all(
                Collections.singletonList(engineReport(UID, "install", new Bundle())), UID, hooks));
        Bundle number = new Bundle();
        number.putInt("exception", 1);
        assertThrows(IllegalArgumentException.class, () -> XProvider.Report.all(
                Collections.singletonList(engineReport(UID, "install", number)), UID, hooks));
        assertThrows(SecurityException.class, () -> XProvider.Report.all(
                Collections.singletonList(engineReport(UID + 1, "install", data)), UID, hooks));
    }

    // With notifications on, the first restricted use of a group is notified, the next one not
    @Test
    public void reportsNotifyTheFirstUseOfAGroup() throws Throwable {
        Map<String, XHook> hooks = hooks(hook("A", "G"));
        db.write(d -> {
            assign(d, PKG, UID, id("A"), -1);
            setting(d, 0, PKG, "notify", "true");
            return null;
        });
        Bundle data = new Bundle();
        data.putInt("restricted", 1);
        XProvider.Report first = write(report(UID, "A", "use", data), hooks);
        assertEquals(-1L, (long) first.used);
        assertTrue(first.notifiesUse());
        XProvider.Report second = write(report(UID, "A", "use", data), hooks);
        assertEquals(first.time, (long) second.used);
        assertFalse(second.notifiesUse());
    }

    // New hooks go to the apps which restrict their group, of the user asked for, of the enabled collections;
    // assignments there are already are kept and the hooks the map leaves out, like moved ones, do not count
    @Test
    public void assignsToTheAppsRestrictingTheGroup() throws Throwable {
        XHook a = hook("A", "G");
        XHook b = hook("B", "G");
        XHook c = hook("C", "H");
        // Which the app restricted in the group it was in before
        XHook moved = hook("SubscriptionInfo.getMcc", "G");
        XHook other = XHook.fromJSON(json("Other", "O", "G"));
        Map<String, XHook> hooks = hooks(a, b, c, moved);
        int profile = Util.getUserUid(10, 10200);
        db.write(d -> {
            assign(d, "app.g", UID, a.getId(), 1);
            assign(d, "app.h", UID + 1, c.getId(), 1);
            assign(d, "app.moved", UID + 2, moved.getId(), 1);
            assign(d, "app.has", UID + 3, a.getId(), 1);
            assign(d, "app.has", UID + 3, b.getId(), 7);
            assign(d, "app.profile", profile, a.getId(), 1);
            return null;
        });

        int[] counts = XProvider.assignToRestricting(db, hooks, Arrays.asList(b, other), 0, false, false);
        assertEquals(1, counts[0]);
        assertEquals(1, counts[1]);
        assertTrue(assigned("app.g", UID, b.getId()));
        assertFalse(assigned("app.h", UID + 1, b.getId()));
        assertFalse(assigned("app.moved", UID + 2, b.getId()));
        assertFalse(assigned("app.profile", profile, b.getId()));
        assertFalse(assigned("app.g", UID, other.getId()));
        // Kept, not replaced
        db.read(d -> {
            try (Cursor cursor = d.rawQuery("SELECT assigned FROM assignment WHERE package = 'app.has' AND hook = ?",
                    new String[]{b.getId()})) {
                assertTrue(cursor.moveToFirst());
                assertEquals(7, cursor.getLong(0));
            }
            return null;
        });

        // Any collection, all users
        counts = XProvider.assignToRestricting(db, hooks, Collections.singletonList(other), null, true, false);
        assertEquals(3, counts[0]);
        assertTrue(assigned("app.profile", profile, other.getId()));
        assertFalse(assigned("app.h", UID + 1, other.getId()));
    }

    // More hooks than one statement takes
    @Test
    public void assignsManyHooks() throws Throwable {
        XHook a = hook("A", "G");
        Map<String, XHook> hooks = hooks(a);
        List<XHook> targets = new ArrayList<>();
        for (int i = 0; i < 450; i++)
            targets.add(hook("Many" + i, "G"));
        db.write(d -> {
            assign(d, "app.g", UID, a.getId(), 1);
            return null;
        });
        assertArrayEquals(new int[]{450, 1}, XProvider.assignToRestricting(db, hooks, targets, null, false, false));
        assertTrue(assigned("app.g", UID, targets.get(449).getId()));
        db.read(d -> {
            try (Cursor cursor = d.rawQuery("SELECT COUNT(*) FROM assignment WHERE package = 'app.g' AND uid = " + UID +
                    " AND assigned = -1 AND installed = -1 AND used = -1 AND restricted = 0 AND exception IS NULL", null)) {
                assertTrue(cursor.moveToFirst());
                assertEquals(450, cursor.getInt(0));
            }
            return null;
        });
    }

    // Each app gets the new hooks in a transaction of its own, so a start which is interrupted goes on with the others
    @Test
    public void interruptedAssignmentGoesOn() throws Throwable {
        XHook a = hook("A", "G");
        XHook b = hook("B", "G");
        Map<String, XHook> hooks = hooks(a, b);
        db.write(d -> {
            assign(d, "app.one", UID, a.getId(), 1);
            assign(d, "app.two", UID + 1, a.getId(), 1);
            d.execSQL("CREATE TRIGGER fail BEFORE INSERT ON assignment WHEN NEW.package = 'app.two' BEGIN SELECT RAISE(ABORT, 'x'); END");
            return null;
        });
        assertThrows(Throwable.class,
                () -> XProvider.assignToRestricting(db, hooks, Collections.singletonList(b), null, false, false));
        assertTrue(assigned("app.one", UID, b.getId()));
        assertFalse(assigned("app.two", UID + 1, b.getId()));

        db.write(d -> {
            d.execSQL("DROP TRIGGER fail");
            return null;
        });
        assertArrayEquals(new int[]{1, 1},
                XProvider.assignToRestricting(db, hooks, Collections.singletonList(b), null, false, false));
        assertTrue(assigned("app.two", UID + 1, b.getId()));
    }

    // Switching off the last hook of a group the screens show removes the ones they do not show too, like of another
    // Android version, else the next update would take the group for restricted; not before, and none of other groups
    @Test
    public void groupSwitchedOffLeavesNoHiddenHooks() throws Throwable {
        XHook a = hook("A", "G");
        XHook b = hook("B", "G");
        XHook newer = XHook.fromJSON(json("Privacy", "Newer", "G").replace("\"minSdk\": 28", "\"minSdk\": 999"));
        XHook elsewhere = XHook.fromJSON(json("Privacy", "Elsewhere", "H").replace("\"minSdk\": 28", "\"minSdk\": 999"));
        Map<String, XHook> hooks = hooks(a, b, newer, elsewhere);
        db.write(d -> {
            for (XHook hook : Arrays.asList(b, newer, elsewhere))
                assign(d, PKG, UID, hook.getId(), 1);
            assign(d, PKG, UID, "Privacy.Unknown", 1);
            return null;
        });
        assertEquals(0, (int) db.write(d -> XProvider.deleteHidden(d, PKG, UID, Collections.singletonList("G"), hooks)));
        assertEquals(1, (int) db.write(d -> {
            d.delete("assignment", "hook = ?", new String[]{b.getId()});
            return XProvider.deleteHidden(d, PKG, UID, Collections.singletonList("G"), hooks);
        }));
        assertEquals(Arrays.asList(elsewhere.getId(), "Privacy.Unknown"), rows("SELECT hook FROM assignment ORDER BY hook"));
    }

    // Apps and users removed while the service did not listen lose their restrictions and settings at boot,
    // like clearApp with its settings and clearData; others keep theirs
    @Test
    public void removedAppsAndUsersLoseTheirSettings() throws Throwable {
        int profile = Util.getUserUid(10, UID);
        db.write(d -> {
            assign(d, PKG, UID, id("A"), 1);
            assign(d, "kept.app", UID + 1, id("A"), 1);
            assign(d, PKG, profile, id("A"), 1);
            setting(d, 0, PKG, "value.email", "a");
            setting(d, 0, "kept.app", "value.email", "b");
            setting(d, 0, "global", "collection", "Privacy");
            setting(d, 10, PKG, "value.email", "c");
            setting(d, 10, "global", "collection", "Privacy");
            setting(d, -1, "service", "builtins_enabled", "x");
            setting(d, -1, "service", "developer." + PKG, "x");
            setting(d, -1, "service", "developer.kept.app", "x");
            setting(d, -1, "serial", "10", "10");
            setting(d, -1, "serial", "11", "11");
            setting(d, -1, "scope", "10", "x");

            XProvider.removeData(d, Collections.singletonList(new String[]{PKG, Integer.toString(UID)}),
                    Collections.singletonList(10));
            return null;
        });
        assertEquals(Arrays.asList("kept.app:" + (UID + 1)), rows("SELECT package || ':' || uid FROM assignment"));
        // The app and the user are gone with what the service keeps of them
        assertEquals(Arrays.asList("-1:serial:11", "-1:service:builtins_enabled", "-1:service:developer.kept.app",
                        "0:global:collection", "0:kept.app:value.email"),
                rows("SELECT user || ':' || category || ':' || name FROM setting ORDER BY user, category, name"));
    }

    // The secret of the default Android ID is made once and read again after a restart of the service, also after
    // all settings of the users were cleared
    @Test
    public void keptSecretStays() throws Throwable {
        byte[] secret = db.write(d -> XProvider.keptSecret(d, null));
        assertEquals(32, secret.length);
        db.write(d -> {
            setting(d, 0, "global", "collection", "Privacy");
            return d.delete("setting", "user >= 0", null);
        });
        assertArrayEquals(secret, db.write(d -> XProvider.keptSecret(d, null)));
        // Not replaced by the one of before
        assertArrayEquals(secret, db.write(d -> XProvider.keptSecret(d, new byte[32])));
        assertEquals(Collections.singletonList("-1:service:ids_secret"),
                rows("SELECT user || ':' || category || ':' || name FROM setting"));

        // A new database, like after a corruption, gets the one the apps have identifiers of
        db.write(d -> d.delete("setting", null, null));
        assertArrayEquals(secret, db.write(d -> XProvider.keptSecret(d, secret)));
        assertArrayEquals(secret, db.write(d -> XProvider.keptSecret(d, null)));
    }

    // The developer of an app is of the signatures SettingsProvider reads, and kept, so a lookup of the signatures
    // which fails gives the one read before; never read, it is none, so of the package
    @Test
    @SuppressWarnings("deprecation")
    public void developerOfTheSignaturesIsKept() throws Throwable {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        PackageManager pm = context.getPackageManager();
        Signature[] own = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES).signatures;
        byte[][] signatures = XProvider.getSignatures(pm, context.getPackageName());
        assertTrue(own.length > 0);
        assertEquals(own.length, signatures.length);
        for (int i = 0; i < own.length; i++)
            assertArrayEquals(own[i].toByteArray(), signatures[i]);

        String developer = FakeIds.signer(signatures);
        assertNull(XProvider.keptDeveloper(db, PKG, null));
        assertEquals(developer, XProvider.keptDeveloper(db, PKG, developer));
        assertEquals(developer, XProvider.keptDeveloper(db, PKG, null));
        assertEquals("signer:other", XProvider.keptDeveloper(db, PKG, "signer:other"));
        assertEquals("signer:other", XProvider.keptDeveloper(db, PKG, null));
        assertNull(XProvider.keptDeveloper(db, "kept.app", null));
        assertEquals(Collections.singletonList("-1:service:developer." + PKG),
                rows("SELECT user || ':' || category || ':' || name FROM setting"));
    }

    private XProvider.Report write(Bundle report, Map<String, XHook> hooks) throws Throwable {
        XProvider.Report result = XProvider.Report.all(Collections.singletonList(report), UID, hooks).get(0);
        db.write(d -> {
            result.write(d);
            return null;
        });
        return result;
    }

    private boolean assigned(String pkg, int uid, String hook) throws Throwable {
        return db.read(d -> {
            try (Cursor c = d.rawQuery("SELECT 1 FROM assignment WHERE package = ? AND uid = ? AND hook = ?",
                    new String[]{pkg, Integer.toString(uid), hook})) {
                return c.moveToFirst();
            }
        });
    }

    private List<String> rows(String sql) throws Throwable {
        return db.read(d -> {
            List<String> result = new ArrayList<>();
            try (Cursor c = d.rawQuery(sql, null)) {
                while (c.moveToNext())
                    result.add(c.getString(0));
            }
            return result;
        });
    }

    private static void assign(SQLiteDatabase d, String pkg, int uid, String hook, long assigned) {
        ContentValues cv = new ContentValues();
        cv.put("package", pkg);
        cv.put("uid", uid);
        cv.put("hook", hook);
        cv.put("assigned", assigned);
        cv.put("installed", -1);
        cv.put("used", -1);
        cv.put("restricted", 0);
        d.insertOrThrow("assignment", null, cv);
    }

    private static void setting(SQLiteDatabase d, int user, String category, String name, String value) {
        ContentValues cv = new ContentValues();
        cv.put("user", user);
        cv.put("category", category);
        cv.put("name", name);
        cv.put("value", value);
        d.insertOrThrow("setting", null, cv);
    }

    // Reported at time 5
    private static Bundle report(int uid, String name, String event, Bundle data) {
        Bundle args = new Bundle();
        args.putString("hook", id(name));
        args.putString("packageName", PKG);
        args.putInt("uid", uid);
        args.putString("event", event);
        args.putLong("time", 5);
        args.putBundle("data", data);
        return args;
    }

    private static Bundle engineReport(int uid, String event, Bundle data) {
        Bundle args = report(uid, "A", event, data);
        args.putString("hook", XProvider.ENGINE_HOOK);
        return args;
    }

    private static Map<String, XHook> hooks(XHook... hooks) {
        Map<String, XHook> result = new HashMap<>();
        for (XHook hook : hooks)
            result.put(hook.getId(), hook);
        return result;
    }

    private static String id(String name) {
        return Util.COLLECTION_DEFAULT + "." + name;
    }

    private static XHook hook(String name, String group) {
        try {
            return XHook.fromJSON(json(Util.COLLECTION_DEFAULT, name, group));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String json(String collection, String name, String group) {
        return "{\"collection\": \"" + collection + "\", \"group\": \"" + group + "\"," +
                " \"name\": \"" + name + "\", \"author\": \"Test\", \"className\": \"android.location.Location\"," +
                " \"parameterTypes\": [], \"minSdk\": 28, \"enabled\": true, \"luaScript\": \"\"}";
    }

    private static String repeat(int count) {
        char[] chars = new char[count];
        Arrays.fill(chars, 'x');
        return new String(chars);
    }
}
