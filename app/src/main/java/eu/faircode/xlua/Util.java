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

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.UserHandle;
import android.system.Os;
import android.util.Log;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

class Util {
    private static final String TAG = "XLua.Util";

    private static final int PER_USER_RANGE = 100000;

    static final String COLLECTION_DEFAULT = "Privacy";

    static void setPermissions(String path, int mode, int uid, int gid) {
        try {
            Os.chmod(path, mode);
            Os.chown(path, uid, gid);
        } catch (Throwable ex) {
            Log.e(TAG, Log.getStackTraceString(ex));
        }
    }

    // Same arithmetic as the hidden UserHandle.getAppId/getUserId/getUid,
    // which avoids hidden API access from app processes

    static int getAppId(int uid) {
        return uid % PER_USER_RANGE;
    }

    static int getUserId(int uid) {
        return uid / PER_USER_RANGE;
    }

    static int getUserUid(int userid, int appid) {
        return userid * PER_USER_RANGE + (appid % PER_USER_RANGE);
    }

    static UserHandle getUserHandle(int userid) {
        return UserHandle.getUserHandleForUid(getUserUid(userid, 0));
    }

    // An exception with all its causes and suppressed exceptions, each once
    static Set<Throwable> withCauses(Throwable ex) {
        Set<Throwable> all = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Throwable> todo = new ArrayDeque<>();
        todo.add(ex);
        while (!todo.isEmpty()) {
            Throwable next = todo.pop();
            if (!all.add(next))
                continue;
            if (next.getCause() != null)
                todo.add(next.getCause());
            Collections.addAll(todo, next.getSuppressed());
        }
        return all;
    }

    // createPackageContextAsUser is @SystemApi, so it is missing from the SDK stubs and called by reflection. Context
    // declares it and its subclasses override it, so it is looked up on Context: a ContextWrapper which does not
    // declare it (like an Application) has it too
    static Context createContextForUser(Context context, int userid) throws Throwable {
        Method c = Context.class.getDeclaredMethod(
                "createPackageContextAsUser", String.class, int.class, UserHandle.class);
        return (Context) c.invoke(context, "android", 0, getUserHandle(userid));
    }

    // All text of a stream, which is not closed
    static String readText(InputStream is) throws IOException {
        return readText(is, Long.MAX_VALUE);
    }

    // The largest file chosen by the user which is read, and written: a backup has up to 145 KB for each restricted app, see
    // Backup.text
    static final long MAX_FILE = 32L * 1024 * 1024;

    // The file is larger than what is read; the message is for the user, see Ui.error
    static class FileTooLargeException extends IOException {
        private static final long serialVersionUID = 1L;

        FileTooLargeException(String message) {
            super(message);
        }

        @Override
        public String toString() {
            return getMessage();
        }
    }

    // All text of a stream of at most max bytes, which is not closed
    static String readText(InputStream is, long max) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int length;
        while ((length = is.read(buffer)) > 0) {
            if (bos.size() + length > max)
                throw new FileTooLargeException(null);
            bos.write(buffer, 0, length);
        }
        return bos.toString(StandardCharsets.UTF_8.name());
    }

    // All text of a file chosen by the user, without the byte order mark which some editors write; a file larger than
    // MAX_FILE is refused, else the reading fills the memory of the app
    static String readText(Context context, Uri uri) throws IOException {
        return readText(context, uri, MAX_FILE);
    }

    // The same with a smaller limit, like for a file of definitions; the message of a larger file is for the user
    static String readText(Context context, Uri uri, long max) throws IOException {
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null)
                throw new IOException("Cannot open " + uri);
            String text;
            try {
                text = readText(is, max);
            } catch (FileTooLargeException ex) {
                throw new FileTooLargeException(context.getString(R.string.msg_file_too_large, max / (1024 * 1024)));
            }
            return (text.startsWith("\uFEFF") ? text.substring(1) : text);
        }
    }

    // The text of a JSON file; Android escapes slashes, which is valid, but hard to read in scripts
    static String jsonText(JSONObject json) throws JSONException {
        return json.toString(2).replace("\\/", "/");
    }

    static String jsonText(JSONArray json) throws JSONException {
        return json.toString(2).replace("\\/", "/");
    }

    // Text into a file chosen by the user, which is not touched when the text is more than what is read again.
    // Truncated, because the mode "w" of some providers keeps the end of a longer file which is replaced.
    static void writeText(Context context, Uri uri, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_FILE)
            throw new FileTooLargeException(context.getString(R.string.msg_file_too_large, MAX_FILE / (1024 * 1024)));
        try (OutputStream os = context.getContentResolver().openOutputStream(uri, "wt")) {
            if (os == null)
                throw new IOException("Cannot open " + uri);
            os.write(bytes);
        }
    }

    // Enabled hook collections of the comma separated setting, by default the privacy collection
    static List<String> parseCollection(String value) {
        if (value == null)
            return new ArrayList<>(Collections.singletonList(COLLECTION_DEFAULT));
        return split(value);
    }

    // The items of a list separated by commas, without the spaces around them and without empty items
    static List<String> split(String value) {
        List<String> result = new ArrayList<>();
        for (String item : value.split(","))
            if (!item.trim().isEmpty())
                result.add(item.trim());
        return result;
    }

    // The SDK version tested code reads instead of Build.VERSION.SDK_INT, which is 0 in unit tests: SdkRule sets it there
    static int SDK = Build.VERSION.SDK_INT;

    // The typed flags from Android 13, before that the int flags, which mean the same
    static PackageInfo getPackageInfo(PackageManager pm, String packageName, long flags)
            throws PackageManager.NameNotFoundException {
        if (SDK >= Build.VERSION_CODES.TIRAMISU)
            return pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags));
        return pm.getPackageInfo(packageName, (int) flags);
    }

    static ApplicationInfo getApplicationInfo(PackageManager pm, String packageName, long flags)
            throws PackageManager.NameNotFoundException {
        if (SDK >= Build.VERSION_CODES.TIRAMISU)
            return pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(flags));
        return pm.getApplicationInfo(packageName, (int) flags);
    }

    static List<PackageInfo> getInstalledPackages(PackageManager pm, long flags) {
        if (SDK >= Build.VERSION_CODES.TIRAMISU)
            return pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags));
        return pm.getInstalledPackages((int) flags);
    }
}
