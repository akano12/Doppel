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

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

// Adds an app to Doppel's own LSPosed scope from the manager, so the user does not open the framework.
// The framework delivers its service to this app through ScopeProvider, which replaces the provider of the libxposed
// service library in the manifest. Without a framework, and on Android 9 with Vector 2.2, which delivers it with a call
// Android has from version 10, everything here is a no-op and the toggle is hidden (see ActivityApp). inScope, getScope,
// add and remove make binder calls, so they are not called on the main thread.
// The scope is also told to the service in system server, which answers the apps with assignments only when they are in it
// (see XProvider.answers): when the framework connects, which is when the manager starts, after each change made here,
// and when a screen asks whether an app is in it, which catches a change made in the framework in the meantime. A scope
// changed in the framework only, with no screen of Doppel asking, is not known to the service until the manager starts
// again; an app added that way asks for its hooks with the key of the scope, which is kept in the framework, where only
// the processes it loads Doppel into can read it, and which the service adds to the scope then (see XProvider.joinScope).
// A framework which does not deliver its service never tells the scope, so the service answers all apps with
// assignments, unless a scope was told before, which it keeps.
class Scope {
    private static final String TAG = "XLua.Scope";

    // The framework service, set when the framework connects; of several the first is kept here, but each tells its scope
    private static final AtomicReference<XposedService> service = new AtomicReference<>();

    // For the work when the framework connects: it delivers its service in a call of its own, in which the calls below
    // would block, so they run on a thread of ours; later calls run on the thread of their caller
    private static final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "XLua.Scope");
        thread.setDaemon(true);
        return thread;
    });
    private static volatile Application application = null;
    private static volatile Set<String> told = null; // The scope last told to the service, see inScope
    // Run on the main thread when a framework connects: the Apps tab then reads the scope it could not read before
    private static volatile Runnable onBound = null;

    interface Callback {
        // The packages one answer added (empty with an error)
        void done(List<String> added, String error);
    }

    // Registered once at app start (ApplicationEx); a framework without the service never calls back
    static void init(Application app) {
        application = app;
        try {
            XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                @Override
                public void onServiceBind(XposedService s) {
                    service.compareAndSet(null, s);
                    executor.execute(() -> {
                        try {
                            Log.i(TAG, "Service bound: " + s.getFrameworkName());
                        } catch (Throwable ex) {
                            Log.w(TAG, "getFrameworkName: " + ex);
                        }
                        tell(s);
                        Runnable r = onBound;
                        if (r != null)
                            new Handler(Looper.getMainLooper()).post(r);
                    });
                }

                @Override
                public void onServiceDied(XposedService s) {
                    service.compareAndSet(s, null);
                }
            });
        } catch (Throwable ex) {
            Log.w(TAG, "No service: " + ex);
        }
    }

    static void setOnBound(Runnable r) {
        onBound = r;
    }

    // Whether the scope can be managed from here (a framework is connected)
    static boolean available() {
        return service.get() != null;
    }

    // The name and version of the framework, or null when none is connected; blocking
    static String getFramework() {
        XposedService s = service.get();
        if (s == null)
            return null;
        try {
            return s.getFrameworkName() + " " + s.getFrameworkVersion() + " (" + s.getFrameworkVersionCode() + "), API " +
                    s.getApiVersion();
        } catch (Throwable ex) {
            Log.w(TAG, "getFramework: " + ex);
            return null;
        }
    }

    // Whether the app is in Doppel's scope; the service is told when it changed
    static boolean inScope(String packageName) {
        Set<String> scope = getScope();
        return (scope != null && scope.contains(packageName));
    }

    // The packages in the scope, or null when it cannot be read (no framework is connected); one call for many apps.
    // The service is told when it changed
    static Set<String> getScope() {
        XposedService s = service.get();
        if (s == null)
            return null;
        try {
            Set<String> scope = new TreeSet<>(s.getScope());
            if (!scope.equals(told))
                tell(scope);
            return scope;
        } catch (Throwable ex) {
            Log.w(TAG, "getScope: " + ex);
            return null;
        }
    }

    // Whether the app is in the scope read by getScope; null when that is not known (null), and for system server and
    // Doppel itself, whose scope the toggle does not offer either
    static Boolean isIn(XApp app, Set<String> scope) {
        if (scope == null || app.isSystemServer() || BuildConfig.APPLICATION_ID.equals(app.packageName))
            return null;
        return scope.contains(app.packageName);
    }

    static boolean isMissing(XApp app, Set<String> scope) {
        return Boolean.FALSE.equals(isIn(app, scope));
    }

    // Tell the service the scope of the framework, after a change or when the framework connects; blocking
    private static void tell(XposedService s) {
        try {
            String key = tell(s.getScope());
            if (key == null)
                return;
            SharedPreferences prefs = s.getRemotePreferences(ModernBackend.SCOPE_GROUP);
            if (!key.equals(prefs.getString(ModernBackend.SCOPE_KEY, null)))
                Log.i(TAG, "Scope key kept=" + prefs.edit().putString(ModernBackend.SCOPE_KEY, key).commit());
        } catch (Throwable ex) {
            Log.w(TAG, "tell: " + ex);
        }
    }

    // Returns the key of the scope, null when the service was not told
    private static String tell(Collection<String> scope) {
        Application app = application;
        if (app == null)
            return null;
        try {
            Set<String> sorted = new TreeSet<>(scope);
            String key = Data.putScope(app, sorted);
            told = sorted;
            Log.i(TAG, "Scope told packages=" + sorted.size());
            return key;
        } catch (Throwable ex) {
            // Like without a running module, or with a service of an older version, which does not know the call
            Log.w(TAG, "Scope not told: " + ex);
            return null;
        }
    }

    // Ask the framework to add the app to the scope; the framework asks the user, then the callback reports the result
    static void add(String packageName, Callback callback) {
        add(Collections.singletonList(packageName), callback);
    }

    // Also for several apps at once. The callback is called for each answer: LSPosed answers once for all packages,
    // with only those still installed, Vector once for each package, each approved or failed on its own
    static void add(List<String> packageNames, Callback callback) {
        XposedService s = service.get();
        if (s == null) {
            callback.done(Collections.emptyList(), "no service");
            return;
        }
        try {
            s.requestScope(packageNames, new XposedService.OnScopeEventListener() {
                @Override
                public void onScopeRequestApproved(List<String> approved) {
                    // Before the caller stops the apps, which then start in the scope
                    tell(s);
                    callback.done(approved, null);
                }

                @Override
                public void onScopeRequestFailed(String message) {
                    callback.done(Collections.emptyList(), message);
                }
            });
        } catch (Throwable ex) {
            callback.done(Collections.emptyList(), ex.getMessage());
        }
    }

    // Remove the app from the scope
    static void remove(String packageName) {
        XposedService s = service.get();
        if (s == null)
            return;
        try {
            s.removeScope(Collections.singletonList(packageName));
        } catch (Throwable ex) {
            Log.w(TAG, "removeScope: " + ex);
        }
        // Also when removing failed, which the scope tells
        tell(s);
    }
}
