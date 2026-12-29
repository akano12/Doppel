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

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.Process;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

// Client of the service, used by the screens of the app, by system server (see ReceiverPackage) and by the hook engine.
// Calls block: the screens call from a background thread; the engine calls on the main thread at the start of an app.
final class Data {
    private static final String TAG = "XLua.Data";

    // Setting names the service and the manager share: the category of the settings of a user for all apps (which the
    // engine reads too, see XCore.getSettings), the settings in it, with the manager's colors, and the settings of an app
    static final String GLOBAL = "global";
    static final String COLLECTION = "collection";
    static final String RESTRICT_NEW_APPS = "restrict_new_apps";
    static final String NOTIFY_NEW_APPS = "notify_new_apps";
    static final String THEME = "theme";
    static final String PALETTE = "palette";
    static final String BLACK = "black";
    // Of an app, in its own category
    static final String FORCE_STOP = "forcestop";
    static final String NOTIFY = "notify";

    private Data() {
    }

    // The service runs a module of the same version as this app
    static boolean isAvailable(Context context) {
        return isAvailable(getVersion(context));
    }

    static boolean isAvailable(int version) {
        return (version == BuildConfig.VERSION_CODE);
    }

    // Version of the module of the service, -1 when the module is not running; only the app and system server get it,
    // hooked apps ask with getServiceVersion
    static int getVersion(Context context) {
        try {
            // No answer is no module, see XCore.hookSettings
            Bundle result = context.getContentResolver().call(XProvider.getURI(), XProvider.METHOD, "getVersion", new Bundle());
            return (result == null ? -1 : result.getInt("version", -1));
        } catch (Throwable ex) {
            Log.e(TAG, Log.getStackTraceString(ex));
            return -1;
        }
    }

    // Version of the module of the service as it tells an app with assignments, which the engine asks before it reads
    // its hooks: the service keeps the code of the module it started with until a reboot, so after an update the engine
    // of a started app is of another version than the service, which sends parcels of its own layout; a service of before
    // this query refuses it (the error of the settings provider, or a SecurityException).
    // The engine compares it with isAvailable(version), see XCore.sameVersion.
    // With the key of the scope an app which is not in the scope the service knows is added to it, see XProvider.joinScope.
    static int getServiceVersion(Context context, String scopeKey) {
        try (Cursor cursor = query(context, "getServiceVersion", scopeKey == null ? null : new String[]{scopeKey})) {
            return (cursor.moveToFirst() ? cursor.getInt(0) : -1);
        }
    }

    // The parcels of the service are made by the module it runs, which has another layout after an update until a reboot:
    // the manager does not read them then, wherever it was opened, like from the state of a screen it saved or from an old
    // notification, instead of showing what the layout of the other version makes of them. The version of the service
    // cannot change within a process of the manager: a restart of system server ends it. The engine has no permission to
    // ask, see getServiceVersion.
    private static volatile boolean sameVersion = false;

    private static void requireSameVersion(Context context) {
        if (sameVersion || !BuildConfig.APPLICATION_ID.equals(context.getPackageName()))
            return;
        requireSameVersion(getVersion(context), context);
        sameVersion = true;
    }

    static void requireSameVersion(int version, Context context) {
        if (!isAvailable(version))
            throw new ModuleVersionException(ApplicationEx.localized(context)
                    .getString(R.string.msg_module_version, version, BuildConfig.VERSION_CODE));
    }

    // The service runs another version of the module than this app, or none; the message is for the user
    static class ModuleVersionException extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        ModuleVersionException(String message) {
            super(message);
        }

        @Override
        public String toString() {
            return getMessage();
        }
    }

    // The service gave no answer. The message is for the log: system server calls too, which has other resources; the
    // screens say it in the language of the app, see Ui.describe
    static class NoAnswerException extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        NoAnswerException(String method) {
            super("No answer of the service to " + method + ", see the system log");
        }
    }

    // The service answers each call it did with a Bundle; it answers none when it failed, which it logs, or refused the
    // caller, and throws an illegal argument (see XCore.serve); no answer must not look like a call which was done, like
    // a setting which was saved
    private static Bundle call(Context context, String method, Bundle args) {
        Bundle result = context.getContentResolver().call(XProvider.getURI(), XProvider.METHOD, method, args);
        if (result == null)
            throw new NoAnswerException(method);
        return result;
    }

    // The usage of hooks collected by the engine, in one call, see XCore.flush; the service answers none, like the
    // settings provider gives any app for this method, so a hooked app cannot tell it from a device without Doppel
    static void reports(Context context, ArrayList<Bundle> reports) {
        Bundle args = new Bundle();
        args.putParcelableArrayList("reports", reports);
        context.getContentResolver().call(XProvider.getURI(), XProvider.METHOD, "reports", args);
    }

    // No rows is an answer; no cursor is a failed or refused query, which must not look like empty data, see call
    private static Cursor query(Context context, String method, String[] selection) {
        Cursor cursor = context.getContentResolver()
                .query(XProvider.getURI(), new String[]{XProvider.COLUMN + method}, null, selection, null);
        if (cursor == null)
            throw new NoAnswerException(method);
        return cursor;
    }

    private static <T> List<T> query(Context context, String method, String[] selection, Parcelable.Creator<T> creator) {
        requireSameVersion(context);
        List<T> result = new ArrayList<>();
        try (Cursor cursor = query(context, method, selection)) {
            while (cursor.moveToNext())
                result.add(unmarshall(cursor.getBlob(0), creator));
        }
        return result;
    }

    private static <T> T unmarshall(byte[] data, Parcelable.Creator<T> creator) {
        Parcel parcel = Parcel.obtain();
        try {
            parcel.unmarshall(data, 0, data.length);
            parcel.setDataPosition(0);
            return creator.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }

    // Hook definitions

    // Hook definitions available for the enabled collections, without scripts
    static List<XHook> getHooks(Context context) {
        return query(context, "getHooks2", new String[]{"false", "false"}, XHook.CREATOR);
    }

    // All hook definitions, including disabled hooks and hooks for other Android versions, without scripts (null),
    // with the script of one definition (its id) or with the scripts of the custom definitions (XProvider.SCRIPTS_CUSTOM)
    static List<XHook> getAllHooks(Context context, String scripts) {
        return query(context, "getHooks2", scripts == null
                ? new String[]{"true", "false"}
                : new String[]{"true", "true", scripts}, XHook.CREATOR);
    }

    // Hooks assigned to an app, with their scripts, which come once each, with the first hook which has it, as text or
    // as the bytecode of a built-in script with its flags; each row tells the number of its script, see
    // XProvider.getAssignedHooks
    static List<XHook> getAssignedHooks(Context context, String packageName, int uid) {
        requireSameVersion(context);
        List<XHook> result = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        List<XCore.Script> scripts = new ArrayList<>();
        try (Cursor cursor = query(context, "getAssignedHooks2", new String[]{packageName, Integer.toString(uid)})) {
            while (cursor.moveToNext()) {
                XHook hook = unmarshall(cursor.getBlob(0), XHook.CREATOR);
                if (!cursor.isNull(3)) {
                    int flags = cursor.getInt(4);
                    texts.add(null);
                    scripts.add(new XCore.Script(cursor.getBlob(3),
                            (flags & XProvider.SCRIPT_DEFINES) != 0, (flags & XProvider.SCRIPT_HOOKS) != 0));
                } else if (!cursor.isNull(1)) {
                    texts.add(cursor.getString(1));
                    scripts.add(new XCore.Script(cursor.getString(1)));
                }
                int script = cursor.getInt(2);
                hook.setLuaScript(texts.get(script));
                hook.script = scripts.get(script);
                result.add(hook);
            }
        }
        return result;
    }

    // Ids of the definitions which are part of the app, of the module version which runs,
    // which decides whether deleting a custom definition restores a built-in definition
    static Set<String> getBuiltinIds(Context context) {
        Set<String> ids = new HashSet<>();
        try (Cursor cursor = query(context, "getBuiltinIds", null)) {
            while (cursor.moveToNext())
                ids.add(cursor.getString(0));
        }
        return ids;
    }

    // Ids of the custom definitions, also of those which replace a built-in one
    static Set<String> getCustomIds(Context context) {
        Set<String> ids = new HashSet<>();
        for (XHook hook : getAllHooks(context, null))
            if (!hook.isBuiltin())
                ids.add(hook.getId());
        return ids;
    }

    // Custom definitions as users edit them, for exports and backups
    static JSONArray getCustomHooks(Context context) throws JSONException {
        JSONArray jhooks = new JSONArray();
        for (XHook hook : getAllHooks(context, XProvider.SCRIPTS_CUSTOM))
            if (!hook.isBuiltin())
                jhooks.put(toEditable(hook));
        return jhooks;
    }

    // All users share the definitions, so the service takes them from the owner only, without an answer to the others: the
    // screens of a second user or a work profile say so and switch off what would change them
    static boolean canChangeHooks() {
        return Util.getUserId(Process.myUid()) == 0;
    }

    // A null definition deletes a custom hook, which restores the built-in hook with the same id
    static void putHook(Context context, String id, String definition) {
        if (!canChangeHooks())
            throw new IllegalStateException(ApplicationEx.localized(context).getString(R.string.msg_hooks_owner));
        Bundle args = new Bundle();
        args.putString("id", id);
        args.putString("definition", definition);
        call(context, "putHook", args);
    }

    // Definition as shown to and edited by users
    static JSONObject toEditable(XHook hook) throws JSONException {
        JSONObject jhook = hook.toJSONObject();
        jhook.remove("builtin");
        return jhook;
    }

    // Store a definition as custom definition, which replaces a built-in definition with the same id
    static XHook putCustom(Context context, JSONObject jhook) throws JSONException {
        jhook.put("builtin", false);
        XHook hook = XHook.fromJSONObject(jhook);
        hook.validate();
        putHook(context, hook.getId(), hook.toJSON());
        return hook;
    }

    // The groups of the definitions, once each, by name
    static List<String> getGroupNames(List<XHook> hooks) {
        Set<String> groups = new TreeSet<>();
        for (XHook hook : hooks)
            groups.add(hook.getGroup());
        return new ArrayList<>(groups);
    }

    // Apps and restrictions

    // Installed apps with their assigned hooks
    static List<XApp> getApps(Context context) {
        return query(context, "getApps2", null, XApp.CREATOR);
    }

    static XApp getApp(Context context, String packageName, int uid) {
        for (XApp app : query(context, "getApps2", new String[]{packageName}, XApp.CREATOR))
            if (uid < 0 || app.uid == uid)
                return app;
        return null;
    }

    // Hooks of an app which can be assigned, optionally of one group only
    static List<XHook> getAvailable(List<XHook> hooks, XApp app, List<String> collection, String group) {
        List<XHook> result = new ArrayList<>();
        for (XHook hook : hooks)
            if (hook.isAvailable(app.packageName, collection) &&
                    (group == null || group.equals(hook.getGroup())))
                result.add(hook);
        return result;
    }

    // Assign new definitions to the apps which restrict their groups, like installing from Downloads can,
    // and tell for how many apps
    static String restrictForGroups(Context context, List<XHook> hooks) {
        int apps = assignRestricting(context, getIds(hooks));
        Context localized = ApplicationEx.localized(context);
        return (apps == 0
                ? localized.getString(R.string.msg_restricted_no_apps)
                : localized.getResources().getQuantityString(R.plurals.msg_restricted_apps, apps, apps));
    }

    // Assign or remove hooks, which stops the app when it is stopped automatically, unless it is persistent
    static void assign(Context context, XApp app, List<XHook> hooks, boolean assign) {
        assignHooks(context, getIds(hooks), app.packageName, app.uid, !assign, app.stopsAutomatically(), false);
    }

    private static ArrayList<String> getIds(List<XHook> hooks) {
        ArrayList<String> hookids = new ArrayList<>();
        for (XHook hook : hooks)
            hookids.add(hook.getId());
        return hookids;
    }

    // Restored hooks do not count as restricted recently; the number of assignments added or deleted,
    // the app is stopped only when there are any
    static int assignHooks(Context context, ArrayList<String> hookids,
                           String packageName, int uid, boolean delete, boolean kill, boolean restore) {
        Bundle args = new Bundle();
        args.putBoolean("restore", restore);
        args.putStringArrayList("hooks", hookids);
        args.putString("packageName", packageName);
        args.putInt("uid", uid);
        args.putBoolean("delete", delete);
        args.putBoolean("kill", kill);
        Bundle result = call(context, "assignHooks", args);
        return result.getInt("changed");
    }

    // Assign hooks to the apps of the current user which restrict their group, without stopping them;
    // the number of apps which got hooks
    static int assignRestricting(Context context, ArrayList<String> hookids) {
        Bundle args = new Bundle();
        args.putStringArrayList("hooks", hookids);
        Bundle result = call(context, "assignRestricting", args);
        return result.getInt("apps");
    }

    // Assign all available hooks to a new app
    static void initApp(Context context, String packageName, int uid) {
        Bundle args = new Bundle();
        args.putString("packageName", packageName);
        args.putInt("uid", uid);
        call(context, "initApp", args);
    }

    // Remove the restrictions of an app, optionally with its settings
    static void clearApp(Context context, String packageName, int uid, boolean settings) {
        Bundle args = new Bundle();
        args.putString("packageName", packageName);
        args.putInt("uid", uid);
        args.putBoolean("settings", settings);
        call(context, "clearApp", args);
    }

    // Stop an app, so it starts with the current restrictions and values
    static void forceStop(Context context, XApp app) {
        Bundle args = new Bundle();
        args.putString("packageName", app.packageName);
        args.putInt("uid", app.uid);
        call(context, "forceStop", args);
    }

    // Hook ids assigned to each package of the current user, including hooks which are not available
    static Map<String, List<String>> getAssignments(Context context) {
        Map<String, List<String>> result = new HashMap<>();
        Map<String, String> ids = new HashMap<>(); // One text for each hook, not for each of its up to 100,000s of assignments
        try (Cursor cursor = query(context, "getAssignments", null)) {
            while (cursor.moveToNext())
                result.computeIfAbsent(cursor.getString(0), p -> new ArrayList<>())
                        .add(ids.computeIfAbsent(cursor.getString(2), id -> id));
        }
        return result;
    }

    // Whether an app has assignments, also of hooks which are not loaded or not available
    static boolean hasAssignments(Context context, String packageName, int uid) {
        try (Cursor cursor = query(context, "getAssignments", new String[]{packageName, Integer.toString(uid)})) {
            return cursor.getCount() > 0;
        }
    }

    // The hooks of the assignments of an app, also of hooks which are not loaded or not available
    static Set<String> getAssigned(Context context, String packageName, int uid) {
        Set<String> result = new HashSet<>();
        try (Cursor cursor = query(context, "getAssignments", new String[]{packageName, Integer.toString(uid)})) {
            while (cursor.moveToNext())
                result.add(cursor.getString(2));
        }
        return result;
    }

    // Settings of the current user

    static String getSetting(Context context, String category, String name) {
        return getSetting(context, Util.getUserId(Process.myUid()), category, name);
    }

    static String getSetting(Context context, int user, String category, String name) {
        Bundle args = new Bundle();
        args.putInt("user", user);
        args.putString("category", category);
        args.putString("name", name);
        Bundle result = call(context, "getSetting", args);
        return result.getString("value");
    }

    static boolean getSettingBoolean(Context context, String category, String name) {
        return getSettingBoolean(context, Util.getUserId(Process.myUid()), category, name);
    }

    static boolean getSettingBoolean(Context context, int user, String category, String name) {
        return Boolean.parseBoolean(getSetting(context, user, category, name));
    }

    // Setting a null value deletes the setting
    static void putSetting(Context context, String category, String name, String value) {
        Bundle args = new Bundle();
        args.putInt("user", Util.getUserId(Process.myUid()));
        args.putString("category", category);
        args.putString("name", name);
        args.putString("value", value);
        call(context, "putSetting", args);
    }

    static void putSettingBoolean(Context context, String category, String name, boolean value) {
        putSetting(context, category, name, Boolean.toString(value));
    }

    // Several settings of the current user in one call, null values delete: {category, name, value} each
    static void putSettings(Context context, List<String[]> settings) {
        String[] categories = new String[settings.size()];
        String[] names = new String[settings.size()];
        String[] values = new String[settings.size()];
        for (int i = 0; i < categories.length; i++) {
            categories[i] = settings.get(i)[0];
            names[i] = settings.get(i)[1];
            values[i] = settings.get(i)[2];
        }
        Bundle args = new Bundle();
        args.putInt("user", Util.getUserId(Process.myUid()));
        args.putStringArray("categories", categories);
        args.putStringArray("names", names);
        args.putStringArray("values", values);
        call(context, "putSettings", args);
    }

    // The scope of the current user, which the framework tells the manager, see Scope and XProvider.answers; returns the key
    // of the scope, see XProvider.joinScope
    static String putScope(Context context, Collection<String> scope) {
        Bundle args = new Bundle();
        args.putInt("user", Util.getUserId(Process.myUid()));
        args.putStringArrayList("scope", new ArrayList<>(scope));
        return call(context, "putScope", args).getString("key");
    }

    // Settings of a category (global or a package name) of the current user
    static Map<String, String> getSettings(Context context, String category) {
        return queryMap(context, "getSettings", new String[]{category, Integer.toString(Process.myUid())});
    }

    // The values the service derives for an app, by name: the fake identifiers new each boot, the default Android ID, the
    // seed of the DRM id, the key of fake locations and the suffix of package_probe.lua, see FakeIds.getBootValues
    static Map<String, String> getBootValues(Context context, String packageName, int uid) {
        return queryMap(context, "getBootValues", new String[]{packageName, Integer.toString(uid)});
    }

    // Rows of a name and a value, by name
    private static Map<String, String> queryMap(Context context, String method, String[] selection) {
        Map<String, String> result = new HashMap<>();
        try (Cursor cursor = query(context, method, selection)) {
            while (cursor.moveToNext())
                result.put(cursor.getString(0), cursor.getString(1));
        }
        return result;
    }

    // {category, name, value} of all settings of the current user
    static List<String[]> getAllSettings(Context context) {
        List<String[]> result = new ArrayList<>();
        try (Cursor cursor = query(context, "getAllSettings", null)) {
            while (cursor.moveToNext())
                result.add(new String[]{cursor.getString(0), cursor.getString(1), cursor.getString(2)});
        }
        return result;
    }

    // The apps which run with an old value until they start again, after settings of all apps were changed, but for those
    // which are not stopped automatically
    static List<XApp> getOutdated(Context context, List<XHook> hooks, Set<String> changed) {
        Map<String, Map<String, String>> own = new HashMap<>();
        for (String[] setting : getAllSettings(context))
            own.computeIfAbsent(setting[0], category -> new HashMap<>()).put(setting[1], setting[2]);
        return getOutdated(getApps(context), hooks, own, changed);
    }

    // Those with a hook which reads a changed setting, unless they have their own; own has the settings by package name
    static List<XApp> getOutdated(List<XApp> apps, List<XHook> hooks, Map<String, Map<String, String>> own, Set<String> changed) {
        Map<String, Set<String>> readers = new HashMap<>(); // The changed settings by the id of the hooks which read them
        for (XHook hook : hooks)
            for (String setting : hook.getSettings())
                for (String key : changed)
                    if (setting.equals(FakeIds.baseKey(key)))
                        readers.computeIfAbsent(hook.getId(), id -> new HashSet<>()).add(key);

        List<XApp> result = new ArrayList<>();
        for (XApp app : apps) {
            if (!app.stopsAutomatically())
                continue;
            Map<String, String> settings = own.getOrDefault(app.packageName, Collections.emptyMap());
            for (XAssignment assignment : app.assignments)
                if (readers.getOrDefault(assignment.id, Collections.emptySet()).stream().anyMatch(key -> FakeIds.inherits(key, settings))) {
                    result.add(app);
                    break;
                }
        }
        return result;
    }

    // Enabled hook collections
    static List<String> getCollection(Context context) {
        return Util.parseCollection(getSetting(context, GLOBAL, COLLECTION));
    }

    static void putCollection(Context context, List<String> collection) {
        putSetting(context, GLOBAL, COLLECTION,
                collection.isEmpty() ? null : TextUtils.join(",", collection));
    }

    // Restrictions and settings of the current user; custom definitions are kept
    static void clearData(Context context) {
        clearData(context, Util.getUserId(Process.myUid()), false);
    }

    // Of one user, or of all users with the custom definitions, like when the last user removes the app
    static void clearData(Context context, int user, boolean all) {
        Bundle args = new Bundle();
        args.putInt("user", user);
        args.putBoolean("all", all);
        call(context, "clearData", args);
    }

    // Of a removed user, with its scope, which clearing keeps
    static void removeUser(Context context, int user) {
        Bundle args = new Bundle();
        args.putInt("user", user);
        args.putBoolean("all", false);
        args.putBoolean("removed", true);
        call(context, "clearData", args);
    }

    // An automatic backup failed, which the service tells the user, see XProvider.notifyBackup
    static void notifyBackup(Context context, String reason) {
        Bundle args = new Bundle();
        args.putString("reason", reason);
        call(context, "notifyBackup", args);
    }

    // The crashes Android recorded, of a package, or of all packages with restrictions, Android and Doppel (null)
    static List<Crashes.Crash> getCrashes(Context context, String packageName) {
        requireSameVersion(context);
        try (Cursor cursor = query(context, "getCrashes", packageName == null ? null : new String[]{packageName})) {
            return Crashes.fromCursor(cursor);
        }
    }

    // Restrictions applied: package, uid, hook, used, old and new value
    static Cursor getLog(Context context) {
        return query(context, "getLog", null);
    }
}
