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

import android.annotation.SuppressLint;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.DropBoxManager;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import hook.Interceptor;

// The crashes of apps for a problem report. Android records them itself, in DropBoxManager, which only the system may
// read, so the service does. A record has much which is private or does not help, like the registers and the build of the
// device, so the service gives the app only what tells the cause: the error, without what looks personal, and its calls.
final class Crashes {
    private static final String TAG = "XLua.Crashes";

    // What Android calls the records of the crashes of apps and of system server
    private static final String[] TAGS = {
            "data_app_crash", "data_app_native_crash", "system_app_crash", "system_app_native_crash",
            "system_server_crash", "system_server_native_crash", "system_server_watchdog"
    };
    static final String SYSTEM_SERVER = "android";

    // The newest ones; Android keeps 1,000 records of all kinds at most, for a few days
    private static final int MAX_CRASHES = 100;
    // Of a record: the calls of a native crash come first, after which it can have those of all other threads
    private static final int MAX_RECORD = 128 * 1024;
    private static final int MAX_CALLS = 60;
    private static final int MAX_CALL = 160;
    private static final int MAX_ERROR = 300;

    // Where a crash was: not in a call of Doppel, while it installed the hooks at the start of the app, or in a call
    // which it hooks
    static final int WHERE_APP = 0;
    static final int WHERE_START = 1;
    static final int WHERE_HOOK = 2;

    private static final String[] COLUMNS = {"package", "uid", "version", "time", "native", "place", "error", "calls"};

    private Crashes() {
    }

    static final class Crash {
        String packageName;
        int uid = -1; // Unknown for the former versions of Android which do not record it
        String version; // Like '1.0 (12)', null when unknown
        long time;
        boolean isNative;
        int where = WHERE_APP;
        String error = "";
        String calls = ""; // One in each line
    }

    // The crashes of the packages for a user, the newest first; runs in system server, which has the permissions
    @SuppressLint("MissingPermission")
    static List<Crash> read(DropBoxManager manager, Set<String> packages, int userid) {
        List<Crash> crashes = new ArrayList<>();
        for (String tag : TAGS) {
            // The next record after a time, the oldest first
            long time = 0;
            while (true) {
                try (DropBoxManager.Entry entry = manager.getNextEntry(tag, time)) {
                    if (entry == null)
                        break;
                    time = entry.getTimeMillis();
                    // A record Android dropped to make space has no text anymore
                    if ((entry.getFlags() & DropBoxManager.IS_TEXT) == 0)
                        continue;
                    Crash crash = parse(tag, time, entry.getText(MAX_RECORD));
                    if (crash != null && packages.contains(crash.packageName) && isOfUser(crash.uid, userid))
                        crashes.add(crash);
                }
            }
        }
        crashes.sort((a, b) -> Long.compare(b.time, a.time));
        Log.i(TAG, "Crashes=" + crashes.size() + " packages=" + packages.size());
        return (crashes.size() > MAX_CRASHES ? new ArrayList<>(crashes.subList(0, MAX_CRASHES)) : crashes);
    }

    // The records of all users are together; one without a uid is given to the owner only
    static boolean isOfUser(int uid, int userid) {
        return ((uid < 0 ? 0 : Util.getUserId(uid)) == userid);
    }

    static Cursor toCursor(List<Crash> crashes) {
        MatrixCursor result = new MatrixCursor(COLUMNS, crashes.size());
        for (Crash crash : crashes)
            result.addRow(new Object[]{crash.packageName, crash.uid, crash.version, crash.time,
                    crash.isNative ? 1 : 0, crash.where, crash.error, crash.calls});
        return result;
    }

    static List<Crash> fromCursor(Cursor cursor) {
        List<Crash> result = new ArrayList<>();
        while (cursor.moveToNext()) {
            Crash crash = new Crash();
            crash.packageName = cursor.getString(0);
            crash.uid = cursor.getInt(1);
            crash.version = cursor.getString(2);
            crash.time = cursor.getLong(3);
            crash.isNative = (cursor.getInt(4) == 1);
            crash.where = cursor.getInt(5);
            crash.error = cursor.getString(6);
            crash.calls = cursor.getString(7);
            result.add(crash);
        }
        return result;
    }

    // Like 'Package: com.example.app v12 (1.2)'; a process can have several
    private static final Pattern PACKAGE = Pattern.compile("^Package: (\\S+)(?: v(-?\\d+)(?: \\((.*)\\))?)?$");

    // The lines before the first empty one tell about the process, the rest is the crash (see
    // ActivityManagerService.addErrorToDropBox); null when it has no package
    static Crash parse(String tag, long time, String text) {
        if (text == null)
            return null;
        Crash crash = new Crash();
        crash.time = time;
        crash.isNative = tag.endsWith("_native_crash");
        String process = "";
        String subject = null;
        String[] lines = text.split("\r?\n");
        int line = 0;
        for (; line < lines.length && !lines[line].trim().isEmpty(); line++) {
            String each = lines[line].trim();
            Matcher matcher = PACKAGE.matcher(each);
            if (each.startsWith("Process: "))
                process = each.substring("Process: ".length());
            else if (each.startsWith("UID: "))
                crash.uid = parseUid(each.substring("UID: ".length()));
            else if (each.startsWith("Subject: "))
                subject = each.substring("Subject: ".length());
            else if (matcher.matches() &&
                    // The one the process is named after, else the first
                    (crash.packageName == null || matcher.group(1).equals(process.split(":")[0]))) {
                crash.packageName = matcher.group(1);
                crash.version = (matcher.group(3) == null
                        ? matcher.group(2) : matcher.group(3) + " (" + matcher.group(2) + ")");
            }
        }
        if (tag.startsWith("system_server_")) {
            crash.packageName = SYSTEM_SERVER;
            crash.version = null;
        }
        if (crash.packageName == null)
            return null;

        if ("system_server_watchdog".equals(tag))
            // The calls are those of all processes
            crash.error = "Watchdog: " + clean(subject);
        else if (crash.isNative)
            parseNative(crash, lines, line);
        else
            parseJava(crash, lines, line, true);
        if (BuildConfig.APPLICATION_ID.equals(crash.packageName))
            crash.where = WHERE_APP; // Its own code is in each of its crashes
        return crash;
    }

    private static int parseUid(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static final Pattern JAVA_CALL = Pattern.compile("^at \\S+\\([^()]*\\)$");
    private static final Pattern JAVA_MORE = Pattern.compile("^\\.\\.\\. \\d+ more$");

    // The error is the one which caused the others. A message can have more lines, which are left out: they can have
    // anything, and the first one tells what it is.
    private static void parseJava(Crash crash, String[] lines, int start, boolean locate) {
        List<String> calls = new ArrayList<>();
        boolean first = true;
        for (int i = start; i < lines.length; i++) {
            String each = lines[i].trim();
            if (each.isEmpty())
                continue;
            if (locate)
                locate(crash, each);
            if (first) {
                first = false;
                crash.error = clean(each);
                calls.add(crash.error);
            } else if (each.startsWith("Caused by: ")) {
                crash.error = clean(each.substring("Caused by: ".length()));
                calls.add("Caused by: " + crash.error);
            } else if (each.startsWith("Suppressed: "))
                calls.add("Suppressed: " + clean(each.substring("Suppressed: ".length())));
            else if (JAVA_CALL.matcher(each).matches() || JAVA_MORE.matcher(each).matches())
                calls.add("  " + each);
        }
        crash.calls = join(calls);
    }

    private static final Pattern SIGNAL = Pattern.compile("^signal \\d+ \\(\\w+\\)");
    private static final Pattern NATIVE_CALL = Pattern.compile("^(#\\d+) pc ([0-9a-f]+)\\s+(.*)$");
    // How Android runs Java code, between the calls themselves
    private static final Pattern RUNTIME = Pattern.compile("^(art::interpreter::|art::ArtMethod::Invoke|art::InvokeWith|" +
            "art::InterpreterJni|art::\\(anonymous namespace\\)::Invoke|ExecuteSwitchImplAsm|" +
            "void art::interpreter::|bool art::interpreter::|art_quick_|nterp_|artQuick).*");

    private static void parseNative(Crash crash, String[] lines, int start) {
        String signal = "";
        String abort = null;
        String cause = null;
        List<String> calls = new ArrayList<>();
        boolean trace = false;
        for (int i = start; i < lines.length; i++) {
            String each = lines[i].trim();
            if (trace) {
                Matcher matcher = NATIVE_CALL.matcher(each);
                // The calls of the thread which crashed end here
                if (!matcher.matches())
                    break;
                locate(crash, each);
                String call = nativeCall(matcher.group(2), matcher.group(3));
                if (call != null)
                    calls.add(matcher.group(1) + " " + call);
            } else if (each.equals("backtrace:"))
                trace = true;
            else if (each.startsWith("Abort message: "))
                abort = clean(unquote(each.substring("Abort message: ".length())));
            else if (each.startsWith("Cause: "))
                cause = clean(each.substring("Cause: ".length()));
            else {
                Matcher matcher = SIGNAL.matcher(each);
                if (matcher.find())
                    signal = matcher.group();
            }
        }
        crash.error = (abort != null ? abort : cause != null ? cause : signal);
        if (!signal.isEmpty())
            calls.add(0, signal);
        crash.calls = join(calls);
    }

    private static String unquote(String text) {
        String start = (text.startsWith("'") ? text.substring(1) : text);
        return (start.endsWith("'") ? start.substring(0, start.length() - 1) : start);
    }

    // The function and the name of its library, whose path has random parts which are different on each device; the
    // address only when the function is unknown. Null for the calls with which Android runs Java code.
    private static String nativeCall(String address, String rest) {
        String text = rest.replaceAll(" \\(BuildId: [0-9a-f]+\\)", "")
                .replaceAll(" \\(offset 0x[0-9a-f]+\\)", "")
                .replace(" (deleted)", "");
        int open = text.indexOf(" (");
        String path = (open < 0 ? text : text.substring(0, open)).trim();
        // Memory without a file, like that of compiled Java code
        String library = (path.startsWith("[") || path.startsWith("<")
                ? "" : path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('!')) + 1));
        if (open < 0 || !text.endsWith(")"))
            return "pc " + address + (library.isEmpty() ? "" : " " + library);
        String function = text.substring(open + 2, text.length() - 1).replaceAll("\\+\\d+$", "");
        if (RUNTIME.matcher(function).matches())
            return null;
        // At the end of a long function, so it is not cut off
        int max = MAX_CALL - library.length() - 1;
        return (function.length() > max ? function.substring(0, max - 1) + "…" : function) +
                (library.isEmpty() ? "" : " " + library);
    }

    private static final String CODE = "eu.faircode.xlua.";

    // The interceptor is on the stack of each call which Doppel hooks, under the name it has in this build, see Interceptor.
    // In a class of its own, since only the service can load it: the interceptor needs the API of the framework, which the
    // process of the manager does not have
    private static final class Intercepted {
        static final Pattern CALL =
                Pattern.compile("(?<![\\w.$])" + Pattern.quote(Interceptor.class.getName()) + "\\.intercept(?=[(+])");
    }

    private static void locate(Crash crash, String call) {
        if (call.contains(CODE + "XCore.hookPackage") || call.contains(CODE + "XCore.installAll"))
            crash.where = WHERE_START;
        else if (crash.where == WHERE_APP && (call.contains(CODE) || Intercepted.CALL.matcher(call).find()))
            crash.where = WHERE_HOOK;
    }

    private static String join(List<String> calls) {
        StringBuilder sb = new StringBuilder();
        int count = Math.min(calls.size(), MAX_CALLS);
        for (int i = 0; i < count; i++) {
            String each = calls.get(i);
            sb.append(i == 0 ? "" : "\n")
                    .append(each.length() > MAX_ERROR + 20 ? each.substring(0, MAX_ERROR + 20) + "…" : each);
        }
        if (calls.size() > count)
            sb.append("\n… ").append(calls.size() - count).append(" more");
        return sb.toString();
    }

    // The error of a hook as the engine stored it (see XCore.reportError), without the package, the method and the real
    // arguments and result, which follow; also in the manager, so without looking for the interceptor
    static Crash parseHookError(String exception) {
        Crash crash = new Crash();
        if (exception != null) {
            int details = exception.indexOf("\nPackage:\n");
            String text = (details < 0 ? exception : exception.substring(0, details));
            // Also of a report which was cut off or changed
            for (String rest : new String[]{"\nMethod:\n", "\nArguments:\n", "\nReturn:\n"})
                if (text.contains(rest))
                    text = text.substring(0, text.indexOf(rest));
            if (text.startsWith("Exception:\n"))
                text = text.substring("Exception:\n".length());
            parseJava(crash, text.split("\r?\n"), 0, false);
        }
        return crash;
    }

    // What looks personal in a message, in this order: a part of an address can look like a number
    private static final Pattern[] PRIVATE = {
            Pattern.compile("[\\w.+%-]+@[\\w-]+(?:\\.[\\w-]+)+"), // Email address
            Pattern.compile("\\b[A-Za-z][A-Za-z0-9+.-]*://\\S+"), // Web address or address of content
            Pattern.compile("(?<![\\w.)])/(?:[^/\\s:'\",()]+/)+[^/\\s:'\",()]*"), // Path of a file
            Pattern.compile("(?i)\\b[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\\b"), // UUID
            Pattern.compile("(?i)\\b(?:[0-9a-f]{1,4}:{1,2}){3,7}[0-9a-f]{1,4}\\b"), // Address of a network or its hardware
            Pattern.compile("\\b\\d{1,3}(?:\\.\\d{1,3}){3}\\b"), // Address of a network (IPv4)
            Pattern.compile("(?i)\\b(?=[a-f]*\\d)[0-9a-f]{12,}\\b"), // Identifier, like the Android ID
            Pattern.compile("(?i)\\b(?=(?:[a-z_-]*\\d){3})[0-9a-z_-]{20,}\\b"), // Token
            Pattern.compile("\\+?\\b\\d(?:[ .()/-]{0,2}\\d){5,}\\b"), // Phone number, date
            Pattern.compile("\\b\\d{1,3}\\.\\d{3,}\\b") // Latitude or longitude
    };
    private static final String[] NAMES =
            {"<email>", "<url>", "<path>", "<id>", "<address>", "<address>", "<id>", "<id>", "<number>", "<number>"};

    // The first line of a message of an app, which can have anything, without what looks personal
    static String clean(String message) {
        if (message == null)
            return "";
        String text = message.trim().split("\r?\n", 2)[0];
        // Before the patterns, which go through all of it
        if (text.length() > 4 * MAX_ERROR)
            text = text.substring(0, 4 * MAX_ERROR);
        for (int i = 0; i < PRIVATE.length; i++)
            text = PRIVATE[i].matcher(text).replaceAll(NAMES[i]);
        return (text.length() > MAX_ERROR ? text.substring(0, MAX_ERROR) + "…" : text);
    }
}
