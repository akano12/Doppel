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

import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.StrictMode;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import android.system.StructTimespec;
import android.util.Log;
import android.webkit.WebView;

import org.luaj.vm2.LuaValue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.lang.invoke.MethodType;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public class XParam {
    private static final String TAG = "XLua.XParam";

    private final Context context;
    private final Field field;
    private final XCall param;
    private final Class<?> returnType;
    private final Map<String, String> settings;
    // The length of the file the hooked method opened, once read, see setFileBytes
    private long fileLength = -1;

    // Values scripts keep per scope, like per object, see putValue and getValue: by identity, like Android tells the
    // listeners of an app apart (NsdManager by SparseArray.indexOfValue), so hashCode and equals of the app do not run
    // in a hook; weakly, so a scope does not keep its object
    private static final Map<Scope, Map<String, Object>> scopedValues = new HashMap<>();
    private static final ReferenceQueue<Object> scopesGone = new ReferenceQueue<>();
    // The scope of null, which is a scope too
    private static final Object NO_SCOPE = new Object();

    // See isPackageVisible and isUidVisible
    private static final Map<String, Boolean> visiblePackages = new ConcurrentHashMap<>();
    private static final Map<Integer, Boolean> visibleUids = new ConcurrentHashMap<>();
    private static volatile String webViewPackage;
    // Whether the package of WebView was looked up, also when there is none; not when the lookup failed
    private static volatile boolean webViewKnown = false;

    // Field param
    public XParam(Context context, Field field, Map<String, String> settings) {
        this.context = context;
        this.field = field;
        this.param = null;
        this.returnType = field.getType();
        this.settings = settings;
    }

    // Method param
    public XParam(Context context, XCall param, Map<String, String> settings) {
        this.context = context;
        this.field = null;
        this.param = param;
        this.returnType = (param.method instanceof Method ? ((Method) param.method).getReturnType() : null);
        this.settings = settings;
    }

    @SuppressWarnings("unused")
    public Context getApplicationContext() {
        return this.context;
    }

    @SuppressWarnings("unused")
    public String getPackageName() {
        return this.context.getPackageName();
    }

    @SuppressWarnings("unused")
    public int getUid() {
        return this.context.getApplicationInfo().uid;
    }

    @SuppressWarnings("unused")
    public Object getThis() {
        return (this.field == null ? this.param.thisObject : null);
    }

    @SuppressWarnings("unused")
    public Object getArgument(int index) {
        checkArgument(index);
        return this.param.args[index];
    }

    @SuppressWarnings("unused")
    public void setArgument(int index, Object value) {
        checkArgument(index);

        // A copy, so only made when needed
        Class<?>[] paramTypes = ((Executable) this.param.method).getParameterTypes();
        this.param.args[index] = checkValue(paramTypes[index], value, this.param.args[index], "argument #" + index);
    }

    // Fields have no arguments
    private void checkArgument(int index) {
        if (this.field != null)
            throw new IllegalStateException("Field " + this.field.getName() + " has no arguments");
        if (index < 0 || index >= (this.param.args == null ? 0 : this.param.args.length))
            throw new ArrayIndexOutOfBoundsException("Argument #" + index);
    }

    // Classes of the hooked app (like Google Play services) are not visible to luajava.bindClass
    @SuppressWarnings("unused")
    public Class<?> findClass(String name) throws ClassNotFoundException {
        return Class.forName(name, false, this.context.getClassLoader());
    }

    // Lua sees a Class as its static members, so Class.isInstance cannot be called from Lua
    @SuppressWarnings("unused")
    public boolean isInstance(Object object, String className) throws ClassNotFoundException {
        return (object != null && findClass(className).isInstance(object));
    }

    // Copies the fields the class declares from one object to another, also private ones and into an object of a subclass,
    // of which Lua does not see these fields
    @SuppressWarnings("unused")
    public void copyFields(String className, Object from, Object to) throws Exception {
        copyFields(findClass(className), from, to);
    }

    static void copyFields(Class<?> type, Object from, Object to) throws Exception {
        boolean copied = false;
        for (Field field : type.getDeclaredFields())
            if (!Modifier.isStatic(field.getModifiers())) {
                field.setAccessible(true);
                field.set(to, field.get(from));
                copied = true;
            }
        // The hidden API rules leave out the fields they refuse instead of failing, so nothing copied is a failure
        if (!copied)
            throw new NoSuchFieldException("No fields of " + type.getName());
    }

    // Replaces a long field of an object, also a final one, by random looking bits of the given width in the form of the
    // f_fsid of bionic, the same for the same seed and value, never 0; in Java, since Lua cannot make 64 random bits: its
    // numbers are doubles. Returns the fake for the log.
    @SuppressWarnings("unused")
    public String fakeLong(Object object, String name, String seed, int bits) throws Throwable {
        return Long.toString(fakeLong(object, object.getClass().getField(name), seed, bits));
    }

    static long fakeLong(Object object, Field field, String seed, int bits) throws Throwable {
        field.setAccessible(true);
        ByteBuffer hash = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256")
                .digest((seed + "/" + field.getLong(object)).getBytes(StandardCharsets.UTF_8)));
        // Bionic packs the two ints of the kernel like this, with the low one sign extended, so a real id of 64 bits has
        // bit 31 clear, or bit 31 set and the high half all ones; 64 uniform bits would have neither form half the time
        int low = hash.getInt();
        int high = hash.getInt();
        long fake = low | ((long) high << 32);
        if (bits < Long.SIZE)
            fake &= (1L << bits) - 1;
        if (fake == 0)
            fake = 1;
        field.setLong(object, fake);
        return fake;
    }

    // Whether the app runs with a uid of the system, for the scripts of users, see DEFINE.md; no built-in script asks
    @SuppressWarnings("unused")
    public boolean isSystem() {
        return (Util.getAppId(getUid()) < Process.FIRST_APPLICATION_UID);
    }

    // Packages which stay visible to an app: its own package, packages sharing its user id, system packages, which the
    // Android framework, like WebView, looks up in the app process, and the packages the user lets it see (see
    // isAllowedPackage); null has no package to hide.
    @SuppressWarnings("unused")
    public boolean isVisible(ApplicationInfo ai) {
        return (ai == null || ai.uid == getUid() ||
                (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0 ||
                isAllowedPackage(ai.packageName));
    }

    // The setting of the packages an app may see, like a module which works inside it: names separated by commas,
    // of which one ending in * matches the names starting with what comes before it, like com.example.*; see
    // ActivityValues
    static final String VISIBLE_PACKAGES = "packages.visible";

    // The value of VISIBLE_PACKAGES with its names, parsed once; one process has the settings of its app only
    private static final class Allowed {
        final String value;
        final List<String> names;

        Allowed(String value) {
            this.value = value;
            this.names = Util.split(value);
        }
    }

    private static volatile Allowed allowedPackages;

    // Whether the user lets the app see a package, which then stays visible like the app itself: in lookups, in lists
    // of components and of whole apps, by its user id and in the broadcasts about it
    @SuppressWarnings("unused")
    public boolean isAllowedPackage(String packageName) {
        String value = this.settings.get(VISIBLE_PACKAGES);
        if (packageName == null || value == null)
            return false;
        Allowed allowed = allowedPackages;
        if (allowed == null || !allowed.value.equals(value)) {
            allowed = new Allowed(value);
            allowedPackages = allowed;
        }
        return allowed(allowed.names, packageName);
    }

    static boolean allowed(List<String> names, String packageName) {
        for (String name : names)
            if (name.endsWith("*") ? packageName.startsWith(name.substring(0, name.length() - 1)) : packageName.equals(name))
                return true;
        return false;
    }

    // The package of WebView, which can be an app of the user, like WebView Beta, null when unknown
    private static String getWebViewPackage() {
        if (webViewPackage == null && !webViewKnown)
            try {
                PackageInfo pi = WebView.getCurrentWebViewPackage();
                if (pi != null)
                    webViewPackage = pi.packageName;
                webViewKnown = true;
            } catch (RuntimeException ex) {
                // Like before the app has an application, tried again for the next package
                XLog.w(TAG, "WebView package: " + ex);
            }
        return webViewPackage;
    }

    // Whether a package, which a hooked call found, stays visible to the app checking for it, see isVisible;
    // also the package of WebView, which the framework looks up in the app process, whichever app it is
    @SuppressWarnings("unused")
    public boolean isPackageVisible(String packageName) {
        if (packageName == null || packageName.equals(this.context.getPackageName()) ||
                isAllowedPackage(packageName))
            return true;

        Boolean visible = visiblePackages.get(packageName);
        if (visible != null)
            return visible;

        // The lookup calls hooked methods, like the package probes, which would else hide the package
        // and report a call the app did not make
        XCore.enterService();
        try {
            visible = isVisible(getPackageInfo(this.context.getPackageManager(), packageName).applicationInfo);
            if (!visible) {
                String webView = getWebViewPackage();
                // Not kept while the lookup of the package of WebView fails, like before the app has an application:
                // the package can be WebView, of the user, like WebView Beta, which would stay hidden for good
                if (webView == null && !webViewKnown)
                    return false;
                visible = packageName.equals(webView);
            }
        } catch (PackageManager.NameNotFoundException ignored) {
            // Missing, or a system app which the package visibility of Android hides from the app, which then stays
            // hidden like a missing one, also for starting its screens; kept like a hidden package, so a probe of a
            // missing name takes no more lookups than one of a hidden package, which an app could time. A package
            // installed later is hidden anyway, unless the app shares its user id or it becomes the WebView
            visible = false;
        } finally {
            XCore.leaveService();
        }

        visiblePackages.put(packageName, visible);
        return visible;
    }

    // A cursor of the media provider whose owner columns have no packages the app does not see, see OwnerCursor;
    // null for one without the column
    @SuppressWarnings("unused")
    public Cursor withoutHiddenOwners(Cursor cursor) {
        return OwnerCursor.of(cursor, this::isPackageVisible);
    }

    // Whether a uid stays visible to the app: its own uid, the uids of the system (app ids below 10000) and the uids
    // with a visible package, see isVisible. An app calling this one, like Binder.getCallingUid in a service, stays
    // hidden too, so its uid and its packages agree, like a uid which Android does not show the app; the checks Android
    // itself makes of that app inside the app get the real answers (see caller in package_resolve).
    // shortcut: the uids of system apps stay visible like their packages, so the app's own code can list the system apps
    // by trying uids (getPackagesForUid, getNameForUid); hide them with the lookups of their packages by name, which a
    // uid would else contradict, when XParam.isVisible is split (see generic_filter_by_uid)
    @SuppressWarnings("unused")
    public boolean isUidVisible(int uid) {
        if (uid == getUid() || Util.getAppId(uid) < Process.FIRST_APPLICATION_UID)
            return true;

        Boolean visible = visibleUids.get(uid);
        if (visible != null)
            return visible;

        // The lookups call hooked methods, see isPackageVisible
        boolean found = false;
        visible = false;
        XCore.enterService();
        try {
            PackageManager pm = this.context.getPackageManager();
            // By the app id in the user of the app: getNameForUid gives the name of an app also for its uid in another user,
            // even one which does not exist, but Android 13 and later refuse this lookup for another user
            String[] packages = pm.getPackagesForUid(Util.getUserUid(Util.getUserId(getUid()), Util.getAppId(uid)));
            if (packages != null)
                for (String packageName : packages)
                    try {
                        PackageInfo pi = getPackageInfo(pm, packageName);
                        found = true;
                        if (isVisible(pi.applicationInfo)) {
                            visible = true;
                            break;
                        }
                    } catch (PackageManager.NameNotFoundException ignored) {
                    }
        } finally {
            XCore.leaveService();
        }

        // Not kept without packages, an app with the uid can be installed while the app runs
        if (found)
            visibleUids.put(uid, visible);
        return visible;
    }

    // Whether a package is the app itself or another package of its user id: all that the lists of whole apps keep, like
    // the launchers, tasks, widgets and sync adapters, which the Android code in the app does not read, unlike the
    // lookups and the components of isPackageVisible and isVisible, so system apps are left out of them too; a package
    // the user lets the app see (see isAllowedPackage) is kept like the app's own
    @SuppressWarnings("unused")
    public boolean isOwnPackage(String packageName) {
        if (packageName == null || packageName.equals(this.context.getPackageName()) ||
                isAllowedPackage(packageName))
            return true;
        // The lookup calls hooked methods, see isPackageVisible
        XCore.enterService();
        try {
            String[] own = this.context.getPackageManager().getPackagesForUid(getUid());
            return (own != null && Arrays.asList(own).contains(packageName));
        } finally {
            XCore.leaveService();
        }
    }

    // Whether the package manager tells the app about a package, which is installed for the user
    // and not hidden by the package visibility rules of Android, and it stays visible, see isVisible.
    // Not kept, the package can be installed or removed while the app runs.
    @SuppressWarnings("unused")
    public boolean isInstalledVisible(String packageName) {
        if (packageName == null)
            return false;
        if (packageName.equals(this.context.getPackageName()))
            return true;

        // The lookup calls hooked methods, see isPackageVisible
        XCore.enterService();
        try {
            return isVisible(Util.getApplicationInfo(this.context.getPackageManager(), packageName, 0));
        } catch (PackageManager.NameNotFoundException ignored) {
            return false;
        } finally {
            XCore.leaveService();
        }
    }

    // Runs a function of a script without the hooks of the app on this thread, for lookups of the script itself,
    // which hooks would else restrict and report as calls of the app; returns the first value the function returns
    @SuppressWarnings("unused")
    public LuaValue unhooked(LuaValue function) {
        XCore.enterService();
        try {
            return function.call();
        } finally {
            XCore.leaveService();
        }
    }

    // A copy of an intent of the app for a lookup of a script without the hooks, see unhooked: the package manager
    // runs methods of the intent, like resolveTypeIfNeeded, and writes it to a parcel with its selector, extras and
    // clip data, all of which can be of classes of the app, whose code would run without the hooks. The copy is made by
    // the copy constructor of Intent, which reads the fields only, with the flags and the selector, which the lookup
    // matches, without the extras and the clip data, which it does not; its type is resolved here, with the hooks, as the
    // provider of a content uri can be of the app itself and run in this thread. Null when that type stays unknown, which
    // the lookup would ask the provider for again.
    // shortcut: the original intent of component aliases (Android 13 and later) stays, which only the hidden
    // setOriginalIntent sets; clear it too if an app gets past the hidden API rules for that
    // shortcut: the provider of a content uri without a type in the intent is asked for the type once more here, and for
    // one which stays unknown once more by each lookup with the intent of the app (see best in package_resolve), which a
    // provider of the app itself can count; upgrade by passing the type the hooked call resolved, once a hook sees it
    @SuppressWarnings("unused")
    public Intent plainIntent(Intent intent) {
        Intent copy = new Intent(intent);
        for (Intent part = copy; part != null; part = part.getSelector()) {
            part.replaceExtras((Bundle) null);
            part.setClipData(null);
        }
        Uri data = copy.getData();
        String type = copy.resolveTypeIfNeeded(this.context.getContentResolver());
        if (type == null)
            return (data != null && ContentResolver.SCHEME_CONTENT.equals(data.getScheme()) ? null : copy);
        return copy.setDataAndType(data, type);
    }

    // A copy of the query arguments of a Bundle of the app for a query of a script without the hooks, see unhooked: the
    // query writes its Bundle to a parcel, where values of classes of the app, also in a nested Bundle, would run their
    // writeToParcel. The copy has the keys of ContentResolver (android:query-arg-) with their strings, arrays of strings
    // and ints, and null for values of other classes, which getString, getStringArray and getInt, all the provider of
    // Android 9 reads them with, answer for those too, while containsKey stays; later versions have arguments of other
    // types too, like QUERY_ARG_RELATED_URI, which the copy loses. Read here, with the hooks, from a
    // copy of the Bundle, since unparcelling one runs the creators of its values and the app's own stays as it was;
    // unlike those getters, instanceof logs no warning with a stack trace for a value of another class.
    @SuppressWarnings({"unused", "deprecation"})
    public Bundle plainQueryArgs(Bundle bundle) {
        if (bundle == null)
            return null;
        Bundle from = new Bundle(bundle);
        Bundle copy = new Bundle();
        for (String key : from.keySet()) {
            if (key == null || !key.startsWith("android:query-arg-"))
                continue;
            Object value = from.get(key);
            if (value instanceof String[])
                copy.putStringArray(key, (String[]) value);
            else if (value instanceof Integer)
                copy.putInt(key, (Integer) value);
            else
                copy.putString(key, value instanceof String ? (String) value : null);
        }
        return copy;
    }

    // Also packages which only some flags of hooked calls find: hidden, archived, uninstalled with data kept
    // and, before Android 16, of another user (profile); and system packages which are not installed for the user
    private static PackageInfo getPackageInfo(PackageManager pm, String packageName)
            throws PackageManager.NameNotFoundException {
        long flags = PackageManager.MATCH_UNINSTALLED_PACKAGES;
        if (Util.SDK >= Build.VERSION_CODES.Q)
            flags |= PackageManager.MATCH_APEX;
        if (Util.SDK >= Build.VERSION_CODES.VANILLA_ICE_CREAM)
            flags |= PackageManager.MATCH_ARCHIVED_PACKAGES;
        return Util.getPackageInfo(pm, packageName, flags);
    }

    // A value for the log of debug builds: its toString can be hooked, like NetworkInfo.toString,
    // and must not run the scripts as if the app called it
    private static String text(Object value) {
        XCore.enterService();
        try {
            return String.valueOf(value);
        } finally {
            XCore.leaveService();
        }
    }

    @SuppressWarnings("unused")
    public Throwable getException() {
        Throwable ex = (this.field == null ? this.param.getThrowable() : null);
        if (BuildConfig.DEBUG)
            Log.i(TAG, "Get " + this.getPackageName() + ":" + this.getUid() + " exception=" + ex);
        return ex;
    }

    @SuppressWarnings("unused")
    public Object getResult() throws Throwable {
        Object result = (this.field == null ? this.param.getResult() : this.field.get(null));
        if (BuildConfig.DEBUG)
            Log.i(TAG, "Get " + this.getPackageName() + ":" + this.getUid() + " result=" + text(result));
        return result;
    }

    @SuppressWarnings("unused")
    public void setResult(Object result) throws Throwable {
        if (BuildConfig.DEBUG)
            Log.i(TAG, "Set " + this.getPackageName() + ":" + this.getUid() +
                    " result=" + text(result) + " return=" + this.returnType);
        // A throwable is thrown instead of returned, a constructor has no return type
        if (this.returnType != null && !(result instanceof Throwable))
            result = checkValue(this.returnType, result, this.field == null ? this.param.getResult() : null, "return");

        if (this.field == null)
            if (result instanceof Throwable)
                this.param.setThrowable(withoutHookFrames((Throwable) result));
            else
                this.param.setResult(result);
        else if (result instanceof Throwable)
            // Reading a field cannot throw
            throw new IllegalArgumentException("Expected field " + this.returnType + " got " + result.getClass());
        else
            try {
                this.field.set(null, result);
            } catch (IllegalAccessException ignored) {
                setFinalField(this.field, result);
            }
    }

    // The frames of the hook which made a throwable of a script: of Doppel, LuaJ and the hook frameworks whose names are
    // not obfuscated, and of the reflection which luajava makes it by
    private static final String[] HOOK_FRAMES = {"eu.faircode.xlua.", "org.luaj.",
            "io.github.libxposed.", "org.lsposed.", "org.matrix.vector."};
    private static final String[] REFLECTION_FRAMES = {"java.lang.reflect.", "jdk.internal.reflect.", "sun.reflect."};

    // A throwable a script makes records the frames of the script, the engine and the hook framework when it is made,
    // which name LuaJ and Doppel; the app gets it, also its causes and suppressed ones, without them, like with the frames
    // of the hooked method down, and a throwable with only frames of its own, like the copy of package_probe, as it is.
    // shortcut: the frames Android has above the caller, like the native libcore.io.Linux.open of an ErrnoException, stay
    // missing, the hooker frame and obfuscated frames of the framework stay, and frames of the app's own classes in the
    // packages of the frameworks go too, upgrade when apps compare them.
    static Throwable withoutHookFrames(Throwable ex) {
        for (Throwable each : Util.withCauses(ex)) {
            StackTraceElement[] frames = each.getStackTrace();
            StackTraceElement[] kept = withoutHookFrames(frames);
            if (kept.length != frames.length)
                each.setStackTrace(kept);
        }
        return ex;
    }

    // Without the frames of the hook, and the frames of reflection right above them, which made the throwable, like
    // Constructor.newInstance; the reflection of the app, like Method.invoke calling the hooked method, stays
    static StackTraceElement[] withoutHookFrames(StackTraceElement[] frames) {
        List<StackTraceElement> kept = new ArrayList<>();
        boolean hookBelow = false;
        for (int i = frames.length - 1; i >= 0; i--) {
            String name = frames[i].getClassName();
            if (startsWith(name, HOOK_FRAMES) || (hookBelow && startsWith(name, REFLECTION_FRAMES)))
                hookBelow = true;
            else {
                hookBelow = false;
                kept.add(frames[i]);
            }
        }
        Collections.reverse(kept);
        return kept.toArray(new StackTraceElement[0]);
    }

    private static boolean startsWith(String name, String[] prefixes) {
        for (String prefix : prefixes)
            if (name.startsWith(prefix))
                return true;
        return false;
    }

    // The message of an exception, like of one without a constructor with a message (see package_probe): a private field
    // of Throwable, which LuaJ does not see on a subclass; Android lets every app set it by reflection (unsupported API)
    @SuppressWarnings("unused")
    @SuppressLint("DiscouragedPrivateApi")
    public void setMessage(Throwable ex, String message) throws Throwable {
        Field field = Throwable.class.getDeclaredField("detailMessage");
        field.setAccessible(true);
        field.set(ex, message);
    }

    // Android 17 refuses reflection on static final fields for apps targeting it, their memory stays writable
    @SuppressLint("DiscouragedPrivateApi")
    static void setFinalField(Field field, Object value) throws Exception {
        // Initializing the class later would overwrite the value
        field.get(null);
        Class<?> type = field.getType();
        String put = "put" + (type.isPrimitive()
                ? Character.toUpperCase(type.getName().charAt(0)) + type.getName().substring(1)
                : "Object");
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        Field instance = unsafe.getDeclaredField("theUnsafe");
        instance.setAccessible(true);
        int offset = (int) Field.class.getMethod("getOffset").invoke(field);
        unsafe.getMethod(put, Object.class, long.class, type.isPrimitive() ? type : Object.class)
                .invoke(instance.get(null), field.getDeclaringClass(), (long) offset, value);
    }

    // Whether the file the hooked method opens, its first argument, is a file, also by another path: relative to the
    // root, which apps run in, with // or /./, by the links of /proc to the root, like /proc/self/root/proc/meminfo,
    // and by other links, like the file system resolves them
    @SuppressWarnings("unused")
    public boolean opens(String file) {
        Object path = getArgument(0);
        return (path != null && isPath(path.toString(), file));
    }

    static boolean isPath(String path, String file) {
        return (plainPath("/" + path).equals(file) || file.equals(canonicalPath(path)));
    }

    // The path a path leads to by its links, like the file system resolves them, null when it cannot be resolved; without
    // the hooks of the app, which give the canonical path of a hidden file as of one which does not exist. Android
    // disables the caches of canonical paths, so it reports no disk read to StrictMode (AOSP UnixFileSystem.canonicalize of
    // Android 9 to 17), unless the system property sun.io.useCanonCaches turns them on. Each call is one real realpath;
    // from Android 15 canonicalize0 is a Java method which asks the compatibility framework first.
    static String canonicalPath(String path) {
        XCore.enterService();
        try {
            return new File(path).getCanonicalPath();
        } catch (IOException ignored) {
            return null;
        } finally {
            XCore.leaveService();
        }
    }

    // See plainPath, compiled once: the filters of several hooks run it for one call of the app, before and after it
    private static final Pattern DOT_FOLDERS = Pattern.compile("/(\\./)+");
    private static final Pattern DOUBLE_SLASHES = Pattern.compile("//+");
    private static final Pattern DOT_AT_END = Pattern.compile("/\\.$");
    private static final Pattern LINK_TO_ROOT = Pattern.compile("^/proc/[\\w-]+/(task/\\d+/)?(root|cwd)/");
    private static final Pattern LINK_TO_ROOT_ITSELF = Pattern.compile("^/proc/[\\w-]+/(task/\\d+/)?(root|cwd)$");

    // An absolute path without // and /./, also at the end, and without a link of /proc to the root, also of the working
    // directory, which is the root for apps, like the file system reads it, see isPath and the filters of XCore; the
    // path itself without any of them, checked first, since the filters run for every call
    static String plainPath(String path) {
        if (!path.contains("/.") && !path.contains("//") && !path.contains("/root/") && !path.contains("/cwd/") &&
                !path.endsWith("/root") && !path.endsWith("/cwd"))
            return path;
        String plain = DOT_FOLDERS.matcher(path).replaceAll("/");
        plain = DOUBLE_SLASHES.matcher(plain).replaceAll("/");
        plain = DOT_AT_END.matcher(plain).replaceFirst("");
        // Also the link of a thread (/proc/self/task/123/root/) and links after each other, which lead to the root too
        for (String rooted = null; !plain.equals(rooted); )
            plain = LINK_TO_ROOT.matcher(rooted = plain).replaceFirst("/");
        // The link itself, like /proc/self/root, is the root
        if (LINK_TO_ROOT_ITSELF.matcher(plain).matches())
            plain = "/";
        return (plain.isEmpty() ? "/" : plain);
    }

    // The text of the file the hooked method opened, like a file of /proc, of which it returned the descriptor
    // or its number, like java.nio opens files; the app still reads it from the start
    @SuppressWarnings("unused")
    public String getFileText() throws Throwable {
        return new String(getFileBytes(), StandardCharsets.UTF_8);
    }

    private byte[] getFileBytes() throws Throwable {
        Object result = this.param.getResult();
        // Quietly, since the reads of Doppel are no disk reads of the app (see quietly)
        byte[] bytes = quietly(() -> {
            if (result instanceof Integer)
                // A descriptor of its own, which the reading does not move, like the one of the app
                try (ParcelFileDescriptor pfd = ParcelFileDescriptor.fromFd((Integer) result)) {
                    return readBytes(pfd.getFileDescriptor());
                }
            return readBytes((FileDescriptor) result);
        });
        this.fileLength = bytes.length;
        return bytes;
    }

    private static byte[] readBytes(FileDescriptor fd) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int n = Os.pread(fd, buffer, 0, buffer.length, 0); n > 0;
             n = Os.pread(fd, buffer, 0, buffer.length, bytes.size()))
            bytes.write(buffer, 0, n);
        return bytes.toByteArray();
    }

    // The app reads the text instead of the file the hooked method opened, without a file being kept:
    // the method returns a file in memory, or before Android 11 a removed file or a pipe (see oldFile), of which the app
    // cannot tell the contents of the file apart, nor but for a pipe by the hooks of faked_files its stat, size and link
    // (see unfakeFile); the fake takes the number of the file which was opened, which is closed (see renumbered), also for
    // java.nio, which gets the number of a descriptor.
    @SuppressWarnings("unused")
    public void setFileText(String text) throws Throwable {
        setFileBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    private void setFileBytes(byte[] bytes) throws Throwable {
        Object opened = this.param.getResult();
        // Like of a call which failed, whose exception the app gets then
        if (opened == null)
            throw new IllegalStateException("No file opened");
        FileDescriptor fake = quietly(() -> newFile(opened, bytes));
        boolean given = false;
        try {
            try {
                long read = (this.fileLength < 0 ? getFileBytes().length : this.fileLength);
                quietly(() -> addFaked(opened, fake, read, bytes.length));
            } catch (Throwable ignored) {
                // The app still reads the text, only the descriptor tells the fake apart, like before
            }
            if (quietly(() -> renumbered(opened, fake)))
                return;
            if (opened instanceof Integer) {
                this.param.setResult(ParcelFileDescriptor.dup(fake).detachFd());
                ParcelFileDescriptor.adoptFd((Integer) opened).close();
            } else {
                given = true;
                this.param.setResult(fake);
                Os.close((FileDescriptor) opened);
            }
        } finally {
            if (!given)
                Os.close(fake);
        }
    }

    // The fake in place of the file opened (dup2, which closes that), with its number and its flags, like close-on-exec,
    // which dup2 clears, so the next file the app opens gets the number it would without the fake, the next free one;
    // false when the number cannot be read or moved, then the fake keeps a number of its own, like before.
    // shortcut: a fake in memory is open for reading and writing (a write succeeds, and the native fcntl F_GETFL and
    // /proc/self/fdinfo tell it, while Os.fcntlInt answers read-only, see unfaked), since reopening it read-only by
    // /proc/self/fd needs the SELinux open permission of the files in memory of apps; native code can map a fake but a
    // pipe, and /proc/self/fdinfo tells the inode of each; upgrade when apps check how a file of /proc is open natively.
    // NewApi: Os.fcntlInt is hidden on Android 9 and 10, which refuse it to apps but not to a module, whose code the
    // frameworks make trusted; where one does not, the call fails to link before anything changed.
    @SuppressLint("NewApi")
    private static boolean renumbered(Object opened, FileDescriptor fake) throws Exception {
        int flags;
        FileDescriptor replaced;
        try {
            int number;
            if (opened instanceof Integer) {
                number = (Integer) opened;
                // A descriptor object for the number, given back without closing it
                ParcelFileDescriptor pfd = ParcelFileDescriptor.adoptFd(number);
                try {
                    flags = Os.fcntlInt(pfd.getFileDescriptor(), OsConstants.F_GETFD, 0);
                } finally {
                    pfd.detachFd();
                }
            } else {
                Method getInt = descriptorNumber();
                if (getInt == null)
                    return false;
                number = (int) getInt.invoke(opened);
                flags = Os.fcntlInt((FileDescriptor) opened, OsConstants.F_GETFD, 0);
            }
            replaced = Os.dup2(fake, number);
        } catch (Exception | LinkageError ex) {
            // Nothing changed, the descriptors are as they were
            XLog.w(TAG, "Renumber: " + ex);
            return false;
        }
        if (flags != 0)
            Os.fcntlInt(replaced, OsConstants.F_SETFD, flags);
        return true;
    }

    // The hidden FileDescriptor.getInt$, found by listing the methods, which Android does not report as a use of a hidden
    // API (see storage_times); null without it, like in the tests
    private static volatile Method descriptorNumber;
    private static volatile boolean descriptorNumberKnown = false;

    private static Method descriptorNumber() {
        if (!descriptorNumberKnown) {
            for (Method method : FileDescriptor.class.getDeclaredMethods())
                if (method.getName().equals("getInt$") && method.getParameterTypes().length == 0)
                    descriptorNumber = method;
            descriptorNumberKnown = true;
        }
        return descriptorNumber;
    }

    // The fake with the text: a file in memory, before Android 11 a removed file of the app or a pipe (see oldFile)
    private FileDescriptor newFile(Object opened, byte[] bytes) throws Exception {
        if (Util.SDK < Build.VERSION_CODES.R)
            return oldFile(cacheFolder(this.context), bytes, sameSize(opened, bytes.length));
        FileDescriptor fake = Os.memfd_create("file", OsConstants.MFD_CLOEXEC);
        try {
            writeAll(fake, bytes);
            Os.lseek(fake, 0, OsConstants.SEEK_SET);
        } catch (Throwable ex) {
            Os.close(fake);
            throw ex;
        }
        return fake;
    }

    // The cache folder of the app, null for system server, whose package has no folder of its own (RuntimeException)
    static File cacheFolder(Context context) {
        try {
            return context.getCacheDir();
        } catch (RuntimeException ex) {
            XLog.w(TAG, "Cache folder: " + ex);
            return null;
        }
    }

    // Whether the hooked method opened a regular file as long as the text, like a feature file of the system padded to
    // its length, unlike the files of /proc, which have no length
    private static boolean sameSize(Object opened, int length) throws Exception {
        if (length == 0)
            return false;
        if (opened instanceof Integer)
            try (ParcelFileDescriptor pfd = ParcelFileDescriptor.fromFd((Integer) opened)) {
                return sameSize(pfd.getFileDescriptor(), length);
            }
        StructStat stat = Os.fstat((FileDescriptor) opened);
        return OsConstants.S_ISREG(stat.st_mode) && stat.st_size == length;
    }

    // The files setFileBytes made, by the device, inode and change time of each, also of their copies (dup), with what
    // the app would learn of the file each replaced, see unfakeFile; the change time keeps a file which gets the inode of
    // a removed fake apart. Not the pipes oldFile makes before Android 11 when it can make no file: FileUtils.copy copies
    // a file with sendfile and a pipe with splice, so a pipe with the stat of a file would fail; its removed files are
    // files like the ones they replace. shortcut: a fake still open after FAKED_MAX later ones answers like a fake again,
    // upgrade when apps keep faked files open that long.
    static final int FAKED_MAX = 256;
    static final Map<String, Faked> fakedFiles = Collections.synchronizedMap(
            new LinkedHashMap<String, Faked>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Faked> eldest) {
                    return (size() > FAKED_MAX);
                }
            });

    static final class Faked {
        final StructStat stat;
        final long size;
        final String path;
        final String link;

        // The stat of the file replaced with the size it tells, the link of its descriptor in /proc/self/fd
        // and the link of the fake there
        Faked(StructStat stat, long size, String path, String link) {
            this.stat = stat;
            this.size = size;
            this.path = path;
            this.link = link;
        }

        // A new stat for each call, like fstat makes
        StructStat newStat() {
            StructStat s = this.stat;
            return new StructStat(s.st_dev, s.st_ino, s.st_mode, s.st_nlink, s.st_uid, s.st_gid, s.st_rdev, this.size,
                    newTime(s.st_atim), newTime(s.st_mtim), newTime(s.st_ctim), s.st_blksize, s.st_blocks);
        }

        private static StructTimespec newTime(StructTimespec time) {
            return new StructTimespec(time.tv_sec, time.tv_nsec);
        }
    }

    static String fakedKey(long device, long inode, long changed, long changedNanos) {
        return device + ":" + inode + ":" + changed + "." + changedNanos;
    }

    private static String fakedKey(StructStat stat) {
        return fakedKey(stat.st_dev, stat.st_ino, stat.st_ctim.tv_sec, stat.st_ctim.tv_nsec);
    }

    // The size a file tells: one of /proc 0 and of /sys a page, whatever their text; other files their length,
    // which the fake has then
    static long sizeOf(long size, long read, long length) {
        return (size == read ? length : size);
    }

    // Like FileInputStream.available of Android for a file: FIONREAD, the size the file tells less the position,
    // which the kernel gives as an int, and none past the end
    static int available(long size, long at) {
        return Math.max(0, (int) (size - at));
    }

    // The file the app opened, the descriptor or its number, before it is closed, and the fake replacing it, but a pipe
    private static Void addFaked(Object opened, FileDescriptor fake, long read, long length) throws Exception {
        StructStat faked = Os.fstat(fake);
        if (!OsConstants.S_ISREG(faked.st_mode))
            return null;
        String link;
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.dup(fake)) {
            link = Os.readlink("/proc/self/fd/" + pfd.getFd());
        }
        try (ParcelFileDescriptor pfd = (opened instanceof Integer ? ParcelFileDescriptor.fromFd((Integer) opened) :
                ParcelFileDescriptor.dup((FileDescriptor) opened))) {
            StructStat stat = Os.fstat(pfd.getFileDescriptor());
            String path = Os.readlink("/proc/self/fd/" + pfd.getFd());
            addFaked(fakedKey(stat), new Faked(stat, stat.st_size, path, null), fakedKey(faked), link, read, length);
        }
        return null;
    }

    // A fake by its key and link, with what the app would learn of the file opened, by the key of that file; a fake of an
    // earlier hook of the same open, like of another property of the same property area, stands for the file it replaced
    static void addFaked(String openedKey, Faked opened, String fakeKey, String link, long read, long length) {
        Faked was = fakedFiles.remove(openedKey);
        if (was == null)
            was = opened;
        fakedFiles.put(fakeKey, new Faked(was.stat, sizeOf(was.size, read, length), was.path, link));
    }

    // The answers about a descriptor of setFileBytes like about the file it replaced: its stat (Os.fstat), the bytes left
    // to read (FileInputStream.available), its length (RandomAccessFile.length), the size of a FileChannel
    // (FileDispatcherImpl.size), its access mode (Os.fcntlInt F_GETFL) and its link in /proc/self/fd, also by /dev/fd and
    // java.nio (readlink), and the stat, length and modification time by that link (BlockGuardOs.stat,
    // UnixFileSystem.getLength and getLastModifiedTime); whether the hooked method answered about one
    @SuppressWarnings("unused")
    public boolean unfakeFile() throws Throwable {
        Object result = this.param.getResult();
        if (result == null || fakedFiles.isEmpty())
            return false;
        Object answer;
        if (result instanceof StructStat) {
            // The stat tells itself which file it is of
            Faked faked = fakedFiles.get(fakedKey((StructStat) result));
            answer = (faked == null ? null : faked.newStat());
        } else
            answer = quietly(() -> unfaked(this.param, result, XParam::keyOf));
        if (answer == null)
            return false;
        setResult(answer);
        return true;
    }

    // The key of a descriptor or of a path by its stat, see fakedKey; the tests have their own, Android stubs have no stat
    interface Keys {
        String of(Object file) throws ErrnoException;
    }

    private static String keyOf(Object file) throws ErrnoException {
        return fakedKey(file instanceof String ? Os.stat((String) file) : Os.fstat((FileDescriptor) file));
    }

    // The answer of the hooked method about the file a fake replaced, null when it answered about no fake
    static Object unfaked(XCall call, Object result, Keys keys) throws Exception {
        String name = call.method.getName();
        Object file;
        switch (name) {
            case "available":
                file = ((FileInputStream) call.thisObject).getFD();
                break;
            case "length":
                file = ((RandomAccessFile) call.thisObject).getFD();
                break;
            case "size":
                file = call.args[0];
                break;
            case "getLength":
            case "getLastModifiedTime":
                file = ((File) call.args[0]).getPath();
                break;
            case "readlink":
                file = call.args[0].toString();
                break;
            case "fcntlInt":
                // Only the status flags with the access mode (F_GETFL)
                if (!Integer.valueOf(F_GETFL).equals(call.args[1]))
                    return null;
                file = call.args[0];
                break;
            default:
                return null;
        }
        Faked faked;
        try {
            faked = fakedFiles.get(keys.of(file));
        } catch (ErrnoException ignored) {
            // A path which leads to no file, like a link of the app to a file which does not exist
            return null;
        }
        if (faked == null)
            return null;
        if (name.equals("available"))
            return available(faked.size, Os.lseek((FileDescriptor) file, 0, OsConstants.SEEK_CUR));
        if (name.equals("readlink")) {
            String link = (result instanceof byte[] ? new String((byte[]) result, StandardCharsets.UTF_8) : (String) result);
            // Not a link of the app to the link of the descriptor, which leads to the fake too
            return (faked.link.equals(link) ? faked.path : null);
        }
        if (name.equals("getLastModifiedTime"))
            return lastModified(faked.stat, (Long) result);
        if (name.equals("fcntlInt")) {
            // Read-only, like the file replaced: the files the scripts fake are ones apps can read, not write
            int flags = ((Integer) result & ~O_ACCMODE) | O_RDONLY;
            return (flags == (Integer) result ? null : flags);
        }
        return faked.size;
    }

    // The command and the access mode of fcntl, the same on every ABI of Linux; OsConstants has them only on a device
    private static final int F_GETFL = 3;
    private static final int O_ACCMODE = 3;
    private static final int O_RDONLY = 0;

    // Like File.lastModified of the file replaced: its modification time in whole seconds, like libcore up to Android 13,
    // or to the millisecond, like libcore of Android 14, which updates of the ART module may bring to Android 12 and 13,
    // as the hooked call about the fake tells (AOSP UnixFileSystem_md.c, getLastModifiedTime0). shortcut: on Android 12
    // and 13 with the newer libcore a fake changed in the first millisecond of a second gives whole seconds, one in a
    // thousand, upgrade when that matters.
    static long lastModified(StructStat stat, long result) {
        long millis = stat.st_mtime * 1000;
        boolean exact = (Util.SDK >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE || result % 1000 != 0);
        return (exact ? millis + stat.st_mtim.tv_nsec / 1000000 : millis);
    }

    // Os calls of Doppel itself about a file of the app or making a fake: without the hooks, which would take them for
    // calls of the app, and without reports of disk reads and writes to StrictMode (allowThreadDiskWrites allows both),
    // which the hooked call of the app does not make
    private static <T> T quietly(Callable<T> call) throws Exception {
        StrictMode.ThreadPolicy policy = StrictMode.allowThreadDiskWrites();
        XCore.enterService();
        try {
            return call.call();
        } finally {
            XCore.leaveService();
            StrictMode.setThreadPolicy(policy);
        }
    }

    // Before Android 11, without files in memory: a file of the app which is removed right away and opened read-only
    // like the file it replaces. It is a regular file like that one and like the files in memory of Android 11, so seek
    // works and faked_files answers its stat, size and link like those of the file replaced. A pipe, which holds at least
    // a page without a reader, shows itself by the FIFO of fstat, by available (FIONREAD, AOSP libcore
    // FileInputStream.c), by its link pipe:[n] and by ESPIPE of RandomAccessFile.seek; it is used only when no file can
    // be made, like in a cache folder which is missing, since getCacheDir gives the folder also when it cannot make it
    // (AOSP ContextImpl), and only for a text it holds which is not the text of a regular file as long as the file (see
    // sameSize), of which fstat would give a FIFO of no length. shortcut: the removed file shows in the cache folder
    // while it is written, to a listing or a FileObserver of the app, and a pipe answers like a pipe, upgrade when apps
    // watch their cache folder or read faked files where they cannot make one.
    static FileDescriptor oldFile(File folder, byte[] bytes, boolean sameSize) throws Exception {
        try {
            if (folder == null)
                throw new IllegalArgumentException("Text of " + bytes.length + " bytes without a cache folder");
            File file = File.createTempFile("file", null, folder);
            try {
                FileDescriptor write = Os.open(file.getPath(), OsConstants.O_WRONLY | OsConstants.O_CLOEXEC, 0);
                try {
                    writeAll(write, bytes);
                } finally {
                    Os.close(write);
                }
                return Os.open(file.getPath(), OsConstants.O_RDONLY | OsConstants.O_CLOEXEC, 0);
            } finally {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        } catch (Exception ex) {
            if (bytes.length > 4096 || sameSize)
                throw ex;
        }
        FileDescriptor[] pipe = Os.pipe();
        try {
            writeAll(pipe[1], bytes);
        } catch (Throwable ex) {
            Os.close(pipe[0]);
            throw ex;
        } finally {
            Os.close(pipe[1]);
        }
        return pipe[0];
    }

    // A write can write fewer bytes than asked
    private static void writeAll(FileDescriptor fd, byte[] bytes) throws Exception {
        for (int at = 0; at < bytes.length; )
            at += Os.write(fd, bytes, at, bytes.length - at);
    }

    // A property area the hooked method opened, a file of /dev/__properties__ which bionic maps in each process to read
    // the system properties and which apps may read as a file too, with the values of properties replaced, read and
    // written once; the old value of each, null when the method failed, the file is no property area or does not have
    // the property, its value is empty, or nothing changed. shortcut: native code reads the areas bionic
    // mapped, which keep the real values, upgrade when native code is hooked.
    @SuppressWarnings("unused")
    public String[] setPropertyValues(String[] names, String[] values) throws Throwable {
        String[] olds = new String[names.length];
        if (this.param.getThrowable() != null || this.param.getResult() == null)
            return olds;
        byte[] real = getFileBytes();
        byte[] area = real.clone();
        boolean backup = (Util.SDK >= Build.VERSION_CODES.R);
        for (int i = 0; i < names.length; i++)
            olds[i] = replaceProperty(area, names[i], values[i], backup);
        // Also when only bytes of an older value were left
        if (!Arrays.equals(real, area))
            setFileBytes(area);
        return olds;
    }

    // The names and values of the properties of the property area the hooked method opened, each name followed by its
    // value, so a script can fake properties it knows by a pattern of their names with setPropertyValues, also the long
    // values, which only ro. properties have; none when the method failed or the file is no property area
    @SuppressWarnings("unused")
    public String[] getProperties() throws Throwable {
        if (this.param.getThrowable() != null || this.param.getResult() == null)
            return new String[0];
        return listProperties(getFileBytes());
    }

    // The properties of the bytes of a property area, by the nodes of the trie (see replaceProperty): a node which ends a
    // property has its offset, and a property has its whole name after its value; at most as many nodes as fit
    static String[] listProperties(byte[] area) {
        ByteBuffer buffer = ByteBuffer.wrap(area).order(ByteOrder.nativeOrder());
        List<String> properties = new ArrayList<>();
        try {
            if (buffer.getInt(8) != AREA_MAGIC || buffer.getInt(12) != AREA_VERSION)
                return new String[0];
            Deque<Integer> nodes = new ArrayDeque<>();
            nodes.push(0);
            for (int steps = 0; !nodes.isEmpty() && steps <= area.length / NODE_PART; steps++) {
                int at = AREA_DATA + nodes.pop();
                int offset = buffer.getInt(at + 4);
                if (offset != 0) {
                    int info = AREA_DATA + offset;
                    int serial = buffer.getInt(info);
                    int name = info + 4 + VALUE_MAX;
                    int end = name;
                    while (area[end] != 0)
                        end++;
                    properties.add(new String(area, name, end - name, StandardCharsets.UTF_8));
                    if ((serial & LONG_VALUE) == 0)
                        properties.add(new String(area, info + 4, Math.min(serial >>> 24, VALUE_MAX - 1), StandardCharsets.UTF_8));
                    else {
                        int value = info + buffer.getInt(info + 4 + LONG_ERROR);
                        int stop = value;
                        while (area[stop] != 0)
                            stop++;
                        properties.add(new String(area, value, stop - value, StandardCharsets.UTF_8));
                    }
                }
                // The siblings before and after the node and its children
                for (int link = 8; link <= 16; link += 4)
                    if (buffer.getInt(at + link) != 0)
                        nodes.push(buffer.getInt(at + link));
            }
        } catch (IndexOutOfBoundsException ignored) {
            return new String[0];
        }
        return properties.toArray(new String[0]);
    }

    // The layout of a property area (bionic system_properties/prop_area.h and prop_info.h, the same on Android 9 to 17,
    // but for the dirty backup area, which only Android 11 and later have, see replaceProperty): a header of 128 bytes
    // with the magic and the version, then the data, to which all offsets point. The data starts
    // with the root of a trie of the parts of the names between the dots: each node has the length of its part, the
    // offset of the property it ends, of its siblings before and after it in a binary tree, and of the tree of its
    // children, then the part. A property has a serial, with the length of its value in the top byte, then the value.
    // A value of 92 bytes or more, which only ro. properties have, like a long ro.build.fingerprint, is elsewhere in the
    // data: the serial has the flag of a long value, and the place of the value has an error message of 56 bytes, then the
    // offset of the value from the property. The first int of the header is how much of the data is used.
    // From later releases of Android 14 the folder appcompat_override of /dev/__properties__ has areas of this layout too,
    // which the hooks of opening files fake like the others.
    private static final int AREA_MAGIC = 0x504f5250;
    private static final int AREA_VERSION = 0xfc6ed0ab;
    private static final int AREA_DATA = 128;
    private static final int NODE_PART = 20;
    private static final int VALUE_MAX = 92;
    private static final int LONG_VALUE = 1 << 16;
    private static final int LONG_ERROR = 56;
    private static final byte[] LONG_MESSAGE =
            "Must use __system_property_read_callback() to read".getBytes(StandardCharsets.UTF_8);

    // Replaces the value of a property in the bytes of a property area like Android sets it, also its length in the
    // serial, without the bytes of an older, longer value after it, which Android leaves there, also after a value which is
    // empty now and stays so. From Android 11 a copy of the value before the last change of a property of the area follows
    // the root (the dirty backup area), which is the fake value too when there is one, so no older value is left. A long
    // value with a fake which is not becomes a value in place, like Android keeps a value of that length, a long fake is
    // written over a long value, and one which does not fit there, like of a build whose type has a longer name, goes to the
    // end of the data. The old value, null as for setPropertyValues, or when the area has no room left.
    static String replaceProperty(byte[] area, String name, String value, boolean backup) {
        ByteBuffer buffer = ByteBuffer.wrap(area).order(ByteOrder.nativeOrder());
        try {
            if (buffer.getInt(8) != AREA_MAGIC || buffer.getInt(12) != AREA_VERSION)
                return null;
            int node = 0;
            for (String part : name.split("\\.", -1)) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                node = buffer.getInt(AREA_DATA + node + 16);
                // Like bionic compares parts: shorter first, else by their bytes; at most as many steps as nodes fit
                for (int steps = 0; node != 0; steps++) {
                    int at = AREA_DATA + node;
                    int length = buffer.getInt(at);
                    int order = (bytes.length != length ? Integer.compare(bytes.length, length) :
                            compareBytes(bytes, area, at + NODE_PART));
                    if (order == 0)
                        break;
                    if (steps > area.length / NODE_PART)
                        return null;
                    node = buffer.getInt(at + (order < 0 ? 8 : 12));
                }
                if (node == 0)
                    return null;
            }
            int offset = buffer.getInt(AREA_DATA + node + 4);
            if (offset == 0)
                return null;
            int info = AREA_DATA + offset;
            int serial = buffer.getInt(info);
            boolean isLong = ((serial & LONG_VALUE) != 0);
            int at = info + 4 + (isLong ? buffer.getInt(info + 4 + LONG_ERROR) - 4 : 0);
            int end = at;
            if (!isLong)
                end += serial >>> 24;
            else
                while (area[end] != 0)
                    end++;
            if (!isLong && end - at >= VALUE_MAX)
                return null;
            String old = new String(area, at, end - at, StandardCharsets.UTF_8);
            byte[] fake = (old.isEmpty() ? new byte[0] : value.getBytes(StandardCharsets.UTF_8));

            int flags = serial & 0xffffff;
            if (fake.length < VALUE_MAX) {
                if (isLong)
                    Arrays.fill(area, at, end, (byte) 0);
                Arrays.fill(area, info + 4, info + 4 + VALUE_MAX, (byte) 0);
                System.arraycopy(fake, 0, area, info + 4, fake.length);
                buffer.putInt(info, (fake.length << 24) | (flags & ~LONG_VALUE));
            } else if (isLong && fake.length <= end - at) {
                Arrays.fill(area, at, end, (byte) 0);
                System.arraycopy(fake, 0, area, at, fake.length);
            } else {
                int used = buffer.getInt(0);
                int size = (fake.length + 1 + 3) & ~3;
                if (used <= 0 || used > area.length - AREA_DATA - size)
                    return null;
                Arrays.fill(area, at, end, (byte) 0);
                Arrays.fill(area, info + 4, info + 4 + VALUE_MAX, (byte) 0);
                System.arraycopy(LONG_MESSAGE, 0, area, info + 4, LONG_MESSAGE.length);
                buffer.putInt(info, (LONG_MESSAGE.length << 24) | flags | LONG_VALUE);
                System.arraycopy(fake, 0, area, AREA_DATA + used, fake.length);
                buffer.putInt(info + 4 + LONG_ERROR, AREA_DATA + used - info);
                buffer.putInt(0, used + size);
            }
            if (backup) {
                int copy = AREA_DATA + NODE_PART;
                boolean dirty = (area[copy] != 0);
                Arrays.fill(area, copy, copy + VALUE_MAX, (byte) 0);
                if (dirty && fake.length < VALUE_MAX)
                    System.arraycopy(fake, 0, area, copy, fake.length);
            }
            return (old.isEmpty() || old.equals(value) ? null : old);
        } catch (IndexOutOfBoundsException ignored) {
            return null;
        }
    }

    // Like strncmp, which compares bytes without a sign
    private static int compareBytes(byte[] part, byte[] area, int at) {
        for (int i = 0; i < part.length; i++)
            if (part[i] != area[at + i])
                return Integer.compare(part[i] & 0xff, area[at + i] & 0xff);
        return 0;
    }

    // The text of a file like the app reads it, with its hooks of opening files, like of /proc/meminfo;
    // null when the app cannot read it
    @SuppressWarnings("unused")
    public String readFile(String path) {
        try (InputStream is = new FileInputStream(path)) {
            return Util.readText(is);
        } catch (Throwable ignored) {
            return null;
        }
    }

    // A random looking UUID, the same for the same seed, like a UUID of the kernel (version 4),
    // of which the seed cannot be told
    @SuppressWarnings("unused")
    public String uuidOf(String seed) throws Throwable {
        return uuid(seed);
    }

    static String uuid(String seed) throws Throwable {
        ByteBuffer hash = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256")
                .digest(seed.getBytes(StandardCharsets.UTF_8)));
        long msb = (hash.getLong() & ~0xf000L) | 0x4000L;
        long lsb = (hash.getLong() & ~(0xc0L << 56)) | (0x80L << 56);
        return new UUID(msb, lsb).toString();
    }

    @SuppressWarnings("unused")
    public String getSetting(String name) {
        // The settings are read only, see XCore.hookPackage
        String value = this.settings.get(name);
        if (BuildConfig.DEBUG)
            Log.i(TAG, "Get setting " + this.getPackageName() + ":" + this.getUid() + " " + name + "=" + value);
        return value;
    }

    @SuppressWarnings("unused")
    public void putValue(String name, Object value, Object scope) {
        if (BuildConfig.DEBUG)
            Log.i(TAG, "Put value " + this.getPackageName() + ":" + this.getUid() + " " + name + "=" + text(value) + " @" + text(scope));
        Object key = (scope == null ? NO_SCOPE : scope);
        synchronized (scopedValues) {
            for (Reference<?> gone; (gone = scopesGone.poll()) != null; )
                scopedValues.remove(gone);
            Map<String, Object> values = scopedValues.get(new Scope(key, null));
            if (values == null)
                scopedValues.put(new Scope(key, scopesGone), values = new HashMap<>());
            values.put(name, value);
        }
    }

    @SuppressWarnings("unused")
    public Object getValue(String name, Object scope) {
        Object value;
        synchronized (scopedValues) {
            Map<String, Object> values = scopedValues.get(new Scope(scope == null ? NO_SCOPE : scope, null));
            value = (values == null ? null : values.get(name));
        }
        if (BuildConfig.DEBUG)
            Log.i(TAG, "Get value " + this.getPackageName() + ":" + this.getUid() + " " + name + "=" + text(value) + " @" + text(scope));
        return value;
    }

    // An object as a scope of values: the same object, by identity, while it is there; a scope whose object is gone is
    // only itself, so it can be removed
    private static final class Scope extends WeakReference<Object> {
        private final int hash;

        Scope(Object scope, ReferenceQueue<Object> queue) {
            super(scope, queue);
            this.hash = System.identityHashCode(scope);
        }

        @Override
        public int hashCode() {
            return this.hash;
        }

        @Override
        public boolean equals(Object other) {
            Object scope;
            return (this == other ||
                    (other instanceof Scope && (scope = get()) != null && scope == ((Scope) other).get()));
        }
    }

    // The value converted to the type, of which it must be an instance; null for a primitive would crash the app,
    // a void method returns null. Where the type tells no class of numbers, like Object, a number takes the class of the
    // one it replaces, to which the app may cast it: Lua has numbers of one kind only.
    private static Object checkValue(Class<?> type, Object value, Object old, String what) {
        if (value == null) {
            if (type.isPrimitive() && type != void.class)
                throw new IllegalArgumentException("Expected " + what + " " + type + " got null");
            return null;
        }
        value = coerceValue(type, value);
        if (value instanceof Number && (old instanceof Number || old instanceof Character))
            value = coerceValue(old.getClass(), value);
        if (!boxType(type).isInstance(value))
            throw new IllegalArgumentException("Expected " + what + " " + type + " got " + value.getClass());
        return value;
    }

    private static Class<?> boxType(Class<?> type) {
        if (type == boolean.class)
            return Boolean.class;
        else if (type == byte.class)
            return Byte.class;
        else if (type == char.class)
            return Character.class;
        else if (type == short.class)
            return Short.class;
        else if (type == int.class)
            return Integer.class;
        else if (type == long.class)
            return Long.class;
        else if (type == float.class)
            return Float.class;
        else if (type == double.class)
            return Double.class;
        return type;
    }

    static Object coerceValue(Class<?> type, Object value) {
        // Lua numbers become an Integer, a Double, like 5000000000 for a long, or a Long when they are unchanged from Java;
        // whole numbers which fit are converted to the numeric type expected, also a boxed one, and to a char, which Lua has
        // as a number too
        if (Number.class.isAssignableFrom(type) || type == Character.class)
            type = MethodType.methodType(type).unwrap().returnType();
        if (value instanceof Number && type.isPrimitive()) {
            Number number = (Number) value;
            double d = number.doubleValue();
            if (double.class.equals(type))
                return d;
            else if (float.class.equals(type))
                return (float) d;
            else if (d == Math.rint(d)) {
                // The largest long is 2^63 as a double, which a Double cannot have
                if (long.class.equals(type) && (number instanceof Long || (d >= -0x1p63 && d < 0x1p63)))
                    return number.longValue();
                else if (int.class.equals(type) && d >= Integer.MIN_VALUE && d <= Integer.MAX_VALUE)
                    return number.intValue();
                else if (short.class.equals(type) && d >= Short.MIN_VALUE && d <= Short.MAX_VALUE)
                    return number.shortValue();
                else if (byte.class.equals(type) && d >= Byte.MIN_VALUE && d <= Byte.MAX_VALUE)
                    return number.byteValue();
                else if (char.class.equals(type) && d >= Character.MIN_VALUE && d <= Character.MAX_VALUE)
                    return (char) number.intValue();
            }
        } else if (value instanceof String && char.class.equals(type) && ((String) value).length() == 1)
            return ((String) value).charAt(0);
        else if (value instanceof String && int.class.equals(type))
            return Integer.parseInt((String) value);
        else if (value instanceof String && long.class.equals(type))
            return Long.parseLong((String) value);
        else if (value instanceof String && float.class.equals(type))
            return Float.parseFloat((String) value);
        else if (value instanceof String && double.class.equals(type))
            return Double.parseDouble((String) value);
        else if (value instanceof String && byte[].class.equals(type))
            // A path for a method which takes its bytes, like UnixNativeDispatcher.renameat, in the encoding of UnixPath
            return ((String) value).getBytes(StandardCharsets.UTF_8);

        return value;
    }
}
