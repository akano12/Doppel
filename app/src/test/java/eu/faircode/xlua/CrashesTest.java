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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import hook.Interceptor;

// What a problem report gets of a crash record of Android, and what it must not get
public class CrashesTest {
    // A debug build with hooks on Android 17, shortened
    private static final String NATIVE_17 = String.join("\n",
            "SystemUptimeMs: 4818509",
            "Process: com.example.web",
            "PID: 14143",
            "UID: 10249",
            "Frozen: false",
            "Flags: 0x20e9be46",
            "Package: com.example.web v1 (1.0)",
            "Foreground: No",
            "Build: google/sdk_gphone64_x86_64/emu64xa:17/CE2A.260420.051.A3/16571990:userdebug/dev-keys",
            "Dropped-Count: 0",
            "",
            "*** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***",
            "Build fingerprint: 'google/sdk_gphone64_x86_64/emu64xa:17/CE2A.260420.051.A3/16571990:userdebug/dev-keys'",
            "Cmdline: com.example.web",
            "pid: 14143, ppid: 477, tid: 14143, name: example.web  >>> com.example.web <<<",
            "uid: 10249",
            "signal 6 (SIGABRT), code -1 (SI_QUEUE), fault addr --------",
            "Abort message: 'Check failed: code != nullptr java.lang.String android.os.SystemProperties.native_get(java.lang.String)'",
            "    rax 0000000000000000  rbx 000000000000373f  rcx 00007074da6c9add  rdx 0000000000000006",
            "345 total frames",
            "backtrace:",
            "      #00 pc 0000000000059add  /apex/com.android.runtime/lib64/bionic/libc.so (abort+189) " +
                    "(BuildId: aa76614279c09bc4bbbbbec6ba4a811e)",
            "      #01 pc 00000000008ea8f7  /apex/com.android.art/lib64/libart.so (art::Runtime::Abort(char const*)+1607) " +
                    "(BuildId: ee39087e94b33f52a6702ae4ffb86dc0)",
            "      #02 pc 0000000000100000  /apex/com.android.art/lib64/libart.so (art_quick_invoke_stub+806) (BuildId: ee39)",
            "      #33 pc 00000000008401cc  [anon:dalvik-DEX data] (" + Interceptor.class.getName() + ".intercept+132)",
            "      #34 pc 0000000000001000  /data/app/~~Zm9vYmFyYmF6cXV4==/com.example.web-c2VjcmV0c2VjcmV0==/base.apk!libweb.so " +
                    "(offset 0x4000)",
            "      #231 pc 00000000001f2475  [anon_shmem:dalvik-jit-code-cache] (offset 0x2000000) " +
                    "(eu.faircode.xlua.XCore.installAll+981)",
            "Note: To display stack pointer information, use the pbtombstone tool:",
            "        #99 pc 0000000000001000  /data/user/0/com.example.web/secret.so");

    @Test
    public void nativeCrash() {
        Crashes.Crash crash = Crashes.parse("data_app_native_crash", 5, NATIVE_17);
        assertEquals("com.example.web", crash.packageName);
        assertEquals(10249, crash.uid);
        assertEquals("1.0 (1)", crash.version);
        assertEquals(5, crash.time);
        assertTrue(crash.isNative);
        assertEquals(Crashes.WHERE_START, crash.where);
        assertEquals("Check failed: code != nullptr java.lang.String android.os.SystemProperties.native_get(java.lang.String)",
                crash.error);
        assertEquals(String.join("\n",
                "signal 6 (SIGABRT)",
                "#00 abort libc.so",
                "#01 art::Runtime::Abort(char const*) libart.so",
                // Without #02, which runs Java code
                "#33 " + Interceptor.class.getName() + ".intercept",
                // Without the random parts of the path
                "#34 pc 0000000000001000 libweb.so",
                "#231 eu.faircode.xlua.XCore.installAll"), crash.calls);
    }

    // Android 9 records no uid, no abort message and some functions only
    @Test
    public void nativeCrashOfAndroid9() {
        Crashes.Crash crash = Crashes.parse("system_app_native_crash", 5, String.join("\n",
                "Process: com.example.search:search",
                "PID: 2692",
                "Flags: 0x38dbbe45",
                "Package: com.example.other v1 (1)",
                "Package: com.example.search v300773408 (8.2.14.21.x86)",
                "Foreground: No",
                "",
                "pid: 2692, tid: 2734, name: earchbox:searc  >>> <pre-initialized> <<<",
                "signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0",
                "Cause: null pointer dereference",
                "    eax 00000000  ebx ee6ed86c  ecx f280db8c  edx 00000001",
                "",
                "backtrace:",
                "    #00 pc 001a4998  /system/lib/libart.so (art::FaultManager::HandleFault(int, siginfo*, void*)+40)",
                "    #03 pc 0001fa5f  /system/lib/libc.so"));
        // The package the process is named after
        assertEquals("com.example.search", crash.packageName);
        assertEquals("8.2.14.21.x86 (300773408)", crash.version);
        assertEquals(-1, crash.uid);
        assertEquals(Crashes.WHERE_APP, crash.where);
        assertEquals("null pointer dereference", crash.error);
        assertEquals("signal 11 (SIGSEGV)\n#00 art::FaultManager::HandleFault(int, siginfo*, void*) libart.so\n" +
                "#03 pc 0001fa5f libc.so", crash.calls);
    }

    // The further lines of a message can have anything, also ones which look like the rest
    @Test
    public void javaCrash() {
        Crashes.Crash crash = Crashes.parse("data_app_crash", 5, String.join("\n",
                "Process: com.example.mail",
                "Package: com.example.mail v7",
                "",
                "java.lang.RuntimeException: Unable to start activity for jane.doe@example.com",
                "Account of Jane Doe",
                "at home in Amsterdam",
                "\tat com.example.mail.Main.start(Main.java:12)",
                "\tat " + Interceptor.class.getName() + ".intercept(SourceFile:40)",
                "Caused by: java.lang.NullPointerException: No profile in /data/user/0/com.example.mail/files/jane.db",
                "\tat java.lang.reflect.Method.invoke(Native Method)",
                "\t... 12 more"));
        assertEquals("7", crash.version);
        assertFalse(crash.isNative);
        assertEquals(Crashes.WHERE_HOOK, crash.where);
        assertEquals("java.lang.NullPointerException: No profile in <path>", crash.error);
        assertEquals(String.join("\n",
                "java.lang.RuntimeException: Unable to start activity for <email>",
                "  at com.example.mail.Main.start(Main.java:12)",
                "  at " + Interceptor.class.getName() + ".intercept(SourceFile:40)",
                "Caused by: java.lang.NullPointerException: No profile in <path>",
                "  at java.lang.reflect.Method.invoke(Native Method)",
                "  ... 12 more"), crash.calls);
    }

    // The interceptors of OkHttp have a method of the same name, in a class whose short name can be the same too
    @Test
    public void interceptorOfTheApp() {
        String own = Interceptor.class.getName();
        for (String name : new String[]{"okhttp3.internal.http.CallServerInterceptor", "a." + own, own + "2"})
            assertEquals(name, Crashes.WHERE_APP, Crashes.parse("data_app_crash", 5, String.join("\n",
                    "Process: com.example.mail", "Package: com.example.mail v7", "", "java.io.IOException: closed",
                    "\tat " + name + ".intercept(SourceFile:12)")).where);
    }

    // The manager reads crashes and errors of hooks in a process which does not have the API of the framework
    @Test
    public void managerDoesNotNeedTheFramework() throws Exception {
        ClassLoader manager = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("io.github.libxposed.api."))
                    throw new ClassNotFoundException(name);
                if (!name.startsWith("eu.faircode.xlua.") && !name.startsWith("hook."))
                    return super.loadClass(name, resolve);
                Class<?> loaded = findLoadedClass(name);
                if (loaded != null)
                    return loaded;
                try (InputStream in = getResourceAsStream(name.replace('.', '/') + ".class")) {
                    byte[] code = in.readAllBytes();
                    return defineClass(name, code, 0, code.length);
                } catch (IOException ex) {
                    throw new ClassNotFoundException(name, ex);
                }
            }
        };
        Method parse = manager.loadClass(Crashes.class.getName()).getDeclaredMethod("parseHookError", String.class);
        parse.setAccessible(true);
        Object crash = parse.invoke(null, "Exception:\njava.lang.IllegalStateException: closed\n" +
                "\tat com.example.mail.Main.start(Main.java:12)\nPackage:\ncom.example.mail");
        Field error = crash.getClass().getDeclaredField("error");
        error.setAccessible(true);
        assertEquals("java.lang.IllegalStateException: closed", error.get(crash));
    }

    @Test
    public void systemServer() {
        Crashes.Crash crash = Crashes.parse("system_server_crash", 5,
                "Process: system_server\nBuild: x\n\njava.lang.IllegalStateException: gone\n\tat a.B.c(B.java:1)\n");
        assertEquals(Crashes.SYSTEM_SERVER, crash.packageName);
        assertEquals("java.lang.IllegalStateException: gone", crash.error);
        // The calls of a watchdog are those of all processes
        crash = Crashes.parse("system_server_watchdog", 5,
                "Process: system_server\nSubject: Blocked in handler on ui thread (android.ui)\n\n" +
                        "----- pid 1 at 2026-12-25 -----\nCmd line: com.example.secret\n  at a.B.c(B.java:1)\n");
        assertEquals("Watchdog: Blocked in handler on ui thread (android.ui)", crash.error);
        assertEquals("", crash.calls);
    }

    // Its own code is in each crash of Doppel
    @Test
    public void doppelItself() {
        assertEquals(Crashes.WHERE_APP, Crashes.parse("data_app_crash", 5, "Package: " + BuildConfig.APPLICATION_ID +
                " v204 (2.4)\n\njava.lang.Error\n\tat eu.faircode.xlua.Ui.message(SourceFile:1)").where);
    }

    @Test
    public void incompleteRecords() {
        assertNull(Crashes.parse("data_app_crash", 5, null));
        assertNull(Crashes.parse("data_app_crash", 5, ""));
        assertNull(Crashes.parse("data_app_crash", 5, "Process: com.example.app\n\njava.lang.Error"));
        Crashes.Crash crash = Crashes.parse("data_app_native_crash", 5, "UID: x\nPackage: com.example.app\n");
        assertEquals(-1, crash.uid);
        assertNull(crash.version);
        assertEquals("", crash.error);
        assertEquals("", crash.calls);
    }

    @Test
    public void crashesOfItsOwnUserOnly() {
        assertTrue(Crashes.isOfUser(10123, 0));
        assertFalse(Crashes.isOfUser(10123, 10));
        assertTrue(Crashes.isOfUser(Util.getUserUid(10, 10123), 10));
        assertFalse(Crashes.isOfUser(Util.getUserUid(10, 10123), 0));
        // Unknown
        assertTrue(Crashes.isOfUser(-1, 0));
        assertFalse(Crashes.isOfUser(-1, 10));
    }

    @Test
    public void messagesWithoutWhatLooksPersonal() {
        String[][] messages = {
                {"No account jane.doe+x@mail.example.com", "No account <email>"},
                {"Failed https://example.com/u/jane?token=abc now", "Failed <url> now"},
                {"No provider for content://com.example/people/7", "No provider for <url>"},
                {"open failed: /storage/emulated/0/Download/jane doe.pdf: ENOENT", "open failed: <path> doe.pdf: ENOENT"},
                {"bad id 9774d56d682e549c", "bad id <id>"},
                {"ad id 38400000-8cf0-11bd-b23e-10b96e40000d", "ad id <id>"},
                {"from 02:00:5e:10:00:0a", "from <address>"},
                {"from 192.168.1.20 and 10.0.0.1", "from <address> and <address>"},
                {"IMEI 490154203237518", "IMEI <id>"},
                {"call +31 6 1234 5678 now", "call <number> now"},
                {"at 52.310539, 4.768", "at <number>, <number>"},
                {"token ya29_a0AfH6SMBx3kD9sQ1", "token <id>"},
                // What helps stays
                {"Attempt to invoke virtual method 'int java.lang.String.length()' on a null object reference",
                        "Attempt to invoke virtual method 'int java.lang.String.length()' on a null object reference"},
                {"Failed resolution of: Landroidx/compose/ui/Modifier;", "Failed resolution of: Landroidx/compose/ui/Modifier;"},
                {"Index 5 out of bounds for length 3", "Index 5 out of bounds for length 3"},
                {"com.example.VeryLongNameOfAnException", "com.example.VeryLongNameOfAnException"},
                {"first\nsecond", "first"},
                {null, ""}
        };
        for (String[] each : messages)
            assertEquals(each[1], Crashes.clean(each[0]));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 5000; i++)
            sb.append("a b ");
        assertEquals(301, Crashes.clean(sb.toString()).length());
    }

    // The engine stores the real arguments and the result with the error of a hook, see XCore.reportError
    @Test
    public void hookErrorsWithoutRealValues() {
        String error = "Exception:\norg.luaj.vm2.LuaError: wifi:12 attempt to index ? (a nil value)\n" +
                "\tat org.luaj.vm2.LuaValue.checkmetatag(SourceFile:1)\n\n" +
                "Package:\ncom.example.app:10123\n\nMethod:\nafter public String a.B.c()\n\n" +
                "Arguments:\n0: secret (java.lang.String)\n\nReturn:\nHome network (java.lang.String)\n";
        Crashes.Crash crash = Crashes.parseHookError(error);
        assertEquals("org.luaj.vm2.LuaError: wifi:12 attempt to index ? (a nil value)", crash.error);
        assertEquals("org.luaj.vm2.LuaError: wifi:12 attempt to index ? (a nil value)\n" +
                "  at org.luaj.vm2.LuaValue.checkmetatag(SourceFile:1)", crash.calls);
        // Without the lines before
        assertEquals("", Crashes.parseHookError("\nArguments:\n0: secret").error);
        // Errors of the installation are the message or the stack only
        assertEquals("java.lang.NoSuchMethodError: a.B.c",
                Crashes.parseHookError("java.lang.NoSuchMethodError: a.B.c\n\tat a.B.d(B.java:1)").error);
        assertEquals("", Crashes.parseHookError(null).error);
    }
}
