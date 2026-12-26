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

package eu.faircode.xlua;

import android.app.ActivityManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.database.Cursor;
import android.database.CursorWrapper;
import android.database.MatrixCursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.DropBoxManager;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.StrictMode;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;

// The service in system server, called through the settings provider (see XCore.hookSettings).
// Apps can report usage and read their own restrictions, settings and fake values, the settings for all apps and the
// version of the service, everything else is limited to the app and the system uid, which system server shares with some
// system apps, like Settings.
class XProvider {
    private static final String TAG = "XLua.Provider";

    // Selections of the rows of an app and of one of its assignments or groups; the arguments are the package name,
    // the uid as a string and the hook id or the group name
    private static final String WHERE_APP = "package = ? AND uid = ?";
    private static final String WHERE_ASSIGNMENT = "package = ? AND uid = ? AND hook = ?";
    private static final String WHERE_GROUP = "package = ? AND uid = ? AND name = ?";
    // Selection of the rows of the apps of a user, see getUidRange
    private static final String WHERE_USER = "uid >= ? AND uid <= ?";
    // Selection of a setting: the user, the category and the name
    private static final String WHERE_SETTING = "user = ? AND category = ? AND name = ?";
    // Selection of the settings of a user, all or of a category
    private static final String WHERE_SETTINGS = "user = ?";
    private static final String WHERE_CATEGORY = "user = ? AND category = ?";

    // Loading and changing the definitions is serialized; the maps are replaced instead of changed,
    // so they are read without the lock, also during database calls
    private static final Object lock = new Object();

    // Read without the lock once it is open and loaded, see loadData
    private static volatile XDatabase db = null;
    private static volatile Map<String, XHook> hooks = null;
    private static volatile Map<String, XHook> builtins = null;
    private static volatile boolean reload = false; // A database which was opened again needs its definitions and scopes again
    // The scope in the framework the manager of each user told the service, see putScope; a user without an entry never did
    private static volatile Map<Integer, Set<String>> scopes = null;
    private static volatile Set<Integer> assigned = null; // See mayAnswer
    private static byte[] bootSecret = null; // See getBootSecret
    private static volatile byte[] keptSecret = null; // See getKeptSecret
    private static volatile boolean failureNotified = false; // See loadData

    // Callers the service answers, see answers
    static final int CALLER_NONE = 0;
    static final int CALLER_ASSIGNED = 1; // An app with assignments, which can call for itself only
    static final int CALLER_PERMITTED = 2; // System server or the app, of which the permission was checked

    // The service answers calls of the settings provider with this method and queries of columns with this
    // prefix, see XCore.hookSettings and Data
    static final String METHOD = "xlua";
    static final String COLUMN = "xlua.";

    static Uri getURI() {
        return Settings.System.CONTENT_URI;
    }

    private static void loadData(Context context) throws RemoteException {
        boolean loaded = false;
        try {
            // Once everything is loaded the calls do not take this lock, which a write of a definition holds (their database
            // reads, other than lookups, still wait for the write); the reads here are of volatile fields, and a reload
            // sets reload first, under the lock
            XDatabase current = db;
            if (current == null || !current.isOpen() || hooks == null || reload)
                synchronized (lock) {
                    // Open again after Android deleted a corrupt database, else every call fails until a reboot;
                    // the custom definitions are gone with it. The definitions of before stay until the new ones are
                    // loaded, so a call which is running meanwhile never finds none.
                    if (db == null || !db.isOpen()) {
                        reload = true;
                        db = XDatabase.open();
                        // The one the apps have identifiers of since the start, else they get others after a restart
                        byte[] known = keptSecret;
                        if (known != null)
                            db.write(d -> keptSecret(d, known));
                    }
                    if (hooks == null || reload) {
                        loadHooks(context);
                        reload = false;
                        loaded = true;
                    }
                }
        } catch (Throwable ex) {
            // Restricted apps get no hooks and start without them (see XCore.hookPackage), which the user has to hear about,
            // once: every call fails the same way. XCore.answers decides what a caller gets then: system server, the app and
            // the apps answered as apps with assignments since the start get no answer, so their engine tries again; every
            // other app gets the answer of a device without Doppel, also a restricted one, which cannot be told apart without
            // the data, so it runs without hooks until it is started again once the data loads. Telling it more would tell
            // every app, which can ask the same, that Doppel is there, so the notification is the signal.
            if (!failureNotified) {
                failureNotified = true;
                failureNotified = notifyData(context, false);
            }
            throw failed(ex);
        }
        // Loaded, so a failure later is a new one, which is notified again
        if (failureNotified)
            failureNotified = false;

        // Cleared first: calls of several threads find a corrupt database at the same time
        if (XDatabase.lost) {
            XDatabase.lost = false;
            XDatabase.lost = !notifyData(context, true);
        }

        // Without holding the lock; restrictions keep working without the new assignments, and a step which fails, like on
        // a full disk, keeps none of the others from running
        if (loaded)
            for (Step step : new Step[]{XProvider::assignNewBuiltins, XProvider::assignMovedBuiltins,
                    XProvider::removeObsoleteAssignments, () -> removeRemovedApps(context)})
                try {
                    step.run();
                } catch (Throwable ex) {
                    Log.e(TAG, Log.getStackTraceString(ex));
                }
    }

    private interface Step {
        void run() throws Throwable;
    }

    // To each user who has Doppel, which need not be the owner: the data is of all users. False when none could be shown it,
    // like early in a boot, when the system cannot show notifications yet, so the next call tries again.
    private static boolean notifyData(Context context, boolean lost) {
        long ident = Binder.clearCallingIdentity();
        try {
            UserManager um = context.getSystemService(UserManager.class);
            // public long[] getSerialNumbersOfUsers(boolean excludeDying)
            long[] serials = (long[]) UserManager.class.getMethod("getSerialNumbersOfUsers", boolean.class).invoke(um, true);
            boolean shown = false;
            for (long serial : serials)
                try {
                    // public int getIdentifier()
                    int userid = (int) UserHandle.class.getMethod("getIdentifier").invoke(um.getUserForSerialNumber(serial));
                    Context ctx = Util.createContextForUser(context, userid);
                    try {
                        Util.getApplicationInfo(ctx.getPackageManager(), BuildConfig.APPLICATION_ID, 0);
                    } catch (PackageManager.NameNotFoundException ignored) {
                        continue;
                    }
                    XNotify.notifyData(ctx, userid, lost);
                    shown = true;
                } catch (Throwable ex) {
                    Log.w(TAG, "Data notification lost=" + lost + " user serial=" + serial + ": " + ex);
                }
            return shown;
        } catch (Throwable ex) {
            Log.w(TAG, "Data notification lost=" + lost + ": " + ex);
            return false;
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    // An automatic backup of the app failed, see AutoBackupReceiver: the service posts it, so the app needs no permission
    // to notify (Android 13 and later); to the user of the caller
    private static Bundle notifyBackup(Context context, Bundle extras) throws Throwable {
        int userid = Util.getUserId(Binder.getCallingUid());
        long ident = Binder.clearCallingIdentity();
        try {
            XNotify.notifyBackup(Util.createContextForUser(context, userid), userid, extras.getString("reason"));
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
        return new Bundle();
    }

    // Assignments of removed built-in definitions are dead rows, which getApps skips;
    // a custom definition with the same id, like one of Downloads, keeps its assignments,
    // also when it is stored but could not be loaded, see loadHooks
    private static void removeObsoleteAssignments() throws Throwable {
        final Map<String, XHook> all = hooks;
        db.write(d -> {
            for (String name : XDatabase.REMOVED) {
                String id = XHook.builtinId(name);
                if (all.containsKey(id))
                    continue;
                int rows = d.delete("assignment", "hook = ? AND hook NOT IN (SELECT id FROM hook)", new String[]{id});
                if (rows > 0)
                    Log.i(TAG, "Removed assignments of hook " + id + " rows=" + rows);
            }
            return null;
        });
    }

    // Restrictions and settings of apps with restrictions, and of users with settings or a scope, removed while
    // ReceiverPackage was not registered, like with the module off or before the boot finished, which backups would else
    // keep; per user, as system user. Settings of an app without restrictions stay, since a restore stores the settings of
    // apps which are installed later.
    // shortcut: an app removed for the owner only, which a work profile still has, is found for the owner too, so its
    // restrictions stay; upgrade to ApplicationInfo.FLAG_INSTALLED once it tells these from archived apps
    private static void removeRemovedApps(Context context) throws Throwable {
        final List<String[]> apps = db.read(d -> {
            List<String[]> result = new ArrayList<>();
            try (Cursor cursor = d.query(true, "assignment", new String[]{"package", "uid"},
                    null, null, null, null, null, null)) {
                while (cursor.moveToNext())
                    result.add(new String[]{cursor.getString(0), cursor.getString(1)});
            }
            return result;
        });
        // The owner is never removed; the built-in hooks known to the service (user -1) are no user
        final Set<Integer> users = new TreeSet<>();
        for (int user : scopes.keySet())
            if (user > 0)
                users.add(user);
        final Map<String, String> serials = readSettings(-1, CATEGORY_SERIAL);
        db.read(d -> {
            try (Cursor cursor = d.query(true, "setting", new String[]{"user"},
                    "user > 0", null, null, null, null, null)) {
                while (cursor.moveToNext())
                    users.add(cursor.getInt(0));
            }
            return null;
        });

        final List<String[]> removed;
        final List<Integer> removedUsers = new ArrayList<>();
        final Map<Integer, String> newSerials = new HashMap<>();
        final Map<Integer, PackageManager> pms = new HashMap<>();
        long ident = Binder.clearCallingIdentity();
        try {
            removed = removedApps(apps, (packageName, userid) -> {
                PackageManager pm = pms.get(userid);
                if (pm == null) {
                    pm = Util.createContextForUser(context, userid).getPackageManager();
                    pms.put(userid, pm);
                }
                return Util.getApplicationInfo(pm, packageName, KNOWN_PACKAGES).uid;
            });
            // No serial number is no such user, and another one than before a new user, which got the id of a removed one
            // after a restart, since serial numbers are not used again; a user which cannot be looked up keeps its settings
            UserManager um = context.getSystemService(UserManager.class);
            for (int user : users)
                try {
                    String serial = Long.toString(um.getSerialNumberForUser(Util.getUserHandle(user)));
                    if (isRemoved(serials.get(Integer.toString(user)), serial))
                        removedUsers.add(user);
                    else if (!serial.equals(serials.get(Integer.toString(user))))
                        newSerials.put(user, serial);
                } catch (Throwable ex) {
                    Log.w(TAG, "Kept settings user=" + user + ": " + ex);
                }
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
        if (removed.isEmpty() && removedUsers.isEmpty() && newSerials.isEmpty())
            return;

        // The database and the cache are changed together, see putHook
        synchronized (lock) {
            db.write(d -> {
                removeData(d, removed, removedUsers);
                for (Map.Entry<Integer, String> serial : newSerials.entrySet())
                    writeSetting(d, -1, CATEGORY_SERIAL, Integer.toString(serial.getKey()), serial.getValue());
                return null;
            });
            forgetUsers(removedUsers);
        }
    }

    // The serial numbers of the users with data, by user, in the settings of the service (user -1)
    private static final String CATEGORY_SERIAL = "serial";

    // Whether the data of a user is of a removed one: known is the serial number stored with the data, null when none was
    // yet, now the one of the user with its id, negative when there is no such user
    static boolean isRemoved(String known, String now) {
        return (now.startsWith("-") || (known != null && !known.equals(now)));
    }

    // What the service keeps in memory of removed users, under the lock, see removeData
    private static void forgetUsers(List<Integer> users) {
        Map<Integer, Set<String>> next = new HashMap<>(scopes);
        for (int user : users) {
            next.remove(user);
            unhooked.removeIf(key -> key.startsWith(user + ":"));
        }
        scopes = next;
    }

    // Like clearApp with its settings for each app (package name, uid) and like clearData for each user, see
    // removeRemovedApps and XProviderDataTest
    static void removeData(SQLiteDatabase d, List<String[]> apps, List<Integer> users) {
        for (String[] app : apps) {
            forgetDeveloper(d, app[0]);
            d.delete("`group`", WHERE_APP, app);
            Log.i(TAG, "Removed assignments of removed app pkg=" + app[0] + " uid=" + app[1] +
                    " rows=" + d.delete("assignment", WHERE_APP, app) +
                    " settings=" + d.delete("setting", WHERE_CATEGORY, new String[]{
                    Integer.toString(Util.getUserId(Integer.parseInt(app[1]))), app[0]}));
        }
        for (int user : users) {
            d.delete("setting", WHERE_SETTING, new String[]{"-1", CATEGORY_SERIAL, Integer.toString(user)});
            String[] range = getUidRange(user);
            d.delete("assignment", WHERE_USER, range);
            d.delete("`group`", WHERE_USER, range);
            Log.i(TAG, "Removed data of removed user=" + user +
                    " settings=" + d.delete("setting", WHERE_SETTINGS, new String[]{Integer.toString(user)}) +
                    " scope=" + d.delete("setting", WHERE_SETTING, new String[]{"-1", "scope", Integer.toString(user)}));
        }
    }

    // Also the apps removed with their data kept, like archived apps on Android 15, which keep their restrictions, see
    // ReceiverPackage.added. MATCH_UNINSTALLED_PACKAGES finds archived apps too, so MATCH_ARCHIVED_PACKAGES, which names
    // only those, adds nothing.
    static final long KNOWN_PACKAGES = PackageManager.MATCH_UNINSTALLED_PACKAGES;

    interface InstalledUid {
        int get(String packageName, int userid) throws Throwable;
    }

    // The apps (package name, uid) which are not known to the package manager, or with another uid now;
    // an app which cannot be looked up is kept, see XProviderTest
    static List<String[]> removedApps(List<String[]> apps, InstalledUid installed) {
        List<String[]> result = new ArrayList<>();
        for (String[] app : apps)
            try {
                int uid = Integer.parseInt(app[1]);
                if (installed.get(app[0], Util.getUserId(uid)) != uid)
                    result.add(app);
            } catch (PackageManager.NameNotFoundException ignored) {
                result.add(app);
            } catch (Throwable ex) {
                Log.w(TAG, "Kept assignments pkg=" + app[0] + " uid=" + app[1] + ": " + ex);
            }
        return result;
    }

    private interface Answer<T> {
        T run() throws Throwable;
    }

    // The answer to a call or a query, with the database loaded and disk access allowed; illegal arguments
    // and refused callers are thrown as they are, other errors are logged, see failed
    private static <T> T answer(Context context, Answer<T> answer) throws RemoteException {
        loadData(context);

        StrictMode.ThreadPolicy originalPolicy = StrictMode.getThreadPolicy();
        try {
            StrictMode.allowThreadDiskReads();
            StrictMode.allowThreadDiskWrites();
            return answer.run();
        } catch (IllegalArgumentException | SecurityException | RemoteException ex) {
            throw ex;
        } catch (Throwable ex) {
            throw failed(ex);
        } finally {
            StrictMode.setThreadPolicy(originalPolicy);
        }
    }

    // For which user a method acts, see forOwnUser
    enum Acts {
        USER, // The user of its arguments; the app of a secondary user acts for its own user, not for all users
        UID, // The user of the uid of its arguments
        OWNER, // The definitions are shared by all users and run in the apps of all users, so only the owner changes them
        CALLER // The user of the caller, which the method reads itself
    }

    private interface CallHandler {
        Bundle run(Context context, Bundle extras) throws Throwable;
    }

    private interface QueryHandler {
        Cursor run(Context context, String[] selection, boolean permitted) throws Throwable;
    }

    // What the service does for a method: whether apps with assignments may call it, for themselves only, which the method
    // checks, and for which user it acts, see call, query and forOwnUser. Anything else would let a hooked app read or
    // change the data of other apps, see XProviderTest.
    static final class Policy {
        final boolean app;
        final Acts acts;
        private final CallHandler call;
        private final QueryHandler query;

        private Policy(boolean app, Acts acts, CallHandler call, QueryHandler query) {
            this.app = app;
            this.acts = acts;
            this.call = call;
            this.query = query;
        }

        boolean isQuery() {
            return (query != null);
        }
    }

    // The one table of the methods: a method which is not in it is refused, for every caller. Methods ending in 2 return
    // parcels.
    static final Map<String, Policy> POLICIES = policies();

    private static Map<String, Policy> policies() {
        Map<String, Policy> methods = new HashMap<>();
        // Calls
        methods.put("putHook", new Policy(false, Acts.OWNER, XProvider::putHook, null));
        methods.put("assignHooks", new Policy(false, Acts.UID, XProvider::assignHooks, null));
        methods.put("assignRestricting", new Policy(false, Acts.CALLER, (c, e) -> assignRestricting(e), null));
        methods.put("reports", new Policy(true, Acts.CALLER, XProvider::reports, null));
        methods.put("getSetting", new Policy(false, Acts.USER, (c, e) -> getSetting(e), null));
        methods.put("putSetting", new Policy(false, Acts.USER, (c, e) -> putSetting(e), null));
        methods.put("putSettings", new Policy(false, Acts.USER, (c, e) -> putSettings(e), null));
        methods.put("putScope", new Policy(false, Acts.USER, (c, e) -> putScope(e), null));
        methods.put("initApp", new Policy(false, Acts.UID, (c, e) -> initApp(e), null));
        methods.put("clearApp", new Policy(false, Acts.UID, (c, e) -> clearApp(e), null));
        methods.put("clearData", new Policy(false, Acts.USER, (c, e) -> clearData(e), null));
        methods.put("notifyBackup", new Policy(false, Acts.CALLER, XProvider::notifyBackup, null));
        methods.put("forceStop", new Policy(false, Acts.UID, (c, e) -> {
            forceStop(c, e.getString("packageName"), Util.getUserId(e.getInt("uid")));
            return new Bundle();
        }, null));
        // Queries
        methods.put("getHooks2", new Policy(false, Acts.CALLER, null, (c, s, p) -> getHooks(s)));
        methods.put("getBuiltinIds", new Policy(false, Acts.CALLER, null, (c, s, p) -> getBuiltinIds()));
        methods.put("getApps2", new Policy(false, Acts.CALLER, null, (c, s, p) -> getApps(c, s)));
        methods.put("getAssignedHooks2", new Policy(true, Acts.UID, null, XProvider::getAssignedHooks));
        methods.put("getAssignments", new Policy(false, Acts.UID, null, XProvider::getAssignments));
        methods.put("getSettings", new Policy(true, Acts.UID, null, XProvider::getSettings));
        methods.put("getBootValues", new Policy(true, Acts.UID, null, XProvider::getBootValues));
        // The version of the module this code is of, for the engine of a started app, see Data.getServiceVersion
        methods.put("getServiceVersion", new Policy(true, Acts.CALLER, null, (c, s, p) -> getServiceVersion()));
        methods.put("getAllSettings", new Policy(false, Acts.CALLER, null, (c, s, p) -> getAllSettings()));
        methods.put("getLog", new Policy(false, Acts.CALLER, null, (c, s, p) -> getLog(s)));
        methods.put("getCrashes", new Policy(false, Acts.CALLER, null, (c, s, p) -> getCrashes(c, s)));
        return Collections.unmodifiableMap(methods);
    }

    // The policy of a call or a query: a method of the other kind and an unknown one are refused, a method which is not
    // for apps is refused for them, with the same error as an unknown one, so they cannot tell them apart
    static Policy policy(boolean query, String method, boolean permitted, int callingUid) {
        Policy policy = (method == null ? null : POLICIES.get(method));
        if (policy == null || policy.isQuery() != query || (!permitted && !policy.app)) {
            if (!permitted)
                throw new SecurityException("Permission error cuid=" + callingUid);
            throw new IllegalArgumentException("method unknown");
        }
        return policy;
    }

    // Permitted: the permission of the caller was checked already, see answers
    static Bundle call(Context context, String method, Bundle extras, boolean permitted)
            throws RemoteException, IllegalArgumentException {
        return answer(context, () -> {
            int callingUid = Binder.getCallingUid();
            Policy policy = policy(false, method, permitted, callingUid);
            // Each call has arguments, so the user check below is never skipped
            if (extras == null)
                throw new IllegalArgumentException("extras missing");
            if (!forOwnUser(callingUid, method, extras.getInt("user"), extras.getInt("uid"), extras.getBoolean("all")))
                throw new SecurityException("Other user cuid=" + callingUid);
            return policy.call.run(context, extras);
        });
    }

    // The app of a secondary user or a work profile acts for its own user only, else it could read, change and clear
    // the data of the owner, or put scripts into the apps of the owner; system server, like ReceiverPackage, acts for
    // any user, see XProviderTest. A method which is not in POLICIES is refused.
    static boolean forOwnUser(int callingUid, String method, int user, int uid, boolean all) {
        Policy policy = POLICIES.get(method);
        if (policy == null)
            return false;
        if (Util.getAppId(callingUid) == Process.SYSTEM_UID)
            return true;
        int own = Util.getUserId(callingUid);
        switch (policy.acts) {
            case USER:
                return (user == own && !all);
            case UID:
                return (Util.getUserId(uid) == own);
            case OWNER:
                return (own == 0);
            default:
                return true;
        }
    }

    // Methods ending in 2 return parcels; permitted: the permission of the caller was checked already, see answers
    static Cursor query(Context context, String method, String[] selection, boolean permitted) throws RemoteException {
        final int callingUid = Binder.getCallingUid();
        return answer(context, () -> {
            Policy policy = policy(true, method, permitted, callingUid);
            // The cursor of an app stays open in system server, with its rows and window, until the app closes it
            final int callingPid = Binder.getCallingPid();
            if (!permitted)
                openCursors.acquire(callingUid, callingPid);
            Cursor cursor;
            try {
                cursor = policy.query.run(context, selection, permitted);
            } catch (Throwable ex) {
                if (!permitted)
                    openCursors.release(callingUid, callingPid);
                throw ex;
            }
            if (cursor == null) {
                if (!permitted)
                    openCursors.release(callingUid, callingPid);
                return null;
            }
            cursor.moveToPosition(-1);
            return (permitted ? cursor : openCursors.track(callingUid, callingPid, cursor));
        });
    }

    // The cursors of apps which are open, by uid and process: all rows of a cursor which an app got are in system server,
    // with the 2 MB window of the transfer, until the app closes it or the observer it passed dies, which can be a binder
    // of another process than its own, so an app which never closes them would grow system server without limit; the engine
    // closes each query before the next, so a process has few at a time. A process with fewer than FREE_CURSORS is
    // answered also when the others of its app have too many, else they could make each process which starts run without
    // its hooks.
    static final int MAX_CURSORS = 16;
    static final int FREE_CURSORS = 2;
    private static final OpenCursors openCursors = new OpenCursors(MAX_CURSORS, FREE_CURSORS);

    static final class OpenCursors {
        private final int max;
        private final int free;
        private final Map<Integer, Map<Integer, Integer>> open = new HashMap<>();

        OpenCursors(int max, int free) {
            this.max = max;
            this.free = free;
        }

        // An error of the service, not a refusal, which the engine of a new process of the app would take for having no
        // assigned hooks, and not ask again
        synchronized void acquire(int uid, int pid) throws RemoteException {
            Map<Integer, Integer> processes = open.computeIfAbsent(uid, id -> new HashMap<>());
            int count = processes.getOrDefault(pid, 0);
            int all = 0;
            for (int each : processes.values())
                all += each;
            if (all >= max && count >= free)
                throw new RemoteException("Too many open cursors cuid=" + uid);
            processes.put(pid, count + 1);
        }

        synchronized void release(int uid, int pid) {
            Map<Integer, Integer> processes = open.get(uid);
            if (processes == null)
                return;
            processes.computeIfPresent(pid, (id, count) -> count <= 1 ? null : count - 1);
            if (processes.isEmpty())
                open.remove(uid);
        }

        // A cursor of which the close counts once, also when it is closed again
        Cursor track(int uid, int pid, Cursor cursor) {
            return new CursorWrapper(cursor) {
                private boolean closed = false;

                @Override
                public void close() {
                    boolean first;
                    synchronized (this) {
                        first = !closed;
                        closed = true;
                    }
                    if (first)
                        release(uid, pid);
                    super.close();
                }
            };
        }
    }

    // An error of the service is logged here; XCore logs its message and gives the caller no result, see XCore.serve
    private static RemoteException failed(Throwable ex) {
        Log.e(TAG, Log.getStackTraceString(ex));
        return new RemoteException(ex.getMessage());
    }

    // Hook definitions

    private static Bundle putHook(Context context, Bundle extras) throws Throwable {
        final String id = extras.getString("id");
        String definition = extras.getString("definition");
        if (id == null)
            throw new IllegalArgumentException("id missing");

        // Only custom definitions are stored, built-in definitions are part of the app (see Data.putCustom)
        final XHook hook = (definition == null ? null : XHook.fromJSON(definition));
        if (hook != null) {
            hook.validate();
            if (!id.equals(hook.getId()))
                throw new IllegalArgumentException("id mismatch");
            if (hook.isBuiltin())
                throw new IllegalArgumentException("builtin");
            hook.resolveClassName(context);
        }

        // The database and the cache are changed together, else concurrent calls could leave them different
        synchronized (lock) {
            // Only a custom definition can be deleted
            XHook current = (hook == null ? hooks.get(id) : null);
            if (current != null && current.isBuiltin())
                throw new IllegalArgumentException("builtin");

            // The database is written first, so a definition which could not be stored is not active either
            // A deleted definition which did not replace a built-in definition leaves no hook to assign:
            // its assignments would not be shown anymore, but still be backed up and count for answers
            final boolean orphan = (hook == null && !builtins.containsKey(id));
            db.write(d -> {
                if (hook == null) {
                    d.delete("hook", "id = ?", new String[]{id});
                    if (orphan) {
                        int rows = d.delete("assignment", "hook = ?", new String[]{id});
                        Log.i(TAG, "Deleted assignments hook=" + id + " rows=" + rows);
                    }
                } else {
                    ContentValues cv = new ContentValues();
                    cv.put("id", id);
                    cv.put("definition", hook.toJSON());
                    if (d.insertWithOnConflict("hook", null, cv, SQLiteDatabase.CONFLICT_REPLACE) < 0)
                        throw new Throwable("Error inserting hook");
                }
                return null;
            });

            // Cache hook
            Map<String, XHook> next = new HashMap<>(hooks);
            if (hook == null) {
                Log.i(TAG, "Deleting hook id=" + id);
                next.remove(id);
                // A deleted custom definition can have replaced a built-in definition
                if (builtins.containsKey(id)) {
                    Log.i(TAG, "Restoring builtin id=" + id);
                    // The class name is resolved already
                    next.put(id, builtins.get(id));
                }
            } else {
                Log.i(TAG, "Storing hook id=" + id);
                next.put(id, hook);
            }
            hooks = next;
        }

        return new Bundle();
    }

    // Selection: whether to include definitions which are not available (disabled, other collection or Android version),
    // whether to include the scripts, which most screens of the app do not need, and optionally of which definitions
    // only, see sendsScript
    private static Cursor getHooks(String[] selection) throws Throwable {
        if (selection == null || selection.length < 2 || selection.length > 3)
            throw new IllegalArgumentException("selection invalid");
        boolean all = Boolean.parseBoolean(selection[0]);
        boolean lua = Boolean.parseBoolean(selection[1]);
        String only = (selection.length == 3 ? selection[2] : null);
        List<String> collection = getCollection(Util.getUserId(Binder.getCallingUid()));

        List<XHook> hv = new ArrayList<>();
        for (XHook hook : hooks.values())
            if (all || hook.isAvailable(null, collection))
                hv.add(hook);
        Collections.sort(hv, (h1, h2) -> h1.getId().compareTo(h2.getId()));

        MatrixCursor result = new MatrixCursor(new String[]{"blob"});
        for (XHook hook : hv)
            result.addRow(new Object[]{hook.marshall(sendsScript(hook, lua, only))});
        return result;
    }

    // The scripts of the custom definitions, for backups and exports
    static final String SCRIPTS_CUSTOM = "custom";

    // Many definitions share a script, which all definitions with their scripts would send hundreds of times, so the
    // scripts are sent of the custom definitions only (SCRIPTS_CUSTOM) or of one definition (its id), like for the editor
    static boolean sendsScript(XHook hook, boolean lua, String only) {
        if (!lua || only == null)
            return lua;
        return (SCRIPTS_CUSTOM.equals(only) ? !hook.isBuiltin() : only.equals(hook.getId()));
    }

    private static Cursor getServiceVersion() {
        MatrixCursor result = new MatrixCursor(new String[]{"version"});
        result.addRow(new Object[]{BuildConfig.VERSION_CODE});
        return result;
    }

    // Ids of the built-in definitions, which custom definitions can replace, of the module version which runs
    private static Cursor getBuiltinIds() {
        MatrixCursor result = new MatrixCursor(new String[]{"id"});
        for (String id : builtins.keySet())
            result.addRow(new Object[]{id});
        return result;
    }

    // The definitions are kept only when all built-in ones could be loaded, so a failure is retried on the next call;
    // a custom definition which cannot be loaded is left out until the next boot
    private static void loadHooks(Context context) throws Throwable {
        final Map<String, XHook> hooks = new HashMap<>();
        final Map<String, XHook> builtins = new HashMap<>();

        // Built-in definitions, of the app also when it is removed for the owner but kept for a profile;
        // looking up any user needs the permission of system server instead of the one of a hooked app calling
        PackageManager pm = context.getPackageManager();
        ApplicationInfo ai;
        long ident = Binder.clearCallingIdentity();
        try {
            ai = Util.getApplicationInfo(pm, BuildConfig.APPLICATION_ID, ReceiverPackage.MATCH_ANY_USER);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
        // Thousands of definitions name a few hundred classes, each looked up once
        final Map<String, String> resolved = new HashMap<>();
        for (XHook builtin : XHook.readHooks(ai.publicSourceDir)) {
            builtin.resolveClassName(context, resolved);
            builtins.put(builtin.getId(), builtin);
            hooks.put(builtin.getId(), builtin);
        }

        // Custom definitions; an invalid one should not disable all others
        final Map<Integer, Set<String>> scopes = new HashMap<>();
        final Set<Integer> uids = (assigned == null ? ConcurrentHashMap.newKeySet() : assigned);
        db.read(d -> {
            scopes.putAll(readScopes(d));
            try (Cursor cursor = d.query(true, "assignment", new String[]{"uid"}, null, null, null, null, null, null)) {
                while (cursor.moveToNext())
                    uids.add(cursor.getInt(0));
            }
            try (Cursor cursor = d.query("hook", new String[]{"id", "definition"}, null, null, null, null, null)) {
                while (cursor.moveToNext())
                    try {
                        XHook hook = XHook.fromJSON(cursor.getString(1));
                        hook.validate();
                        hook.resolveClassName(context, resolved);
                        hooks.put(hook.getId(), hook);
                    } catch (Throwable ex) {
                        Log.e(TAG, "Invalid definition id=" + cursor.getString(0) + ": " + ex);
                    }
            }
            return null;
        });

        Log.i(TAG, "Loaded hook definitions hooks=" + hooks.size() + " builtins=" + builtins.size());
        XProvider.builtins = builtins;
        XProvider.scopes = scopes;
        XProvider.hooks = hooks;
        XProvider.assigned = uids;
    }

    // The scopes the managers told, in the settings of the service (user -1, like the kept secret, so no app reads them,
    // no backup has them and clearing the data keeps them), by the user they are of
    private static Map<Integer, Set<String>> readScopes(SQLiteDatabase d) {
        Map<Integer, Set<String>> result = new HashMap<>();
        try (Cursor cursor = d.query("setting", new String[]{"name", "value"}, "user = -1 AND category = 'scope'",
                null, null, null, null)) {
            while (cursor.moveToNext())
                try {
                    result.put(Integer.parseInt(cursor.getString(0)),
                            cursor.isNull(1) ? new HashSet<>() : new HashSet<>(Util.split(cursor.getString(1))));
                } catch (NumberFormatException ex) {
                    Log.w(TAG, "Scope of " + cursor.getString(0) + " ignored");
                }
        }
        return result;
    }

    // The scope in the framework of the user of the caller, which its manager reads from the framework, see Scope: the packages,
    // also none, and system for system server. Told when the framework connects to the manager, after each change it
    // makes and when a screen reads a changed scope, so the service can leave out the apps which are not in it, see
    // answers; a manager of another user cannot tell it.
    private static Bundle putScope(Bundle extras) throws Throwable {
        final int userid = extras.getInt("user");
        List<String> packages = extras.getStringArrayList("scope");
        if (packages == null)
            throw new IllegalArgumentException("scope missing");
        final Set<String> scope = new TreeSet<>();
        for (String packageName : packages)
            if (packageName != null && !packageName.trim().isEmpty() && !packageName.contains(","))
                scope.add(packageName.trim());
        Log.i(TAG, "Put scope " + userid + " packages=" + scope.size());

        // The database and the cache are changed together, see putHook
        synchronized (lock) {
            storeScope(userid, scope);
        }
        Bundle result = new Bundle();
        result.putString("key", getScopeKey(userid));
        return result;
    }

    // Under the lock; the manager tells the scope each time it starts, mostly the one the service has
    private static void storeScope(int userid, Set<String> scope) throws Throwable {
        if (scope.equals(scopes.get(userid)))
            return;
        db.write(d -> {
            writeSetting(d, -1, "scope", Integer.toString(userid), String.join(",", scope));
            return null;
        });
        Map<Integer, Set<String>> next = new HashMap<>(scopes);
        next.put(userid, scope);
        scopes = next;
    }

    // What tells that the framework loads the module into an app: the manager of each user leaves the key of its user with
    // the framework, which gives it to the processes of the scope only, see Scope and ModernBackend.getScopeKey. It is of
    // the user, not of the app, so an app of the scope can pass it on, or keep it when it leaves the scope; an app with
    // assignments which has it so is answered about itself only.
    private static String getScopeKey(int userid) throws Throwable {
        return FakeIds.derive(getKeptSecret(), userid, "scope", FakeIds.SCOPE_KEY);
    }

    // Adds an app with assignments, which was refused, see answers, to the scope of its user when it knows the key: the user
    // added it in the framework while Doppel was closed, and without its hooks it would run with the real values without a
    // sign of it until the manager tells the scope again. Whether it was added; any other caller stays refused.
    static boolean joinScope(Context context, String key) throws RemoteException {
        StrictMode.ThreadPolicy originalPolicy = StrictMode.getThreadPolicy();
        try {
            StrictMode.allowThreadDiskReads();
            StrictMode.allowThreadDiskWrites();
            int cuid = Binder.getCallingUid();
            int userid = Util.getUserId(cuid);
            if (!mayAnswer(cuid))
                return false;
            String[] packages = getPackagesForUid(context, cuid);
            if (packages == null || packages.length == 0 || !isKey(getScopeKey(userid), key) || !hasAssignments(cuid, packages))
                return false;
            synchronized (lock) {
                Set<String> scope = new TreeSet<>(scopes.getOrDefault(userid, Collections.emptySet()));
                if (scope.addAll(Arrays.asList(packages)))
                    storeScope(userid, scope);
            }
            Log.i(TAG, "Joined scope uid=" + cuid);
            return true;
        } catch (Throwable ex) {
            throw failed(ex);
        } finally {
            StrictMode.setThreadPolicy(originalPolicy);
        }
    }

    // In a time which does not tell how much of the key is right
    static boolean isKey(String expected, String key) {
        return (key != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8)));
    }

    // Built-in hooks added by an update are assigned to the apps which restrict their group,
    // like the screens of the app assign all hooks of a group
    // The hooks which can be assigned are tracked (see enabledBuiltins), so a hook enabled by an update, or for the
    // Android version of an upgrade, is assigned too.
    // Hooks in the marker are not assigned again, so a hook switched off for an app stays off (unless a version in
    // between disabled the hook, which takes it out of the marker).
    // Without the marker, like at the first start, the current hooks are known.
    private static void assignNewBuiltins() throws Throwable {
        final Map<String, XHook> all = hooks;
        List<String> enabled = enabledBuiltins(builtins.values());
        String current = db.lookup(d -> readSetting(d, -1, "service", "builtins_enabled"));
        Set<String> known = knownBuiltins(enabled, current);

        List<String> added = new ArrayList<>();
        for (String id : enabled)
            if (!known.contains(id))
                added.add(id);

        if (!added.isEmpty()) {
            // A custom definition can replace the built-in definition
            int[] counts = assignToRestricting(db, all, loaded(all, added), null, false, false);
            Log.i(TAG, "New built-in hooks=" + added.size() + " assigned=" + counts[0] + " apps=" + counts[1]);
        }

        // Last, so a start which was interrupted goes on with the apps which are left
        if (current == null || !new HashSet<>(enabled).equals(known))
            db.write(d -> {
                writeSetting(d, -1, "service", "builtins_enabled", TextUtils.join(",", enabled));
                return null;
            });
    }

    // The built-in hooks which can be assigned: enabled and for this Android version. A hook of a newer Android version
    // stays out of the marker, so after an upgrade of Android it is new and goes to the apps which restrict its group.
    static List<String> enabledBuiltins(Collection<XHook> builtins) {
        List<String> enabled = new ArrayList<>();
        for (XHook hook : builtins)
            if (hook.isEnabled() && hook.isForThisSdk())
                enabled.add(hook.getId());
        return enabled;
    }

    // The hooks the marker knows, under the names of now, like a restore does, so a renamed definition is not new;
    // without a marker, like at the first start, the enabled hooks
    static Set<String> knownBuiltins(List<String> enabled, String marker) {
        Set<String> known = new HashSet<>();
        if (marker == null)
            known.addAll(enabled);
        else
            for (String id : Util.split(marker))
                known.add(Backup.renamed(id));
        return known;
    }

    // Built-in hooks moved to another group or leaving out fewer packages (see XDatabase.MOVED) are assigned once to
    // the apps which restrict the group they are in, else a fully restricted group would show as partially restricted
    // after the update, and the hook would not restrict the apps it left out before; one leaving out fewer packages
    // only to the apps it left out before, see XDatabase.movedFor.
    private static void assignMovedBuiltins() throws Throwable {
        final Map<String, XHook> all = hooks;
        String marker = db.lookup(d -> readSetting(d, -1, "service", "builtins_moved"));
        Set<String> done = new HashSet<>();
        if (marker != null)
            done.addAll(Util.split(marker));

        List<String> ids = XDatabase.movedIds();
        if (done.containsAll(ids))
            return;

        // A custom definition can replace the built-in definition, then its group counts
        List<String> pending = new ArrayList<>(ids);
        pending.removeAll(done);
        List<XHook> targets = loaded(all, pending);
        if (!targets.isEmpty()) {
            int[] counts = assignToRestricting(db, all, targets, null, false, true);
            Log.i(TAG, "Moved built-in hooks=" + targets.size() + " assigned=" + counts[0] + " apps=" + counts[1]);
        }
        db.write(d -> {
            writeSetting(d, -1, "service", "builtins_moved", TextUtils.join(",", ids));
            return null;
        });
    }

    // Assigns hooks to the apps which restrict a hook of the same group, of all users or of one user,
    // optionally also when the collection of a hook is not enabled (yet), of moved hooks only to the apps they go to
    // (see XDatabase.movedFor). Existing assignments are kept, replacing one would reset its usage data. Returns the
    // number of assignments and apps.
    // Which groups an app restricts is told without the moved hooks: an app restricting a moved hook in its former
    // group does not restrict the group it moved to.
    // An update can add over a thousand hooks to each app, on the main thread of system server during the boot, which its
    // Watchdog ends after a minute: each app has a transaction of its own, so the next start does not begin again, and only
    // the rows of one app are in memory.
    static int[] assignToRestricting(XDatabase db, Map<String, XHook> hooks, List<XHook> targets,
                                     Integer user, boolean anyCollection, boolean moved) throws Throwable {
        Map<String, XHook> others = new HashMap<>(hooks);
        others.keySet().removeAll(XDatabase.movedIds());
        Map<Integer, List<String>> collections = new HashMap<>();
        int assignments = 0;
        int apps = 0;
        for (String[] app : db.read(d -> getAssignedApps(d, user == null ? null : getUidRange(user)))) {
            int count = db.write(d -> {
                List<String[]> rows = new ArrayList<>();
                try (Cursor cursor = d.query("assignment", new String[]{"hook"}, WHERE_APP, app, null, null, null)) {
                    while (cursor.moveToNext())
                        rows.add(new String[]{app[0], app[1], cursor.getString(0)});
                }
                List<String[]> added = completing(rows, others, targets,
                        userid -> collections.computeIfAbsent(userid, id -> readCollection(d, id)), anyCollection, moved);
                List<String> ids = new ArrayList<>();
                for (String[] row : added)
                    ids.add(row[2]);
                // Completing a restricted group does not make the app restricted recently
                insertAssignments(d, app[0], Integer.parseInt(app[1]), ids, -1);
                return ids.size();
            });
            if (count > 0) {
                Log.i(TAG, app[0] + ":" + app[1] + " added=" + count + " (restricted groups)");
                assignments += count;
                apps++;
            }
        }
        return new int[]{assignments, apps};
    }

    // The assignments which complete the groups apps restrict, as rows of the assignment table (package, uid, hook):
    // each target to each app which has a hook of its group but not the target, when it is available for the app with
    // the collection of its user, and for moved targets when it goes to the app (see XDatabase.movedFor); an app
    // restricts the groups of its hooks found in the map only
    static List<String[]> completing(List<String[]> rows, Map<String, XHook> hooks, List<XHook> targets,
                                     Function<Integer, List<String>> collectionOf, boolean anyCollection, boolean moved) {
        // Groups restricted per app
        Map<String, Set<String>> restricted = new HashMap<>();
        Set<String> assigned = new HashSet<>();
        for (String[] row : rows) {
            String key = row[1] + ":" + row[0];
            assigned.add(key + "/" + row[2]);
            XHook hook = hooks.get(row[2]);
            if (hook != null)
                restricted.computeIfAbsent(key, k -> new HashSet<>()).add(hook.getGroup());
        }

        List<String[]> added = new ArrayList<>();
        for (Map.Entry<String, Set<String>> entry : restricted.entrySet()) {
            String uid = entry.getKey().substring(0, entry.getKey().indexOf(':'));
            String packageName = entry.getKey().substring(entry.getKey().indexOf(':') + 1);
            List<String> collection = collectionOf.apply(Util.getUserId(Integer.parseInt(uid)));
            for (XHook hook : targets) {
                List<String> enabled = collection;
                if (anyCollection && !enabled.contains(hook.getCollection())) {
                    enabled = new ArrayList<>(enabled);
                    enabled.add(hook.getCollection());
                }
                if (!assigned.contains(entry.getKey() + "/" + hook.getId()) &&
                        entry.getValue().contains(hook.getGroup()) &&
                        hook.isAvailable(packageName, enabled) &&
                        (!moved || XDatabase.movedFor(hook.getId(), packageName)))
                    added.add(new String[]{packageName, uid, hook.getId()});
            }
        }
        return added;
    }

    // Hooks installed by the user are assigned to the apps of the user which restrict their group
    private static Bundle assignRestricting(Bundle extras) throws Throwable {
        final List<String> hookids = extras.getStringArrayList("hooks");
        if (hookids == null)
            throw new IllegalArgumentException("hooks missing");
        final int userid = Util.getUserId(Binder.getCallingUid());
        final Map<String, XHook> all = hooks;
        final List<XHook> targets = loaded(all, hookids);
        int[] counts = assignToRestricting(db, all, targets, userid, true, false);
        Log.i(TAG, "Assigned hooks=" + hookids + " assignments=" + counts[0] + " apps=" + counts[1]);

        Bundle result = new Bundle();
        result.putInt("apps", counts[1]);
        return result;
    }

    // The loaded definitions of the ids, of which a custom one can have replaced the built-in one
    private static List<XHook> loaded(Map<String, XHook> all, Collection<String> ids) {
        List<XHook> result = new ArrayList<>();
        for (String id : ids)
            if (all.containsKey(id))
                result.add(all.get(id));
        return result;
    }

    private static List<String> readCollection(SQLiteDatabase d, int userid) {
        return Util.parseCollection(readSetting(d, userid, Data.GLOBAL, Data.COLLECTION));
    }

    // Apps and restrictions

    // Installed apps of the user of the caller, optionally one package only
    private static Cursor getApps(Context context, String[] selection) throws Throwable {
        final String only = (selection != null && selection.length == 1 ? selection[0] : null);
        final Map<String, XApp> apps = new HashMap<>();

        int cuid = Binder.getCallingUid();
        final int userid = Util.getUserId(cuid);

        // Access package manager as system user
        long ident = Binder.clearCallingIdentity();
        try {
            // System server ("android") is shared by all users and uses the restrictions of the owner,
            // see XCore.hookAndroid, so other users cannot restrict it
            PackageManager pm = Util.createContextForUser(context, userid).getPackageManager();
            // One app (like its screen) is looked up, not found among all installed packages
            List<PackageInfo> packages;
            if (only == null)
                packages = Util.getInstalledPackages(pm, 0);
            else
                try {
                    packages = Collections.singletonList(Util.getPackageInfo(pm, only, 0));
                } catch (PackageManager.NameNotFoundException ignored) {
                    packages = Collections.emptyList();
                }
            for (PackageInfo pi : packages)
                if (pi.applicationInfo != null &&
                        !BuildConfig.APPLICATION_ID.equals(pi.packageName) &&
                        !(userid != 0 && "android".equals(pi.packageName)))
                    try {
                        ApplicationInfo ai = pi.applicationInfo;
                        if (inSystemServerOnly(pm, ai))
                            continue;
                        XApp app = new XApp();
                        app.uid = ai.uid;
                        app.packageName = ai.packageName;
                        app.icon = ai.icon;
                        // A label with styling is not a String
                        app.label = pm.getApplicationLabel(ai).toString();
                        app.persistent = XApp.isPersistent(ai.flags, ai.packageName);
                        app.system = XApp.isSystem(ai.flags);
                        // The user's setting follows
                        app.forceStop = XApp.stopsAutomatically(ai.flags, ai.packageName, null);
                        app.installed = pi.firstInstallTime;
                        app.assignments = new ArrayList<>();
                        apps.put(app.packageName, app);
                    } catch (Throwable ex) {
                        Log.e(TAG, Log.getStackTraceString(ex));
                    }
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
        Log.i(TAG, "Installed apps=" + apps.size() + " cuid=" + cuid);

        final List<String> collection = getCollection(userid);
        final Map<String, XHook> all = hooks;
        db.read(d -> {
            // Force stop settings
            try (Cursor cursor = d.query("setting", new String[]{"category", "value"},
                    "user = ? AND name = ?", new String[]{Integer.toString(userid), Data.FORCE_STOP},
                    null, null, null)) {
                while (cursor.moveToNext()) {
                    XApp app = apps.get(cursor.getString(0));
                    if (app != null)
                        app.forceStop = Boolean.parseBoolean(cursor.getString(1));
                }
            }

            // Assigned hooks, in a query per app, which the index finds: the rows of all apps in one would not fit the
            // window of the cursor, and Android steps from the first row again to fill each further window
            for (XApp app : apps.values())
                try (Cursor cursor = d.query("assignment",
                        new String[]{"hook", "installed", "used", "restricted", "exception", "assigned"},
                        WHERE_APP, new String[]{app.packageName, Integer.toString(app.uid)}, null, null, null)) {
                    int errors = MAX_ERRORS;
                    while (cursor.moveToNext()) {
                        String hookid = cursor.getString(0);
                        XHook hook = all.get(hookid);
                        if (hook != null && hook.isAvailable(app.packageName, collection)) {
                            XAssignment assignment = new XAssignment(hook);
                            assignment.installed = cursor.getLong(1);
                            assignment.used = cursor.getLong(2);
                            assignment.restricted = (cursor.getInt(3) == 1);
                            assignment.exception = limitError(cursor.getString(4), errors);
                            if (assignment.exception != null)
                                errors = Math.max(0, errors - assignment.exception.length());
                            assignment.assigned = (cursor.isNull(5) ? -1 : cursor.getLong(5));
                            app.assignments.add(assignment);
                        } else if (hook == null && BuildConfig.DEBUG)
                            Log.w(TAG, "Hook " + hookid + " not found (assignment)");
                    }
                }
            return null;
        });

        MatrixCursor result = new MatrixCursor(new String[]{"blob"});
        for (XApp app : apps.values())
            result.newRow().add(app.marshall());
        return result;
    }

    // Packages like Fused Location and Settings Storage run in system server only, where the hooks of "android" are
    // installed (see XCore.hookAndroid), so their own restrictions would never be installed: a component of the
    // process "system" of the system uid runs in system server, also for other users (see
    // ActivityManagerService.isSingleton), so the list leaves them out. Any app can name its process "system",
    // which is then a process of its own, and Telecom has components in a process of its own, which its
    // restrictions apply to. shortcut: Telecom's screen offers all groups, though its code in system server is
    // restricted by the ones of "android" only, upgrade when users restrict Telecom for what system server does.
    // shortcut: the stored restrictions of a package left out stay in the database unseen and go into backups,
    // which a restore skips (see Backup.restore), upgrade to removing them at boot like removedApps when they matter.
    static boolean inSystemServerOnly(PackageManager pm, ApplicationInfo ai) throws PackageManager.NameNotFoundException {
        // The components are looked up for the few in the process "system" only
        return inSystemServerOnly(ai.packageName, ai.uid, Collections.singletonList(ai.processName)) &&
                inSystemServerOnly(ai.packageName, ai.uid, getProcesses(pm, ai.packageName));
    }

    static boolean inSystemServerOnly(String packageName, int uid, List<String> processes) {
        if ("android".equals(packageName) || Util.getAppId(uid) != Process.SYSTEM_UID)
            return false;
        for (String process : processes)
            if (!"system".equals(process))
                return false;
        return true;
    }

    // The process of a package and of all its components, also disabled ones and the ones of a locked user
    private static List<String> getProcesses(PackageManager pm, String packageName) throws PackageManager.NameNotFoundException {
        return getProcesses(Util.getPackageInfo(pm, packageName,
                PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES |
                        PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS |
                        PackageManager.MATCH_DISABLED_COMPONENTS |
                        PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE));
    }

    // A kind of component a package has none of is null
    static List<String> getProcesses(PackageInfo pi) {
        List<String> processes = new ArrayList<>();
        processes.add(pi.applicationInfo.processName);
        for (ComponentInfo[] components : new ComponentInfo[][]{pi.activities, pi.services, pi.receivers, pi.providers})
            if (components != null)
                for (ComponentInfo component : components)
                    processes.add(component.processName);
        return processes;
    }

    // All apps of a user are sent in rows of a CursorWindow of 2 MB (config_cursorWindowSize), each app in one row which
    // must fit, as a parcel, which holds its strings in UTF-16. A hooked app can store an error of MAX_EXCEPTION chars in
    // each of its over 2000 assignments, see Report, so the errors of an app are cut, still as errors, which the log lists
    // by their first line, while they are read, so system server does not hold all of them.
    // shortcut: an error which no longer fits in MAX_ERRORS chars per app is sent as its first line, in the order of the
    // query, which sets none; upgrade to loading one assignment's full error on demand when users need full traces of
    // many failing hooks.
    static final int MAX_ERRORS = 96 * 1024;
    static final int MAX_ERROR_LINE = 100;

    // left: how many chars of errors the app still has
    static String limitError(String error, int left) {
        return (error == null || error.length() <= left ? error : limit(error.trim().split("\n", 2)[0], MAX_ERROR_LINE));
    }

    private static Bundle assignHooks(Context context, Bundle extras) throws Throwable {
        final List<String> hookids = extras.getStringArrayList("hooks");
        final String packageName = extras.getString("packageName");
        if (hookids == null || packageName == null)
            throw new IllegalArgumentException("hooks or package missing");
        final int uid = extras.getInt("uid");
        final boolean delete = extras.getBoolean("delete");
        boolean kill = extras.getBoolean("kill");
        // Restoring a backup does not make apps restricted recently
        final boolean restore = extras.getBoolean("restore");
        final long now = (restore ? -1 : System.currentTimeMillis());

        // Like a restored backup of another user, see getApps
        if (!delete && "android".equals(packageName) && Util.getUserId(uid) != 0) {
            Log.w(TAG, packageName + ":" + uid + " not assigned, system server uses the restrictions of the owner");
            return new Bundle();
        }

        final Map<String, XHook> all = hooks;
        int changed = db.write(d -> {
            int rows = 0;
            Set<String> existing = new HashSet<>();
            Set<String> stored = new HashSet<>();
            // Assigning a hook again would reset its usage data and stop the app for nothing,
            // like adding a group to all apps from a list which is not up to date
            if (!delete)
                try (Cursor cursor = d.query("assignment", new String[]{"hook"}, WHERE_APP,
                        new String[]{packageName, Integer.toString(uid)}, null, null, null)) {
                    while (cursor.moveToNext())
                        existing.add(cursor.getString(0));
                }
            if (restore) {
                try (Cursor cursor = d.query("hook", new String[]{"id"}, null, null, null, null, null)) {
                    while (cursor.moveToNext())
                        stored.add(cursor.getString(0));
                }
            }

            List<String> groups = new ArrayList<>();
            List<String> added = new ArrayList<>();
            for (String hookid : hookids) {
                if (existing.contains(hookid))
                    continue;

                // A backup can have definitions which this device does not have, like removed built-in ones,
                // which would be dead rows, see removeObsoleteAssignments
                if (restore && !all.containsKey(hookid) && !stored.contains(hookid)) {
                    Log.i(TAG, packageName + ":" + uid + "/" + hookid + " not restored, unknown hook");
                    continue;
                }

                XHook hook = all.get(hookid);
                if (hook != null && !groups.contains(hook.getGroup()))
                    groups.add(hook.getGroup());

                if (BuildConfig.DEBUG)
                    Log.d(TAG, packageName + ":" + uid + "/" + hookid + (delete ? " deleted" : " added"));
                if (delete)
                    rows += d.delete("assignment", WHERE_ASSIGNMENT,
                            new String[]{packageName, Integer.toString(uid), hookid});
                else {
                    added.add(hookid);
                    rows++;
                }
            }
            insertAssignments(d, packageName, uid, added, now);
            if (delete)
                rows += deleteHidden(d, packageName, uid, groups, all);

            // Notify about usage again
            if (!delete)
                for (String group : groups)
                    d.delete("`group`", WHERE_GROUP, new String[]{packageName, Integer.toString(uid), group});
            return rows;
        });

        // One line, since a line per hook of all groups would push everything else out of the system log
        Log.i(TAG, packageName + ":" + uid + (delete ? " deleted=" : " added=") + changed + " hooks=" + hookids.size());

        // An app of which nothing changed, like at a second restore of a backup, keeps running
        if (kill && changed > 0)
            forceStop(context, packageName, Util.getUserId(uid));

        Bundle result = new Bundle();
        result.putInt("changed", changed);
        return result;
    }

    // The assignments of groups of which the app has no available hook anymore, like of hooks of another Android version or
    // of a collection which is switched off: no screen shows them, but they count as restricting the group, so the next
    // update would assign its new hooks of a group the user switched off, see completing
    static int deleteHidden(SQLiteDatabase d, String packageName, int uid, Collection<String> groups, Map<String, XHook> all) {
        List<String> collection = readCollection(d, Util.getUserId(uid));
        Set<String> shown = new HashSet<>();
        Map<String, String> hidden = new HashMap<>();
        try (Cursor cursor = d.query("assignment", new String[]{"hook"}, WHERE_APP,
                new String[]{packageName, Integer.toString(uid)}, null, null, null)) {
            while (cursor.moveToNext()) {
                XHook hook = all.get(cursor.getString(0));
                if (hook != null && groups.contains(hook.getGroup()))
                    if (hook.isAvailable(packageName, collection))
                        shown.add(hook.getGroup());
                    else
                        hidden.put(cursor.getString(0), hook.getGroup());
            }
        }
        int rows = 0;
        for (Map.Entry<String, String> entry : hidden.entrySet())
            if (!shown.contains(entry.getValue()))
                rows += d.delete("assignment", WHERE_ASSIGNMENT, new String[]{packageName, Integer.toString(uid), entry.getKey()});
        return rows;
    }

    // Assigned: the time of a restriction by the user or of a new app, -1 for an automatic addition
    // Assignments of an app as if they were never used, up to 200 with a statement, SQLite takes 999 values: an update can add
    // over a thousand hooks to each of hundreds of apps while the device starts, and a statement for each takes much longer
    private static void insertAssignments(SQLiteDatabase d, String packageName, int uid, List<String> hookids, long assigned) {
        if (hookids.isEmpty())
            return;

        // Before they are written, so the app is not refused once they are, see mayAnswer
        Set<Integer> known = XProvider.assigned;
        if (known != null)
            known.add(uid);

        for (int from = 0; from < hookids.size(); from += 200) {
            StringBuilder rows = new StringBuilder();
            List<Object> values = new ArrayList<>(Arrays.asList(packageName, uid, assigned));
            for (String hookid : hookids.subList(from, Math.min(from + 200, hookids.size()))) {
                values.add(hookid);
                rows.append(rows.length() == 0 ? "" : ", ").append("(?1, ?2, ?").append(values.size()).append(", ?3, -1, -1, 0)");
            }
            d.execSQL("INSERT OR REPLACE INTO assignment (package, uid, hook, assigned, installed, used, restricted) VALUES " + rows,
                    values.toArray());
        }
    }

    // The flags of the bytecode of a script, see XCore.Script
    static final int SCRIPT_DEFINES = 1;
    static final int SCRIPT_HOOKS = 2;

    // The built-in scripts compiled once while the service runs, by their text, which is of the module it started with;
    // empty when one does not compile
    private static final Map<String, Optional<XCore.Script>> compiled = new ConcurrentHashMap<>();

    private static XCore.Script compiled(String text) {
        return compiled.computeIfAbsent(text, t -> Optional.ofNullable(XCore.Script.compiled(t))).orElse(null);
    }

    // Compiles the built-in scripts once the service has loaded them, on a thread of system server, so the first start of
    // an app after a boot does not wait for the scripts of all its hooks; a call meanwhile compiles what it needs itself
    static void compileBuiltins() {
        Map<String, XHook> all = hooks;
        if (all == null)
            return;
        long start = SystemClock.elapsedRealtime();
        int count = 0;
        for (XHook hook : all.values())
            if (hook.isBuiltin() && hook.getLuaScript() != null && !compiled.containsKey(hook.getLuaScript())) {
                compiled(hook.getLuaScript());
                count++;
            }
        Log.i(TAG, "Compiled scripts=" + count + " ms=" + (SystemClock.elapsedRealtime() - start));
    }

    private static Cursor getAssignedHooks(Context context, String[] selection, boolean permitted) throws Throwable {
        int uid = ownUid(context, "getAssignedHooks2", selection, permitted);
        final String packageName = selection[0];

        final List<String> collection = getCollection(Util.getUserId(uid));
        final Map<String, XHook> all = hooks;
        // Many hooks share a script, like the dozens of hooks of settings, so each script is sent once only,
        // with the first hook which has it; each row tells the number of its script, see Data.getAssignedHooks.
        // A built-in script goes as bytecode with its flags, the script of a user, which is not compiled in system
        // server, and one which does not compile, as text.
        final MatrixCursor result = new MatrixCursor(new String[]{"blob", "lua", "script", "code", "flags"});
        final Map<String, Integer> scripts = new HashMap<>();
        db.lookup(d -> {
            try (Cursor cursor = d.query("assignment", new String[]{"hook"},
                    WHERE_APP, new String[]{packageName, Integer.toString(uid)},
                    null, null, "hook")) {
                while (cursor.moveToNext()) {
                    String hookid = cursor.getString(0);
                    XHook hook = all.get(hookid);
                    if (hook == null) {
                        if (BuildConfig.DEBUG)
                            Log.w(TAG, "Hook " + hookid + " not found");
                    } else if (hook.isAvailable(packageName, collection)) {
                        Integer script = scripts.get(hook.getLuaScript());
                        boolean first = (script == null);
                        if (first) {
                            script = scripts.size();
                            scripts.put(hook.getLuaScript(), script);
                        }
                        XCore.Script code = (first && hook.isBuiltin() ? compiled(hook.getLuaScript()) : null);
                        result.addRow(new Object[]{hook.marshall(false),
                                first && code == null ? hook.getLuaScript() : null, script,
                                code == null ? null : code.code,
                                code == null ? 0 : code.flags()});
                    }
                }
            }
            return null;
        });
        return result;
    }

    // Usage and errors reported by the hooks of an app, collected for a second, in one transaction, see XCore.flush;
    // all are refused when one is not of the caller or invalid
    private static Bundle reports(Context context, Bundle extras) throws Throwable {
        List<Bundle> list = reportList(extras);
        if (list == null)
            throw new IllegalArgumentException("reports missing");
        // As many as the engine sends at a time: a restricted app sending more would hold the lock of the database,
        // which the reports of the other apps and the screens of the app wait for
        if (list.size() > XCore.REPORTS_PER_CALL)
            throw new IllegalArgumentException("too many reports");
        final int callingUid = Binder.getCallingUid();
        // More than hooks use are dropped before they are checked and stored, answered like a refused call: none; not those of
        // the system uid, which system server and apps like Settings have
        if (Util.getAppId(callingUid) != Process.SYSTEM_UID &&
                !allowsReports(reporters, callingUid, list.size(), SystemClock.elapsedRealtime())) {
            Log.w(TAG, "Too many reports uid=" + callingUid);
            return null;
        }
        final List<Report> reports = Report.all(list, callingUid, hooks);

        db.write(d -> {
            for (Report report : reports)
                report.write(d);
            return null;
        });

        // Stored already, so a failed notification does not keep the others
        for (Report report : reports)
            try {
                report.notifyUser(context);
            } catch (Throwable ex) {
                Log.e(TAG, Log.getStackTraceString(ex));
            }
        // No answer, like the settings provider gives any app for this method, see XCore.serve and Data.reports
        return null;
    }

    // The reports of a call, a list of Bundles; any app with assignments can call, so a list of something else, which
    // reading it whole finds, is an invalid call like the others, not an error of the service with its trace in the log.
    // The typed getter checks the class of each item and answers none for such a list from the binder, which is refused as
    // missing; it is used from Android 14 only, like BundleCompat of androidx does, which finds the one of Android 13
    // unreliable. Before, the check of each item below refuses such a list, as an invalid report.
    @SuppressWarnings("deprecation") // getParcelableArrayList: the getter used before Android 14
    static List<Bundle> reportList(Bundle extras) {
        List<?> items;
        try {
            items = (Util.SDK >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                    ? extras.getParcelableArrayList("reports", Bundle.class)
                    : extras.getParcelableArrayList("reports"));
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("reports invalid");
        }
        if (items == null)
            return null;
        List<Bundle> list = new ArrayList<>(items.size());
        for (Object item : items)
            if (item instanceof Bundle)
                list.add((Bundle) item);
            else
                throw new IllegalArgumentException("report invalid");
        return list;
    }

    // The reports an app can send: the engine sends what its hooks used at most about once a second, each use and error of
    // a hooked function once, so an app which sends more than this in a window, like the thousands of reports of a loop of
    // calls, is not telling about its hooks; its reports write to the database and notify, which keeps system server busy
    static final int REPORTS_PER_WINDOW = 2000;
    static final long REPORT_WINDOW = 10 * 1000L;
    private static final Map<Integer, long[]> reporters = new HashMap<>();

    // Whether an app (uid) can send a number of reports at a time of the clock (ms) which counts the window of REPORT_WINDOW
    // it started with its first report; one entry per uid which reported since the start, never removed, which stays small
    static boolean allowsReports(Map<Integer, long[]> counts, int uid, int reports, long now) {
        synchronized (counts) {
            long[] count = counts.get(uid);
            if (count == null || now - count[0] >= REPORT_WINDOW || now < count[0]) {
                counts.put(uid, new long[]{now, reports});
                return (reports <= REPORTS_PER_WINDOW);
            }
            count[1] += reports;
            return (count[1] <= REPORTS_PER_WINDOW);
        }
    }

    // The hook id of the reports the engine sends for an app as a whole, which has no hook to tell it by: that the app ran
    // without its hooks, with the reason (the service did not answer when it started, or runs another version of the
    // module), see XCore. It is not stored: the user is told once per app and boot, and again after the app was installed
    // again, and the engine logged the reason.
    static final String ENGINE_HOOK = "xlua";

    // The apps the user was told about since the boot, by user and package
    private static final Set<String> unhooked = ConcurrentHashMap.newKeySet();

    static String engineKey(int userid, String packageName) {
        return userid + ":" + packageName;
    }

    // Whether an app is not in the set yet, and so is told about now; the next report of it is not
    static boolean firstUnhooked(Set<String> told, int userid, String packageName) {
        return told.add(engineKey(userid, packageName));
    }

    // A report of a hook of an app, see reports
    static final class Report {
        final String hookid;
        final String packageName;
        final int uid;
        final String event;
        final long time;
        final Bundle data;
        final XHook hook;
        final int restricted;

        // See write
        boolean notify = false;
        boolean restrictedUse = false;
        boolean firstError = false;
        boolean engine = false; // The report is of an app which has hooks, that it ran without them
        Long used = null;

        // Whether a report is one the engine sends: an error of the install, or a use which restricted or failed, so the app
        // itself cannot clear its restrictions from the log with a use which did not restrict, nor send others; for the app as
        // a whole (ENGINE_HOOK) only that it ran without its hooks, an install with the reason as text
        static boolean accepts(String hookid, String event, boolean error, int restricted, boolean text) {
            if (ENGINE_HOOK.equals(hookid))
                return ("install".equals(event) && text);
            return (("install".equals(event) && error) || ("use".equals(event) && (restricted == 1 || error)));
        }

        // All checked before any is stored, see reports
        static List<Report> all(List<Bundle> list, int callingUid, Map<String, XHook> hooks) {
            List<Report> reports = new ArrayList<>();
            for (Bundle report : list)
                reports.add(new Report(report, callingUid, hooks));
            return reports;
        }

        Report(Bundle extras, int callingUid, Map<String, XHook> hooks) {
            hookid = extras.getString("hook");
            packageName = extras.getString("packageName");
            uid = extras.getInt("uid");
            event = extras.getString("event");
            time = timeOf(extras.getLong("time"), System.currentTimeMillis());
            data = extras.getBundle("data");

            if (uid != callingUid)
                throw new SecurityException();
            // Any app with assignments can call, see answers
            if (hookid == null || packageName == null || event == null || data == null)
                throw new IllegalArgumentException("report invalid");
            restricted = data.getInt("restricted", 0);
            // Only what the engine sends, see accepts
            boolean error = data.containsKey("exception");
            boolean text = (ENGINE_HOOK.equals(hookid) && data.getString("exception") != null);
            if (!accepts(hookid, event, error, restricted, text))
                throw new IllegalArgumentException("report invalid");
            hook = hooks.get(hookid);

            // The data has the real values, like an IMEI, which release builds do not write to the system log
            Log.i(TAG, "Hook " + hookid + " pkg=" + packageName + ":" + uid + " event=" + event +
                    (BuildConfig.DEBUG ? XProvider.toString(data) : ""));
        }

        // The time of a report: the engine sends the last ones of an app with its next hooked call, which can be hours
        // later, but any time else would let the app make its restrictions look as if they were never used, or keep them
        // first in the log
        static long timeOf(long sent, long now) {
            return (sent > now || sent < now - MAX_AGE ? now : sent);
        }

        private static final long MAX_AGE = 24 * 60 * 60 * 1000L;

        // Stores the report in the assignment. used: null when the app has no such assignment, like for a package of
        // another app, else the last use of its group before this one, looked up for a restriction of an app which
        // notifies only, and -1 for the first use or when not looked up.
        // An error keeps the last restriction of the hook, so the log keeps showing it:
        // the time of an error is stored as installed, which is the time of the last error.
        // A failing hook can fail on each call, so only its first error since the start is notified.
        void write(SQLiteDatabase d) throws Throwable {
            if (ENGINE_HOOK.equals(hookid)) {
                readEngine(d);
                return;
            }
            notify = Boolean.parseBoolean(readSetting(d, Util.getUserId(uid), packageName, Data.NOTIFY));
            boolean use = "use".equals(event);
            restrictedUse = (hook != null && use && restricted == 1);
            boolean error = data.containsKey("exception");
            String[] where = new String[]{packageName, Integer.toString(uid), hookid};

            ContentValues cv = new ContentValues();
            if ("install".equals(event) || (use && error))
                cv.put("installed", time);
            else if (use) {
                cv.put("used", time);
                cv.put("restricted", restricted);
            }
            for (String key : new String[]{"exception", "old", "new"})
                if (data.containsKey(key))
                    cv.put(key, limit(data.getString(key), "exception".equals(key) ? MAX_EXCEPTION : MAX_VALUE));
            if (error)
                try (Cursor cursor = d.query("assignment", new String[]{"exception"},
                        WHERE_ASSIGNMENT, where, null, null, null)) {
                    firstError = (cursor.moveToNext() && cursor.isNull(0));
                }
            if (cv.size() == 0 || d.update("assignment", cv, WHERE_ASSIGNMENT, where) != 1) {
                firstError = false;
                Log.w(TAG, "No assignment " + packageName + ":" + uid + "/" + hookid);
                return;
            }

            used = -1L;
            if (restrictedUse && notify) {
                try (Cursor cursor = d.query("`group`", new String[]{"used"}, WHERE_GROUP,
                        new String[]{packageName, Integer.toString(uid), hook.getGroup()}, null, null, null)) {
                    if (cursor.moveToNext())
                        used = cursor.getLong(0);
                }

                cv.clear();
                cv.put("package", packageName);
                cv.put("uid", uid);
                cv.put("name", hook.getGroup());
                cv.put("used", time);
                if (d.insertWithOnConflict("`group`", null, cv, SQLiteDatabase.CONFLICT_REPLACE) < 0)
                    throw new Throwable("Error inserting group");
            }
        }

        // That the app ran without its hooks, only of an app which has assignments, like the other reports, else any name
        // would be told
        private void readEngine(SQLiteDatabase d) {
            try (Cursor cursor = d.query("assignment", new String[]{"uid"}, WHERE_APP,
                    new String[]{packageName, Integer.toString(uid)}, null, null, null, "1")) {
                engine = cursor.moveToFirst();
            }
            if (!engine)
                Log.w(TAG, "No assignment " + packageName + ":" + uid);
        }

        // The first use of a group, or each use for hooks which notify; most reports notify nothing
        boolean notifiesUse() {
            return (used != null && restrictedUse && (hook.doNotify() || (notify && used < 0)));
        }

        void notifyUser(Context context) throws Throwable {
            if (engine) {
                notifyUnhooked(context);
                return;
            }
            boolean notifyUse = notifiesUse();
            if (!notifyUse && !firstError)
                return;
            int userid = Util.getUserId(uid);
            long ident = Binder.clearCallingIdentity();
            try {
                Context ctx = Util.createContextForUser(context, userid);
                if (notifyUse)
                    XNotify.notifyUsage(ctx, userid, uid, packageName, hook.getGroup(), hookid);
                if (firstError)
                    XNotify.notifyException(ctx, userid, uid, packageName, hookid);
            } finally {
                Binder.restoreCallingIdentity(ident);
            }
        }

        // Once per app and boot, like the first error of a hook; one which could not be shown is told again
        private void notifyUnhooked(Context context) throws Throwable {
            int userid = Util.getUserId(uid);
            if (!firstUnhooked(unhooked, userid, packageName))
                return;
            long ident = Binder.clearCallingIdentity();
            try {
                XNotify.notifyUnhooked(Util.createContextForUser(context, userid), userid, uid, packageName);
            } catch (Throwable ex) {
                unhooked.remove(engineKey(userid, packageName));
                throw ex;
            } finally {
                Binder.restoreCallingIdentity(ident);
            }
        }
    }

    // Any app with assignments can report for itself, so the text stored in the database of system server is limited
    private static final int MAX_EXCEPTION = 16384;
    private static final int MAX_VALUE = 1024;

    private static String limit(String text, int length) {
        return (text == null || text.length() <= length ? text : text.substring(0, length) + "…");
    }

    @SuppressWarnings("deprecation") // Bundle.get: logging values of any type
    private static String toString(Bundle data) {
        StringBuilder sb = new StringBuilder();
        for (String key : data.keySet())
            sb.append(' ').append(key).append('=').append(data.get(key));
        return sb.toString();
    }

    // All assignments of the apps of the user of the caller, also of hooks which are not available, for backups,
    // or those of one app, see ReceiverPackage.added
    private static Cursor getAssignments(Context context, String[] selection, boolean permitted) throws Throwable {
        if (selection != null) {
            final String[] where = {selection[0], Integer.toString(ownUid(context, "getAssignments", selection, permitted))};
            return db.lookup(d -> copy(d.query("assignment", new String[]{"package", "uid", "hook"},
                    WHERE_APP, where, null, null, "hook")));
        }
        final String[] range = getUidRange(Util.getUserId(Binder.getCallingUid()));
        return db.read(d -> {
            MatrixCursor result = new MatrixCursor(new String[]{"package", "uid", "hook"});
            // One object for each package, uid and hook: some hundreds of apps restricted with all hooks are 100,000s of rows,
            // which with objects of their own take 100 MB of system server
            Map<String, String> ids = new HashMap<>();
            // In a query per app: the rows of all apps in one would not fit the window of the cursor, and Android steps from
            // the first row again to fill each further window
            for (String[] app : getAssignedApps(d, range)) {
                Long uid = Long.valueOf(app[1]);
                try (Cursor cursor = d.query("assignment", new String[]{"hook"}, WHERE_APP, app, null, null, "hook")) {
                    while (cursor.moveToNext())
                        result.addRow(new Object[]{app[0], uid, ids.computeIfAbsent(cursor.getString(0), id -> id)});
                }
            }
            return result;
        });
    }

    // The apps with assignments (package, uid) of a uid range, or all (null), by package and uid
    private static List<String[]> getAssignedApps(SQLiteDatabase d, String[] range) {
        List<String[]> apps = new ArrayList<>();
        try (Cursor cursor = d.query(true, "assignment", new String[]{"package", "uid"},
                range == null ? null : WHERE_USER, range, null, null, "package, uid", null)) {
            while (cursor.moveToNext())
                apps.add(new String[]{cursor.getString(0), cursor.getString(1)});
        }
        return apps;
    }

    // The rows of a query, all read before the read ends: a cursor of the database reads the rows after its first
    // window again later, from the rows of then, so a row which moved meanwhile would show twice and another not; no write
    // runs during a read, and the rows of a lookup fit the first window, see XDatabase.lookup
    private static Cursor copy(Cursor cursor) {
        try (Cursor c = cursor) {
            MatrixCursor result = new MatrixCursor(c.getColumnNames(), c.getCount());
            while (c.moveToNext()) {
                Object[] row = new Object[c.getColumnCount()];
                for (int i = 0; i < row.length; i++)
                    row[i] = (c.getType(i) == Cursor.FIELD_TYPE_INTEGER ? (Object) c.getLong(i) : c.getString(i));
                result.addRow(row);
            }
            return result;
        }
    }

    // The last restriction of each hook of the apps of the user of the caller
    private static Cursor getLog(String[] selection) throws Throwable {
        if (selection != null)
            throw new IllegalArgumentException("selection invalid");

        final String[] range = getUidRange(Util.getUserId(Binder.getCallingUid()));
        return db.read(d -> copy(d.query("assignment",
                new String[]{"package", "uid", "hook", "used", "old", "new"},
                "restricted = 1 AND " + WHERE_USER, range,
                null, null, "used DESC")));
    }

    // The crashes of a package of the user of the caller, or of all its packages with restrictions, of Android and of
    // Doppel, for a problem report, see Crashes
    private static Cursor getCrashes(Context context, String[] selection) throws Throwable {
        if (selection != null && selection.length != 1)
            throw new IllegalArgumentException("selection invalid");

        int userid = Util.getUserId(Binder.getCallingUid());
        Set<String> packages = new HashSet<>();
        if (selection == null) {
            packages.add(BuildConfig.APPLICATION_ID);
            packages.add(Crashes.SYSTEM_SERVER);
            db.read(d -> {
                try (Cursor cursor = d.query(true, "assignment", new String[]{"package"},
                        WHERE_USER, getUidRange(userid), null, null, null, null)) {
                    while (cursor.moveToNext())
                        packages.add(cursor.getString(0));
                }
                return null;
            });
        } else
            packages.add(selection[0]);

        // Only the system may read the records
        long ident = Binder.clearCallingIdentity();
        try {
            return Crashes.toCursor(Crashes.read(context.getSystemService(DropBoxManager.class), packages, userid));
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    // A new app, see ReceiverPackage, which stops it when it runs already
    private static Bundle initApp(Bundle extras) throws Throwable {
        final String packageName = extras.getString("packageName");
        final int uid = extras.getInt("uid");
        int userid = Util.getUserId(uid);

        List<String> collection = getCollection(userid);
        final List<String> hookids = new ArrayList<>();
        for (XHook hook : hooks.values())
            if (hook.isAvailable(packageName, collection))
                hookids.add(hook.getId());

        final long now = System.currentTimeMillis();
        db.write(d -> {
            insertAssignments(d, packageName, uid, hookids, now);
            return null;
        });

        Log.i(TAG, "Init app pkg=" + packageName + " uid=" + uid + " assignments=" + hookids.size());
        return new Bundle();
    }

    // An app which is installed or removed, see ReceiverPackage
    private static Bundle clearApp(Bundle extras) throws Throwable {
        final String packageName = extras.getString("packageName");
        final int uid = extras.getInt("uid");
        final boolean full = extras.getBoolean("settings", false);
        final int userid = Util.getUserId(uid);

        final String[] where = new String[]{packageName, Integer.toString(uid)};
        long[] counts = db.write(d -> {
            // That it ran without its hooks is told to the user again
            unhooked.remove(engineKey(userid, packageName));
            if (full)
                forgetDeveloper(d, packageName);
            // Last use of the groups, so the first use is notified again
            d.delete("`group`", WHERE_APP, where);
            return new long[]{
                    d.delete("assignment", WHERE_APP, where),
                    full ? d.delete("setting", WHERE_CATEGORY,
                            new String[]{Integer.toString(userid), packageName}) : 0
            };
        });

        Log.i(TAG, "Cleared app pkg=" + packageName + " uid=" + uid +
                " assignments=" + counts[0] + " settings=" + counts[1]);
        return new Bundle();
    }

    // Restrictions and settings of a user, or of all users; of a removed user also what the service keeps of it,
    // like its scope, which would else apply to a new user with the same id
    private static Bundle clearData(Bundle extras) throws Throwable {
        final int userid = extras.getInt("user");
        final boolean all = extras.getBoolean("all");
        final boolean removed = extras.getBoolean("removed");
        Log.i(TAG, "Clearing data user=" + userid + " all=" + all + " removed=" + removed);

        // The database and the cache are changed together, see putHook
        synchronized (lock) {
            db.write(d -> {
                if (all) {
                    d.delete("assignment", null, null);
                    d.delete("`group`", null, null);
                    // What the service keeps for itself (user -1), like the built-in hooks it knows and the scopes, stays
                    d.delete("setting", "user >= 0", null);
                    // Custom definitions are shared by all users
                    d.delete("hook", null, null);
                } else if (removed) {
                    removeData(d, Collections.emptyList(), Collections.singletonList(userid));
                } else {
                    String[] range = getUidRange(userid);
                    d.delete("assignment", WHERE_USER, range);
                    d.delete("`group`", WHERE_USER, range);
                    d.delete("setting", WHERE_SETTINGS, new String[]{Integer.toString(userid)});
                }
                return null;
            });

            if (all)
                hooks = new HashMap<>(builtins);
            else if (removed)
                forgetUsers(Collections.singletonList(userid));
        }

        return new Bundle();
    }

    private static void forceStop(Context context, String packageName, int userid) throws Throwable {
        // Access activity manager as system user
        long ident = Binder.clearCallingIdentity();
        try {
            // public void forceStopPackageAsUser(String packageName, int userId)
            ActivityManager am = context.getSystemService(ActivityManager.class);
            Method mForceStop = am.getClass().getMethod("forceStopPackageAsUser", String.class, int.class);
            mForceStop.invoke(am, packageName, userid);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    // Settings

    private static List<String> getCollection(int userid) throws Throwable {
        return db.lookup(d -> readCollection(d, userid));
    }

    private static String getSettingValue(final int userid, final String category, final String name) throws Throwable {
        String value = db.lookup(d -> readSetting(d, userid, category, name));
        if (BuildConfig.DEBUG)
            Log.d(TAG, "Get setting " + userid + ":" + category + ":" + name + "=" + value);
        return value;
    }

    // The value of a setting, null when it is not set
    private static String readSetting(SQLiteDatabase d, int userid, String category, String name) {
        try (Cursor cursor = d.query("setting", new String[]{"value"}, WHERE_SETTING,
                new String[]{Integer.toString(userid), category, name}, null, null, null)) {
            return (cursor.moveToNext() && !cursor.isNull(0) ? cursor.getString(0) : null);
        }
    }

    private static Bundle getSetting(Bundle extras) throws Throwable {
        Bundle result = new Bundle();
        result.putString("value", getSettingValue(
                extras.getInt("user"), extras.getString("category"), extras.getString("name")));
        return result;
    }

    // A null value deletes the setting
    private static Bundle putSetting(Bundle extras) throws Throwable {
        final int userid = extras.getInt("user");
        final String category = extras.getString("category");
        final String name = extras.getString("name");
        final String value = extras.getString("value");
        // Values are fake ids and the user's own data, which release builds do not write to the system log
        Log.i(TAG, "Put setting " + userid + ":" + category + " " + name + (BuildConfig.DEBUG ? "=" + value : ""));

        db.write(d -> {
            writeSetting(d, userid, category, name, value);
            return null;
        });

        return new Bundle();
    }

    // Several settings of a user in one call and transaction, like a restore of a backup writes them: the arrays of the
    // categories, names and values (null deletes), in the same order
    private static Bundle putSettings(Bundle extras) throws Throwable {
        final int userid = extras.getInt("user");
        final String[] categories = extras.getStringArray("categories");
        final String[] names = extras.getStringArray("names");
        final String[] values = extras.getStringArray("values");
        if (categories == null || names == null || values == null ||
                categories.length != names.length || names.length != values.length)
            throw new IllegalArgumentException("settings invalid");
        Log.i(TAG, "Put settings " + userid + " count=" + names.length);

        db.write(d -> {
            for (int i = 0; i < names.length; i++)
                writeSetting(d, userid, categories[i], names[i], values[i]);
            return null;
        });

        return new Bundle();
    }

    // A null value deletes the setting
    private static void writeSetting(SQLiteDatabase d, int userid, String category, String name, String value)
            throws Throwable {
        if (value == null)
            d.delete("setting", WHERE_SETTING, new String[]{Integer.toString(userid), category, name});
        else {
            ContentValues cv = new ContentValues();
            cv.put("user", userid);
            cv.put("category", category);
            cv.put("name", name);
            cv.put("value", value);
            if (d.insertWithOnConflict("setting", null, cv, SQLiteDatabase.CONFLICT_REPLACE) < 0)
                throw new Throwable("Error inserting setting");
        }
    }

    // Selection arguments for the uids of the apps of a user
    private static String[] getUidRange(int userid) {
        return new String[]{
                Integer.toString(Util.getUserUid(userid, 0)),
                Integer.toString(Util.getUserUid(userid, Process.LAST_APPLICATION_UID))};
    }

    // Settings of a category (global or a package name) of an app
    private static Cursor getSettings(Context context, String[] selection, boolean permitted) throws Throwable {
        int uid = ownUid(context, "getSettings", selection, permitted);
        final String category = selection[0];
        return toCursor(readSettings(Util.getUserId(uid), category));
    }

    // Rows of a name and a value, see Data.queryMap
    private static Cursor toCursor(Map<String, String> values) {
        MatrixCursor result = new MatrixCursor(new String[]{"name", "value"});
        for (Map.Entry<String, String> entry : values.entrySet())
            result.addRow(new String[]{entry.getKey(), entry.getValue()});
        return result;
    }

    // The fake identifiers of an app which are new each boot and the default Android ID, see FakeIds; apps read their
    // own only, like their settings, so apps sharing a user id read each other's, and the values for all apps are the
    // same for every app. The secrets they are derived from are the service's own, which no app can read, but the
    // values are not secret from the app they are for.
    // shortcut: the restricted app's code which gets past XCore.hideService reads these like its hooks do (see answers),
    // the key of the offsets of its fake locations too, so it can work out the offsets of its coarse locations during
    // a boot; upgrade to coarse locations made in system server, where the key can stay, like the LocationFudger of Android
    private static Cursor getBootValues(Context context, String[] selection, boolean permitted) throws Throwable {
        int uid = ownUid(context, "getBootValues", selection, permitted);
        final String packageName = selection[0];
        final int userid = Util.getUserId(uid);

        Map<String, String> global = readSettings(userid, Data.GLOBAL);
        Map<String, String> app = readSettings(userid, packageName);
        String developer = keptDeveloper(db, packageName, FakeIds.signer(getSignatures(context, userid, packageName)));
        return toCursor(FakeIds.getBootValues(getBootSecret(), getKeptSecret(), userid, packageName, developer, global, app));
    }

    // The signatures SettingsProvider derives the Android ID of, of the user's package; null when the package
    // cannot be read
    private static byte[][] getSignatures(Context context, int userid, String packageName) {
        long ident = Binder.clearCallingIdentity();
        try {
            return getSignatures(Util.createContextForUser(context, userid).getPackageManager(), packageName);
        } catch (Throwable ex) {
            Log.w(TAG, "Signatures of " + packageName + ": " + ex);
            return null;
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    // The signatures of a package, the oldest signer of a rotated key, like SettingsProvider reads them
    static byte[][] getSignatures(PackageManager pm, String packageName) throws PackageManager.NameNotFoundException {
        Signature[] signatures = getSignatures(Util.getPackageInfo(pm, packageName,
                PackageManager.GET_SIGNING_CERTIFICATES));
        if (signatures == null)
            return null;
        byte[][] result = new byte[signatures.length][];
        for (int i = 0; i < signatures.length; i++)
            result[i] = signatures[i].toByteArray();
        return result;
    }

    // Legacy GET_SIGNATURES returns the oldest certificate on rotation and all current signers otherwise
    private static Signature[] getSignatures(PackageInfo info) {
        SigningInfo signingInfo = info.signingInfo;
        if (signingInfo == null)
            return null;
        if (signingInfo.hasMultipleSigners())
            return signingInfo.getApkContentsSigners();
        Signature[] history = signingInfo.getSigningCertificateHistory();
        return (history == null || history.length == 0 ? history : new Signature[]{history[0]});
    }

    // The developer of an app (FakeIds.signer), which the service keeps (user -1, like the kept secret), so the
    // identifiers stay the same when the signatures cannot be read once; null, so of the package, only when they were
    // never read. It is written only when it changed, and a database which fails keeps the developer just read.
    static String keptDeveloper(XDatabase db, String packageName, String developer) {
        String name = DEVELOPER + packageName;
        try {
            String kept = db.lookup(d -> readSetting(d, -1, "service", name));
            if (developer == null)
                return kept;
            if (!developer.equals(kept))
                db.write(d -> {
                    writeSetting(d, -1, "service", name, developer);
                    return null;
                });
        } catch (Throwable ex) {
            Log.w(TAG, "Developer of " + packageName + ": " + ex);
        }
        return developer;
    }

    private static final String DEVELOPER = "developer.";

    // Of a removed app; when another user still has the app, the next start of the app there reads its signatures again
    private static void forgetDeveloper(SQLiteDatabase d, String packageName) {
        d.delete("setting", WHERE_SETTING, new String[]{"-1", "service", DEVELOPER + packageName});
    }

    private static Map<String, String> readSettings(int userid, String category) throws Throwable {
        return db.lookup(d -> {
            Map<String, String> result = new HashMap<>();
            try (Cursor cursor = d.query("setting", new String[]{"name", "value"},
                    WHERE_CATEGORY, new String[]{Integer.toString(userid), category},
                    null, null, null)) {
                while (cursor.moveToNext())
                    result.put(cursor.getString(0), cursor.getString(1));
            }
            return result;
        });
    }

    // Made once per start of system server: at each boot, and when system server restarts
    private static synchronized byte[] getBootSecret() {
        if (bootSecret == null) {
            bootSecret = new byte[32];
            new SecureRandom().nextBytes(bootSecret);
        }
        return bootSecret;
    }

    // Read once per start of system server, see keptSecret
    private static synchronized byte[] getKeptSecret() throws Throwable {
        if (keptSecret == null)
            keptSecret = db.write(d -> keptSecret(d, null));
        return keptSecret;
    }

    // Made once and kept by the service (user -1, which is no user, so no app reads it, no backup has it and clearing
    // the data keeps it), so the default Android ID stays the same after a restart, like Android keeps its own; known is the
    // one of before, null when there is none, which a new database after a corruption gets, see loadData
    static byte[] keptSecret(SQLiteDatabase d, byte[] known) throws Throwable {
        String saved = readSetting(d, -1, "service", "ids_secret");
        if (saved == null) {
            byte[] secret = known;
            if (secret == null) {
                secret = new byte[32];
                new SecureRandom().nextBytes(secret);
            }
            saved = Base64.getEncoder().encodeToString(secret);
            writeSetting(d, -1, "service", "ids_secret", saved);
        }
        return Base64.getDecoder().decode(saved);
    }

    // All settings of the user of the caller, for backup
    private static Cursor getAllSettings() throws Throwable {
        final int userid = Util.getUserId(Binder.getCallingUid());
        return db.read(d -> {
            MatrixCursor result = new MatrixCursor(new String[]{"category", "name", "value"});
            try (Cursor cursor = d.query("setting", new String[]{"category", "name", "value"},
                    WHERE_SETTINGS, new String[]{Integer.toString(userid)},
                    null, null, "category, name")) {
                while (cursor.moveToNext())
                    result.addRow(new String[]{cursor.getString(0), cursor.getString(1), cursor.getString(2)});
            }
            return result;
        });
    }

    // Permissions

    // Whether a hooked app may read the data of a category without the permission of the app: of its own packages,
    // the packages of its uid, and with global also the settings for all apps; else it could read the fake values
    // of other apps, see XProviderTest
    static boolean mayRead(String category, boolean global, String[] packages) {
        return ((global && Data.GLOBAL.equals(category)) ||
                (packages != null && Arrays.asList(packages).contains(category)));
    }

    // Access package manager as system user
    private static String[] getPackagesForUid(Context context, int uid) {
        long ident = Binder.clearCallingIdentity();
        try {
            return context.getPackageManager().getPackagesForUid(uid);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    // Whether answers has to look at a caller at all: any other gets the answer of the settings provider before anything is
    // looked up for it, which it could tell from the time a call takes. The uids with assignments are kept from the start
    // on, also ones which have none anymore; until they are loaded every caller is looked at.
    static boolean mayAnswer(int uid) {
        return mayAnswer(uid, managerAppId, assigned);
    }

    static boolean mayAnswer(int uid, int managerAppId, Set<Integer> assigned) {
        int appId = Util.getAppId(uid);
        return (appId == Process.SYSTEM_UID || appId == managerAppId || assigned == null || assigned.contains(uid));
    }

    // The app id of the app, which it has for all users until it is installed again after a removal, see ReceiverPackage
    static volatile int managerAppId = -1;

    // The service answers the system uid, the app and apps with assignments which are in the scope. Other apps get
    // the answers of a device without Doppel, so they cannot detect it nor read the values of settings.
    // Apps with assignments get the answers of a device without Doppel for everything but their start-up queries and
    // reports, see XCore.serve, and their own code gets them for these too, see XCore.hideService.
    // The scope is the one the manager told the service, see putScope: an app outside it has no engine, which assignments
    // alone, like of new apps (restrict_new_apps), a restore or a removal from the scope, do not tell. Until the manager of
    // a user told it once, which it does when it starts with a framework which has the libxposed service, the apps of that
    // user with assignments are all answered, as before, else an update would leave every app of the user without hooks;
    // that includes a user whose framework has no such service. A scope the user changes in the framework instead of in
    // Doppel is told when the manager starts again or one of its screens reads the scope (see Scope): until then an app
    // added that way is refused first and added when it asks with the key of the scope, see joinScope, and one removed that
    // way is answered.
    // shortcut: code of theirs which gets past hideService, like their AppComponentFactory or a binder transaction of
    // their own, can still ask for their hooks, settings and fake values like the engine does at their start, which
    // the service cannot tell apart, so it can detect Doppel; answering only the first of these queries of a process
    // is no fix, since the AppComponentFactory of the app runs before the engine and could take the answers, leaving
    // its process without restrictions; upgrade to a token the code of the app cannot get.
    // shortcut: a package which shares its uid with one in the scope is answered in its own processes too, where the
    // framework does not load the engine, so its ordinary queries can detect Doppel and read the fake values of the other;
    // upgrade to the package the settings provider knows the caller by (ContentProvider.getCallingPackage).
    // Assignments of a removed package do not count, its uid can be of another app now.
    static int answers(Context context) throws RemoteException {
        // The reads of the service are not the caller's: Binder would tell a caller which watches for them, which the
        // settings provider does not
        StrictMode.ThreadPolicy originalPolicy = StrictMode.getThreadPolicy();
        try {
            StrictMode.allowThreadDiskReads();
            StrictMode.allowThreadDiskWrites();
            loadData(context);
            int cuid = Binder.getCallingUid();
            try {
                // System server and the app first: system server has the assignments of Android too;
                // the packages of the caller are looked up once for both
                String[] packages = getPackagesForUid(context, cuid);
                return caller(cuid, packages, permitted(context, cuid, packages), scopes, () -> hasAssignments(cuid, packages));
            } catch (Throwable ex) {
                throw failed(ex);
            }
        } finally {
            StrictMode.setThreadPolicy(originalPolicy);
        }
    }

    interface Check {
        boolean run() throws Throwable;
    }

    // The tier of a caller, see answers; the assignments are looked up only for an app which is in the scope
    static int caller(int cuid, String[] packages, boolean permitted, Map<Integer, Set<String>> scopes, Check assigned)
            throws Throwable {
        if (permitted)
            return CALLER_PERMITTED;
        if (packages == null || packages.length == 0 || !inScope(scopes, Util.getUserId(cuid), packages) || !assigned.run())
            return CALLER_NONE;
        return CALLER_ASSIGNED;
    }

    // Whether an app of a user is in its scope, which is any package of its uid; every app of a user whose scope was
    // never told, see answers
    static boolean inScope(Map<Integer, Set<String>> scopes, int userid, String[] packages) {
        Set<String> scope = (scopes == null ? null : scopes.get(userid));
        if (scope == null)
            return true;
        for (String packageName : packages)
            if (scope.contains(packageName))
                return true;
        return false;
    }

    private static boolean hasAssignments(int cuid, String[] packages) throws Throwable {
        final List<String> args = new ArrayList<>();
        args.add(Integer.toString(cuid));
        args.addAll(Arrays.asList(packages));
        final String where = "uid = ? AND package IN (" +
                TextUtils.join(",", Collections.nCopies(packages.length, "?")) + ")";
        return db.lookup(d -> {
            try (Cursor cursor = d.query("assignment", new String[]{"uid"}, where,
                    args.toArray(new String[0]), null, null, null, "1")) {
                return cursor.moveToFirst();
            }
        });
    }

    // Whether the caller is system server or the app; also for getVersion, see XCore.hookSettings
    static boolean hasPermission(Context context) {
        int callingUid = Binder.getCallingUid();
        return permitted(context, callingUid, getPackagesForUid(context, callingUid));
    }

    // The uid of a selection of a package or category and a uid, which a hooked app may ask about for itself and its own
    // packages only (see mayAsk), else the app is needed, of its own user only
    private static int ownUid(Context context, String method, String[] selection, boolean permitted) {
        return ownUid(Binder.getCallingUid(), method, selection, permitted, uid -> getPackagesForUid(context, uid));
    }

    static int ownUid(int callingUid, String method, String[] selection, boolean permitted, IntFunction<String[]> packages) {
        if (selection == null || selection.length != 2)
            throw new IllegalArgumentException("selection invalid");
        int uid = Integer.parseInt(selection[1]);
        if (!forOwnUser(callingUid, method, 0, uid, false))
            throw new SecurityException("Other user cuid=" + callingUid);
        // Hooked apps may read their own data only; a caller who is not permitted is never the app
        if (!permitted && (callingUid != uid || !mayAsk(method, selection[0], packages.apply(uid))))
            throw new SecurityException("Permission error cuid=" + callingUid);
        return uid;
    }

    // Each query of a hooked app is about one of its packages, the settings also about global, see XProviderTest
    static boolean mayAsk(String method, String category, String[] packages) {
        return mayRead(category, "getSettings".equals(method), packages);
    }

    // The signers of the module which system server loaded, read when it is ready (see XCore.hookAndroid) and never
    // again: once the module is removed, any app can take its name until the next boot
    static volatile Set<String> moduleSigners = null;

    static void loadModule(Context context) throws PackageManager.NameNotFoundException {
        moduleSigners = getModuleSigners(context);
        managerAppId = Util.getAppId(Util.getApplicationInfo(context.getPackageManager(), BuildConfig.APPLICATION_ID,
                ReceiverPackage.MATCH_ANY_USER).uid);
    }

    private static boolean permitted(Context context, int callingUid, String[] packages) {
        return permitted(callingUid, packages, moduleSigners, () -> getModuleSigners(context));
    }

    // Whether a caller with the packages of its uid has the system uid or is the app with the signers of the module which
    // runs; only a caller with the name of the app costs the lookup of its signers, see XProviderTest
    static boolean permitted(int callingUid, String[] packages, Set<String> module, Supplier<Set<String>> signers) {
        return (Util.getAppId(callingUid) == Process.SYSTEM_UID ||
                (mayRead(BuildConfig.APPLICATION_ID, false, packages) && module != null && module.equals(signers.get())));
    }

    // The signers of the package with the name of the app, as a set, since their order means nothing; null when it is
    // not installed
    static Set<String> getModuleSigners(Context context) {
        long ident = Binder.clearCallingIdentity();
        try {
            PackageInfo pi = Util.getPackageInfo(context.getPackageManager(), BuildConfig.APPLICATION_ID,
                    PackageManager.GET_SIGNING_CERTIFICATES | ReceiverPackage.MATCH_ANY_USER);
            Signature[] signatures = getSignatures(pi);
            if (signatures == null || signatures.length == 0)
                return null;
            Set<String> signers = new HashSet<>();
            for (Signature signature : signatures)
                signers.add(signature.toCharsString());
            return signers;
        } catch (PackageManager.NameNotFoundException ignored) {
            return null;
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }
}
