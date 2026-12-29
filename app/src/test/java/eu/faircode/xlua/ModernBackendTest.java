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

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import hook.Interceptor;
import io.github.libxposed.api.XposedInterface;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

// The before and after of a hook, on the chain of the libxposed API
public class ModernBackendTest {
    private XposedInterface.Hooker hooker;
    private int hookers; // How many the framework got
    private final List<Executable> byFramework = new ArrayList<>();
    private RuntimeException refuses; // What the framework throws instead of hooking
    private Object exceptionMode; // Of the hook, see throwableBefore
    private Object deoptimized; // The method given to the framework, see deoptimizeCaller
    private ModernBackend backend;
    private final Library library = new Library();
    private Executable method;

    // Simulates the original method
    private Object[] originalArgs;
    private Object originalResult;
    private Throwable originalThrowable;
    private boolean targetThrows; // The original method makes its exception itself, under the call

    @SuppressWarnings("unused")
    public String target(String a, int b) {
        if (targetThrows)
            throw new IllegalStateException("original", new IllegalArgumentException("cause"));
        return a + b;
    }

    @Before
    public void setUp() throws Exception {
        method = getClass().getMethod("target", String.class, int.class);
        originalResult = "original";

        XposedInterface.HookBuilder builder = (XposedInterface.HookBuilder) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{XposedInterface.HookBuilder.class},
                (proxy, m, args) -> {
                    if ("intercept".equals(m.getName())) {
                        if (refuses != null)
                            throw refuses;
                        hookers++;
                        hooker = (XposedInterface.Hooker) args[0];
                        return null;
                    }
                    if ("setExceptionMode".equals(m.getName()))
                        exceptionMode = args[0];
                    return proxy; // setPriority, setExceptionMode, setId
                });
        XposedInterface xposed = (XposedInterface) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{XposedInterface.class},
                (proxy, m, args) -> {
                    if ("hook".equals(m.getName())) {
                        assertEquals(method, args[0]);
                        byFramework.add((Executable) args[0]);
                        return builder;
                    }
                    if ("deoptimize".equals(m.getName())) {
                        deoptimized = args[0];
                        return true;
                    }
                    throw new UnsupportedOperationException(m.getName());
                });
        backend = new ModernBackend(xposed, library);
    }

    // The library, without the methods it cannot hook, whose original methods are those of this class
    private static final class Library extends BatchLibrary {
        final List<List<Executable>> batches = new ArrayList<>();
        final Map<Executable, Interceptor> interceptors = new HashMap<>();
        final Set<Executable> cannot = new HashSet<>();
        final List<Executable> deoptimized = new ArrayList<>();
        final Set<Class<?>> uninitialized = new HashSet<>();
        Error fails;
        Executable[] traces = new Executable[0];

        Library() {
            super("base.apk");
        }

        @Override
        void hook(Executable[] methods, Interceptor[] installed) {
            batches.add(Arrays.asList(methods));
            if (fails != null)
                throw fails;
            for (int i = 0; i < methods.length; i++)
                if (!cannot.contains(methods[i]))
                    try {
                        Field backup = Interceptor.class.getDeclaredField("backup");
                        backup.setAccessible(true);
                        backup.set(installed[i], methods[i]);
                        interceptors.put(methods[i], installed[i]);
                    } catch (ReflectiveOperationException ex) {
                        throw new IllegalStateException(ex);
                    }
        }

        @Override
        Executable[] traces() {
            return traces;
        }

        // Without the native library, the class of the test is as initialized as it is
        @Override
        boolean isInitialized(Class<?> cls) {
            return !uninitialized.contains(cls);
        }

        @Override
        boolean deoptimize(Executable method) {
            deoptimized.add(method);
            return true;
        }
    }

    @SuppressWarnings("unused")
    public static String staticTarget(String a) {
        return "static " + a;
    }

    // Gives frames like Android the ones of a trace
    @SuppressWarnings("unused")
    public static StackTraceElement[] frames(Object state) {
        return (StackTraceElement[]) state;
    }

    private static StackTraceElement frame(String cls, String method) {
        return new StackTraceElement(cls, method, null, 1);
    }

    // The traces an app reads have no frames of the hooks, so exceptions of hooked methods pass as they are; Doppel reads all
    @Test
    public void libraryHidesTraces() throws Throwable {
        Method target = ModernBackendTest.class.getMethod("staticTarget", String.class);
        Method frames = ModernBackendTest.class.getMethod("frames", Object.class);
        Library library = new Library();
        library.traces = new Executable[]{frames};
        ModernBackend backend = new ModernBackend(null, library);
        XBackend.Batch batch = backend.batch();
        batch.hook(target, recorder(new ArrayList<>(), "a"));
        assertEquals(Collections.emptyMap(), batch.install());
        assertEquals(Collections.singletonList(Arrays.asList(target, frames)), library.batches);

        String hook = Interceptor.class.getName();
        StackTraceElement[] trace = {
                frame("app.Callback", "run"), frame("android.app.Target", "staticTarget"), frame("java.lang.reflect.Method", "invoke"),
                frame(hook, "intercept"), frame("$Proxy3", "staticTarget"), frame("app.Caller", "calls"),
                frame("java.lang.reflect.Method", "invoke"), frame("$Proxy3", "run"),
                frame("org.luaj.vm2.LuaClosure", "execute"), frame(hook, "intercept"), frame("$Proxy12", "constructor"), frame("app.Main", "main")};
        Interceptor interceptor = library.interceptors.get(frames);
        assertArrayEquals(new StackTraceElement[]{trace[0], trace[1], trace[5], trace[6], trace[7], trace[11]},
                (StackTraceElement[]) interceptor.intercept(new Object[]{trace}));

        // A script looks for the caller of the hooked method below the stub, the app asks for the same stack
        StackTraceElement[] stack = {
                frame("dalvik.system.VMStack", "getThreadStackTrace"), frame("java.lang.reflect.Method", "invoke"),
                frame(hook, "intercept"), frame("$Proxy3", "getThreadStackTrace"), frame("java.lang.Thread", "getStackTrace"),
                frame("java.lang.reflect.Method", "invoke"), frame("org.luaj.vm2.lib.jse.JavaMethod", "invoke"),
                frame(hook, "intercept"), frame("$Proxy3", "staticTarget"), frame("app.Main", "main")};
        assertArrayEquals(stack, (StackTraceElement[]) interceptor.intercept(new Object[]{stack}));
        stack[6] = frame("app.Callback", "run");
        assertArrayEquals(new StackTraceElement[]{stack[0], stack[4], stack[5], stack[6], stack[9]},
                (StackTraceElement[]) interceptor.intercept(new Object[]{stack}));

        // The next batch leaves them
        batch = backend.batch();
        batch.hook(frames, recorder(new ArrayList<>(), "b"));
        batch.install();
        assertEquals(Collections.singletonList(frames), library.batches.get(1));
    }

    // The trace of an exception starts with what made it, also when a hook runs between its constructors
    @Test
    public void libraryHidesConstructors() {
        Throwable made = new IllegalStateException();
        StackTraceElement caller = frame("app.Main", "main");
        made.setStackTrace(new StackTraceElement[]{
                frame("java.lang.RuntimeException", "<init>"), frame("java.lang.IllegalStateException", "<init>"), caller});
        ModernBackend.hideMade(made);
        assertArrayEquals(new StackTraceElement[]{caller}, made.getStackTrace());
    }

    private static XBackend.Callback recorder(List<String> events, String name) {
        return new XBackend.Callback() {
            @Override
            void before(XCall call) {
                events.add(name + " before " + Arrays.toString(call.args));
            }

            @Override
            void after(XCall call) {
                events.add(name + " after " + call.getResult());
            }
        };
    }

    // The library gets all methods of a batch at once, each with one interceptor for its hooks, and the framework none
    @Test
    public void batchIsHookedByTheLibrary() throws Throwable {
        Method other = getClass().getMethod("staticTarget", String.class);
        List<String> events = new ArrayList<>();
        XBackend.Batch batch = backend.batch();
        batch.hook(method, recorder(events, "first"));
        batch.hook(other, recorder(events, "static"));
        batch.hook(method, recorder(events, "second"));
        assertTrue(library.batches.isEmpty());

        assertTrue(batch.install().isEmpty());
        assertEquals(Collections.singletonList(Arrays.asList(method, other)), library.batches);
        assertTrue(byFramework.isEmpty());

        assertEquals("a1", library.interceptors.get(method).intercept(new Object[]{this, "a", 1}));
        assertEquals("static b", library.interceptors.get(other).intercept(new Object[]{"b"}));
        assertEquals(Arrays.asList("first before [a, 1]", "second before [a, 1]", "second after a1", "first after a1",
                "static before [b]", "static after static b"), events);

        // Later hooks of the method join the interceptor, also outside a batch, and one which is installed is not again
        backend.hook(method, recorder(events, "third"));
        assertTrue(batch.install().isEmpty());
        assertEquals(1, library.batches.size());
        assertTrue(byFramework.isEmpty());
        events.clear();
        library.interceptors.get(method).intercept(new Object[]{this, "a", 1});
        assertEquals("third before [a, 1]", events.get(2));
    }

    // The arguments, the answer and the exception a hook gives, as with the framework, see below
    @Test
    public void libraryCallsWithTheChangesOfHooks() throws Throwable {
        XBackend.Batch batch = backend.batch();
        List<Throwable> seen = new ArrayList<>();
        batch.hook(method, new XBackend.Callback() {
            @Override
            void before(XCall call) {
                if ("answer".equals(call.args[0]))
                    call.setResult("answered");
                else
                    call.args[1] = 2;
            }

            @Override
            void after(XCall call) {
                seen.add(call.getThrowable());
            }
        });
        batch.install();
        Interceptor interceptor = library.interceptors.get(method);
        assertEquals("a2", interceptor.intercept(new Object[]{this, "a", 1}));
        assertEquals("answered", interceptor.intercept(new Object[]{this, "answer", 1}));

        // The exception of the method itself, not the one of the reflection which calls it
        targetThrows = true;
        assertThrows(IllegalStateException.class, () -> interceptor.intercept(new Object[]{this, "a", 1}));
        assertNull(seen.get(0));
        assertNull(seen.get(1));
        assertEquals("original", seen.get(2).getMessage());
    }

    // What the library cannot hook the framework hooks
    @Test
    public void frameworkHooksWhatTheLibraryCannot() throws Throwable {
        Method other = getClass().getMethod("staticTarget", String.class);
        library.cannot.add(method);
        XBackend.Batch batch = backend.batch();
        batch.hook(method, new XBackend.Callback() {
        });
        batch.hook(other, new XBackend.Callback() {
        });
        assertTrue(batch.install().isEmpty());
        assertEquals(Collections.singletonList(method), byFramework);
        assertEquals("original", invoke("a", 1));

        // Only a method the library hooked is deoptimized by it
        backend.deoptimize(method);
        assertSame(method, deoptimized);
        backend.deoptimize(other);
        assertEquals(Collections.singletonList(other), library.deoptimized);
        Method caller = getClass().getMethod("batchIsHookedByTheLibrary");
        backend.deoptimize(caller);
        assertSame(caller, deoptimized);
    }

    // The methods whose entry ART can set again, which only the framework keeps hooked
    @Test
    public void libraryHooksOnlyWhatStaysHooked() throws Throwable {
        Method staticTarget = getClass().getMethod("staticTarget", String.class);
        assertTrue(library.canHook(staticTarget));
        library.uninitialized.add(getClass());
        assertFalse(library.canHook(staticTarget));
        assertTrue(library.canHook(method));
        assertTrue(library.canHook(getClass().getConstructor()));

        // Native methods of Android, but not of an app, which registers them when it loads its library
        assertTrue(library.canHook(Object.class.getMethod("hashCode")));
        library.uninitialized.add(Object.class);
        assertFalse(library.canHook(Object.class.getMethod("hashCode")));
        assertFalse(library.canHook(getClass().getDeclaredMethod("nativeTarget")));

        library.uninitialized.clear();
        assertFalse(library.canHook(getClass().getDeclaredMethod("nativeTarget")));
        Object proxy = Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Runnable.class}, (p, m, args) -> null);
        assertFalse(library.canHook(proxy.getClass().getMethod("run")));

        method = staticTarget;
        library.uninitialized.add(getClass());
        XBackend.Batch batch = backend.batch();
        batch.hook(method, new XBackend.Callback() {
        });
        assertTrue(batch.install().isEmpty());
        assertEquals(Collections.singletonList(method), byFramework);
    }

    @SuppressWarnings("unused")
    private static native void nativeTarget();

    @Test
    public void frameworkHooksWithoutTheLibrary() throws Throwable {
        library.fails = new UnsatisfiedLinkError("no libbatch.so");
        XBackend.Batch batch = backend.batch();
        batch.hook(method, new XBackend.Callback() {
        });
        assertTrue(batch.install().isEmpty());
        assertEquals(Collections.singletonList(method), byFramework);
        assertTrue(backend.deoptimize(method));
        assertTrue(library.deoptimized.isEmpty());

        // The error of the framework is the one of the method, which the next hook tries again
        method = getClass().getMethod("staticTarget", String.class);
        refuses = new IllegalArgumentException("refused");
        batch = backend.batch();
        batch.hook(method, new XBackend.Callback() {
        });
        assertEquals(Collections.singletonMap(method, refuses), batch.install());
        refuses = null;
        byFramework.clear();
        backend.hook(method, new XBackend.Callback() {
        });
        assertEquals(Collections.singletonList(method), byFramework);
    }

    private Object invoke(Object... args) throws Throwable {
        return hooker.intercept(new FakeChain(this, args));
    }

    // A caller is deoptimized by the framework, which tells whether it could
    @Test
    public void deoptimizeCaller() throws Throwable {
        assertTrue(backend.deoptimize(method));
        assertSame(method, deoptimized);
    }

    @Test
    public void passThrough() throws Throwable {
        List<String> events = new ArrayList<>();
        backend.hook(method, new XBackend.Callback() {
            @Override
            void before(XCall call) {
                events.add("before");
                assertNull(call.getResult());
            }

            @Override
            void after(XCall call) {
                events.add("after");
                assertEquals("original", call.getResult());
                assertFalse(call.hasThrowable());
            }
        });
        assertEquals("original", invoke("a", 1));
        assertArrayEquals(new Object[]{"a", 1}, originalArgs);
        assertEquals(Arrays.asList("before", "after"), events);
    }

    @Test
    public void changeArgumentBefore() throws Throwable {
        backend.hook(method, new XBackend.Callback() {
            @Override
            void before(XCall call) {
                call.args[0] = "changed";
            }
        });
        invoke("a", 1);
        assertArrayEquals(new Object[]{"changed", 1}, originalArgs);
    }

    @Test
    public void resultBeforeSkipsOriginal() throws Throwable {
        List<String> events = new ArrayList<>();
        backend.hook(method, new XBackend.Callback() {
            @Override
            void before(XCall call) {
                call.setResult("fake");
            }

            @Override
            void after(XCall call) {
                // After is also called with a result set before the method
                events.add("after " + call.getResult());
            }
        });
        assertEquals("fake", invoke("a", 1));
        assertNull("Original method called", originalArgs);
        assertEquals(Arrays.asList("after fake"), events);
    }

    @Test
    public void resultAfter() throws Throwable {
        backend.hook(method, new XBackend.Callback() {
            @Override
            void after(XCall call) {
                call.setResult("fake");
            }
        });
        assertEquals("fake", invoke("a", 1));
        assertArrayEquals(new Object[]{"a", 1}, originalArgs);
    }

    @Test
    public void throwableBefore() throws Throwable {
        RuntimeException ex = new RuntimeException("privacy");
        backend.hook(method, new XBackend.Callback() {
            @Override
            void before(XCall call) {
                call.setThrowable(ex);
            }
        });
        // The protective mode of the framework would swallow the exception and call the original method
        assertEquals(XposedInterface.ExceptionMode.PASSTHROUGH, exceptionMode);
        try {
            invoke("a", 1);
            fail("No exception");
        } catch (RuntimeException thrown) {
            assertSame(ex, thrown);
        }
        assertNull("Original method called", originalArgs);
    }

    @Test
    public void originalThrowableVisibleAfter() throws Throwable {
        originalThrowable = new IllegalStateException("original");
        List<Throwable> seen = new ArrayList<>();
        backend.hook(method, new XBackend.Callback() {
            @Override
            void after(XCall call) {
                seen.add(call.getThrowable());
            }
        });
        StackTraceElement[] made = originalThrowable.getStackTrace();
        try {
            invoke("a", 1);
            fail("No exception");
        } catch (IllegalStateException thrown) {
            assertSame(originalThrowable, thrown);
            // Not made under the call, so it has no frames of the hook to lose
            assertArrayEquals(made, thrown.getStackTrace());
        }
        assertEquals(Arrays.asList(originalThrowable), seen);
    }

    @Test
    public void afterReplacesOriginalThrowable() throws Throwable {
        originalThrowable = new IllegalStateException("original");
        backend.hook(method, new XBackend.Callback() {
            @Override
            void after(XCall call) {
                call.setResult("recovered");
            }
        });
        assertEquals("recovered", invoke("a", 1));
    }

    // An exception the original method makes goes from the method to its caller, like on a device without Doppel,
    // and so does its cause
    @Test
    public void originalExceptionWithoutHookFrames() throws Throwable {
        targetThrows = true;
        backend.hook(method, new XBackend.Callback() {
        });
        StackTraceElement[] direct = new Throwable().getStackTrace();
        try {
            new Stub().target("a", 1);
            fail("No exception");
        } catch (IllegalStateException thrown) {
            for (Throwable ex : new Throwable[]{thrown, thrown.getCause()}) {
                StackTraceElement[] trace = ex.getStackTrace();
                assertEquals(getClass().getName() + ".target", trace[0].getClassName() + "." + trace[0].getMethodName());
                assertEquals("originalExceptionWithoutHookFrames", trace[1].getMethodName());
                assertArrayEquals(Arrays.copyOfRange(direct, 1, direct.length), Arrays.copyOfRange(trace, 2, trace.length));
            }
        }
    }

    // The after callback gets the exception without the frames of the hook already, so a copy a script makes of it, like
    // with another message, has none either: setResult takes the frames of Doppel out of the copy by their names, after
    // which the others, which the framework obfuscates, are no longer found by their place
    @Test
    public void originalExceptionWithoutHookFramesInAfter() throws Throwable {
        targetThrows = true;
        List<StackTraceElement[]> seen = new ArrayList<>();
        backend.hook(method, new XBackend.Callback() {
            @Override
            void after(XCall call) {
                seen.add(call.getThrowable().getStackTrace());
                seen.add(call.getThrowable().getCause().getStackTrace());
            }
        });
        StackTraceElement[] direct = new Throwable().getStackTrace();
        try {
            new Stub().target("a", 1);
            fail("No exception");
        } catch (IllegalStateException ignored) {
        }
        assertEquals(2, seen.size());
        for (StackTraceElement[] trace : seen) {
            assertEquals("originalExceptionWithoutHookFramesInAfter", trace[1].getMethodName());
            assertArrayEquals(Arrays.copyOfRange(direct, 1, direct.length), Arrays.copyOfRange(trace, 2, trace.length));
        }
    }

    // The frames of a hook under LSPosed on Android 14, which calls the original method by its obfuscated
    // HookBridge and chain, under the interceptor of Doppel, which the chain calls from the stub LSPlant made
    private static final StackTraceElement HOOK_BRIDGE = new StackTraceElement(
            "FDus.iyU.MFKg.xv.xLh.jysjwrGot.qXz.HookBridge", "invokeExactOriginalMethod", null, -2);
    private static final StackTraceElement PROCEED_ORIGINAL = new StackTraceElement("m", "proceed", "r8-map-id-5f3c", 82);
    private static final StackTraceElement PROCEED_HOOKER = new StackTraceElement("m", "proceed", "r8-map-id-5f3c", 149);
    private static final StackTraceElement DOPPEL = new StackTraceElement(
            Interceptor.class.getName(), "intercept", "Interceptor.java", 63);
    private static final StackTraceElement PROCEED_CHAIN = new StackTraceElement("m", "proceed", "r8-map-id-5f3c", 35);
    private static final StackTraceElement CALLBACK = new StackTraceElement("r0", "callback", "r8-map-id-5f3c", 24);
    private static final StackTraceElement[] CALLER = {
            new StackTraceElement("com.example.probe.MainActivity", "check", "MainActivity.java", 42),
            new StackTraceElement("android.app.Activity", "performCreate", "Activity.java", 8595),
    };

    private static StackTraceElement stub(String method) {
        return new StackTraceElement("java.io.Jinti", method, "Jinti.java", -1);
    }

    private static StackTraceElement[] frames(Object... parts) {
        List<StackTraceElement> frames = new ArrayList<>();
        for (Object part : parts)
            if (part instanceof StackTraceElement[])
                frames.addAll(Arrays.asList((StackTraceElement[]) part));
            else
                frames.add((StackTraceElement) part);
        return frames.toArray(new StackTraceElement[0]);
    }

    // The stack in the interceptor, below the frame which makes the exception of the original method
    private static StackTraceElement[] here(StackTraceElement[] trace, StackTraceElement interceptor) {
        int at = Arrays.asList(trace).indexOf(interceptor);
        StackTraceElement[] here = Arrays.copyOfRange(trace, at, trace.length);
        here[0] = new StackTraceElement(interceptor.getClassName(), interceptor.getMethodName(), interceptor.getFileName(), 78);
        return here;
    }

    @Test
    public void hookFramesOfDevice() throws Throwable {
        StackTraceElement[] top = {
                new StackTraceElement("java.io.UnixFileSystem", "canonicalize0", null, -2),
                new StackTraceElement("java.io.UnixFileSystem", "canonicalize", "UnixFileSystem.java", 151),
                new StackTraceElement("java.io.File", "getCanonicalPath", "File.java", 618),
        };
        StackTraceElement[] trace = frames(top, HOOK_BRIDGE, PROCEED_ORIGINAL, PROCEED_HOOKER, DOPPEL,
                PROCEED_CHAIN, CALLBACK, stub("getCanonicalPath"), CALLER);
        Method member = File.class.getMethod("getCanonicalPath");
        assertArrayEquals(frames(top, CALLER), ModernBackend.unhooked(trace, here(trace, DOPPEL), member));

        // A release build can rename the class, not the method of the interface of the framework
        StackTraceElement release = new StackTraceElement("a1", "intercept", "SourceFile", 63);
        trace = frames(top, HOOK_BRIDGE, PROCEED_ORIGINAL, PROCEED_HOOKER, release, PROCEED_CHAIN, CALLBACK, stub("getCanonicalPath"), CALLER);
        assertArrayEquals(frames(top, CALLER), ModernBackend.unhooked(trace, here(trace, release), member));

        // Without the stub only the frames of Doppel go
        trace = frames(top, HOOK_BRIDGE, PROCEED_ORIGINAL, PROCEED_HOOKER, DOPPEL,
                PROCEED_CHAIN, CALLBACK, stub("other"), CALLER);
        assertArrayEquals(frames(top, PROCEED_CHAIN, CALLBACK, stub("other"), CALLER),
                ModernBackend.unhooked(trace, here(trace, DOPPEL), member));
    }

    @Test
    public void hookFramesOfConstructor() throws Throwable {
        StackTraceElement[] top = {
                new StackTraceElement("libcore.io.IoBridge", "open", "IoBridge.java", 574),
                new StackTraceElement("java.io.FileInputStream", "<init>", "FileInputStream.java", 160),
        };
        StackTraceElement[] trace = frames(top, HOOK_BRIDGE, PROCEED_ORIGINAL, PROCEED_HOOKER, DOPPEL,
                PROCEED_CHAIN, CALLBACK, stub("constructor"), CALLER);
        assertArrayEquals(frames(top, CALLER),
                ModernBackend.unhooked(trace, here(trace, DOPPEL), FileInputStream.class.getConstructor(File.class)));
    }

    // An exception made by a hooked constructor starts at the caller of the first constructor of its class, like on Android
    @Test
    public void hookFramesOfMadeException() throws Throwable {
        Exception made = new FileNotFoundException("message");
        StackTraceElement outer = new StackTraceElement("java.io.FileNotFoundException", "<init>", "FileNotFoundException.java", 64);
        StackTraceElement base = new StackTraceElement("java.io.IOException", "<init>", "IOException.java", 58);
        StackTraceElement[] trace = frames(HOOK_BRIDGE, PROCEED_ORIGINAL, PROCEED_HOOKER, DOPPEL,
                PROCEED_CHAIN, CALLBACK, stub("constructor"), base, outer, CALLER);
        made.setStackTrace(trace);
        ModernBackend.hideMade(made, FileNotFoundException.class.getConstructor(String.class), here(trace, DOPPEL));
        assertArrayEquals(CALLER, made.getStackTrace());

        // One made elsewhere, which the app only has, keeps its own
        StackTraceElement[] other = frames(outer, CALLER);
        made.setStackTrace(other);
        ModernBackend.hideMade(made, FileNotFoundException.class.getConstructor(String.class), here(trace, DOPPEL));
        assertArrayEquals(other, made.getStackTrace());
    }

    private final class MadeStub {
        // Named like the stub of LSPlant for a constructor
        Object constructor(Throwable made) throws Throwable {
            return hooker.intercept(new FakeChain(made, new Object[]{"message"}) {
                @Override
                public Object proceed(Object[] args) {
                    made.fillInStackTrace();
                    return null;
                }
            });
        }
    }

    @Test
    public void madeExceptionWithoutHookFrames() throws Throwable {
        method = IllegalStateException.class.getConstructor(String.class);
        Throwable made = new IllegalStateException("message");
        List<StackTraceElement[]> seen = new ArrayList<>();
        backend.hook(method, new XBackend.Callback() {
            @Override
            void after(XCall call) {
                seen.add(((Throwable) call.thisObject).getStackTrace());
            }
        });
        StackTraceElement[] direct = new Throwable().getStackTrace();
        new MadeStub().constructor(made);
        StackTraceElement[] trace = made.getStackTrace();
        assertEquals("madeExceptionWithoutHookFrames", trace[0].getMethodName());
        assertArrayEquals(Arrays.copyOfRange(direct, 1, direct.length), Arrays.copyOfRange(trace, 1, trace.length));
        assertArrayEquals(trace, seen.get(0));
    }

    // A hooked method called by another one: the inner hook leaves the frames of the outer one, which removes them next
    @Test
    public void hookFramesOfNestedHooks() throws Throwable {
        StackTraceElement[] top = {
                new StackTraceElement("java.io.UnixFileSystem", "canonicalize0", null, -2),
                new StackTraceElement("java.io.File", "getCanonicalPath", "File.java", 618),
        };
        StackTraceElement outer = new StackTraceElement("java.io.File", "getCanonicalFile", "File.java", 643);
        StackTraceElement inner = new StackTraceElement(
                Interceptor.class.getName(), "intercept", "Interceptor.java", 64); // Told apart by the line
        StackTraceElement[] trace = frames(top, HOOK_BRIDGE, PROCEED_ORIGINAL, PROCEED_HOOKER, inner,
                PROCEED_CHAIN, CALLBACK, stub("getCanonicalPath"),
                outer, HOOK_BRIDGE, PROCEED_ORIGINAL, PROCEED_HOOKER, DOPPEL,
                PROCEED_CHAIN, CALLBACK, stub("getCanonicalFile"), CALLER);
        StackTraceElement[] once = ModernBackend.unhooked(trace, here(trace, inner), File.class.getMethod("getCanonicalPath"));
        assertArrayEquals(frames(top, outer, HOOK_BRIDGE, PROCEED_ORIGINAL, PROCEED_HOOKER, DOPPEL,
                PROCEED_CHAIN, CALLBACK, stub("getCanonicalFile"), CALLER), once);
        assertArrayEquals(frames(top, outer, CALLER),
                ModernBackend.unhooked(once, here(trace, DOPPEL), File.class.getMethod("getCanonicalFile")));
    }

    // The frames of a hook under Vector on Android 12, which calls the original method by reflection, in the report of
    // StrictMode of a call: found without the stack of the call, for a method and a constructor, one inside the other
    private static final StackTraceElement[] VECTOR_ABOVE = {
            new StackTraceElement("java.lang.reflect.Method", "invoke", "Method.java", -2),
            new StackTraceElement("zMn.LkwadgWN.Re.HookBridge", "invokeOriginalMethod", null, -2),
            new StackTraceElement("c3.a", "a", "r8-map-id-5f3c", 8),
            new StackTraceElement("e2.b", "b", "r8-map-id-5f3c", 20),
            new StackTraceElement("e2.b", "proceed", "r8-map-id-5f3c", 6),
            DOPPEL,
            new StackTraceElement("e2.b", "b", "r8-map-id-5f3c", 58),
            new StackTraceElement("e2.b", "proceed", "r8-map-id-5f3c", 11),
            new StackTraceElement("c3", "callback", "r8-map-id-5f3c", 106),
    };

    private static StackTraceElement vectorStub(String method) {
        return new StackTraceElement("Vector_", method, null, 8);
    }

    private void hookAlso(Executable member) {
        method = member;
        backend.hook(member, new XBackend.Callback() {
        });
    }

    @Test
    public void hookFramesOfReport() throws Throwable {
        hookAlso(File.class.getMethod("exists"));
        hookAlso(FileInputStream.class.getConstructor(File.class));
        StackTraceElement[] top = {
                new StackTraceElement("android.os.StrictMode$AndroidBlockGuardPolicy", "onReadFromDisk", "StrictMode.java", 1659),
                new StackTraceElement("libcore.io.BlockGuardOs", "access", "BlockGuardOs.java", 74),
        };
        StackTraceElement exists = new StackTraceElement("java.io.File", "exists", "File.java", 813);
        StackTraceElement init = new StackTraceElement("java.io.FileInputStream", "<init>", "FileInputStream.java", 160);

        assertArrayEquals(frames(top, exists, CALLER),
                backend.unhooked(frames(top, exists, VECTOR_ABOVE, vectorStub("exists"), CALLER)));
        assertArrayEquals(frames(top, init, CALLER),
                backend.unhooked(frames(top, init, VECTOR_ABOVE, vectorStub("constructor"), CALLER)));
        assertArrayEquals(frames(top, exists, init, CALLER), backend.unhooked(frames(top, exists, VECTOR_ABOVE, vectorStub("exists"),
                init, VECTOR_ABOVE, vectorStub("constructor"), CALLER)));
        // Under LSPosed
        assertArrayEquals(frames(top, exists, CALLER), backend.unhooked(frames(top, exists, HOOK_BRIDGE, PROCEED_ORIGINAL,
                PROCEED_HOOKER, DOPPEL, PROCEED_CHAIN, CALLBACK, stub("exists"), CALLER)));

        // One without a hook stays as it is, also with the reflection of the app
        StackTraceElement[] plain = frames(top, exists, VECTOR_ABOVE[0], CALLER);
        assertArrayEquals(plain, backend.unhooked(plain));
        // Of a script, which has no frame of the original method, the names of Doppel and LuaJ go
        StackTraceElement[] script = backend.unhooked(frames(top, new StackTraceElement("org.luaj.vm2.lib.jse.LuajavaLib", "invoke", "LuajavaLib.java", 200),
                DOPPEL, PROCEED_CHAIN, CALLBACK, stub("exists"), CALLER));
        assertArrayEquals(frames(top, PROCEED_CHAIN, CALLBACK, stub("exists"), CALLER), script);
    }

    // The cause of a report is the trace of the call which opened what was not closed, whose stack is gone
    @Test
    public void hookFramesOfCauseOfReport() throws Throwable {
        hookAlso(File.class.getMethod("exists"));
        StackTraceElement exists = new StackTraceElement("java.io.File", "exists", "File.java", 813);
        Throwable opened = new Throwable("Explicit termination method 'close' not called");
        opened.setStackTrace(frames(exists, VECTOR_ABOVE, vectorStub("exists"), CALLER));
        StackTraceElement[] finalizer = {new StackTraceElement("java.lang.Daemons$FinalizerDaemon", "doFinalize", "Daemons.java", 291)};
        Throwable report = new Throwable("report", opened);
        report.setStackTrace(finalizer);
        backend.hideHooks(report);
        assertArrayEquals(finalizer, report.getStackTrace());
        assertArrayEquals(frames(exists, CALLER), opened.getStackTrace());
    }

    // An exception made by a script has no frame of the method, one made under an earlier call of the hook from
    // elsewhere in the app does not end with the frames below this call
    @Test
    public void hookFramesKeptOfOtherExceptions() throws Throwable {
        Method member = File.class.getMethod("getCanonicalPath");
        StackTraceElement[] script = frames(
                new StackTraceElement("org.luaj.vm2.lib.jse.LuajavaLib", "invoke", "LuajavaLib.java", 200),
                new StackTraceElement("eu.faircode.xlua.XCore$5", "before", "XCore.java", 563),
                DOPPEL, PROCEED_CHAIN, CALLBACK, stub("getCanonicalPath"), CALLER);
        assertNull(ModernBackend.unhooked(script, here(script, DOPPEL), member));

        StackTraceElement[] trace = frames(new StackTraceElement("java.io.File", "getCanonicalPath", "File.java", 618),
                HOOK_BRIDGE, PROCEED_ORIGINAL, PROCEED_HOOKER, DOPPEL,
                PROCEED_CHAIN, CALLBACK, stub("getCanonicalPath"), CALLER);
        StackTraceElement[] other = frames(new StackTraceElement("java.io.File", "getCanonicalPath", "File.java", 618),
                HOOK_BRIDGE, PROCEED_ORIGINAL, PROCEED_HOOKER, DOPPEL, PROCEED_CHAIN, CALLBACK,
                stub("getCanonicalPath"), new StackTraceElement("com.example.probe.MainActivity", "onCreate", "MainActivity.java", 30),
                CALLER[1]);
        assertNull(ModernBackend.unhooked(other, here(trace, DOPPEL), member));
    }

    @Test
    public void thisObject() throws Throwable {
        List<Object> seen = new ArrayList<>();
        backend.hook(method, new XBackend.Callback() {
            @Override
            void before(XCall call) {
                seen.add(call.thisObject);
                assertSame(method, call.method);
            }
        });
        invoke("a", 1);
        assertEquals(1, seen.size());
        assertSame(this, seen.get(0));
    }

    // The hooks of a method are one of the framework, since each of its interceptors would make the stack deeper
    @Test
    public void hooksOfAMethodAreOneOfTheFramework() throws Throwable {
        List<String> events = new ArrayList<>();
        for (String name : new String[]{"1", "2", "3"})
            backend.hook(getClass().getMethod("target", String.class, int.class), new XBackend.Callback() {
                @Override
                void before(XCall call) {
                    events.add("before " + name + " " + call.args[0]);
                    call.args[0] = call.args[0] + name;
                }

                @Override
                void after(XCall call) {
                    events.add("after " + name + " " + call.args[0]);
                    call.setResult(call.getResult() + name);
                }
            });
        assertEquals(1, hookers);
        // Each has its own arguments, so the first one does not see what the later ones changed
        assertEquals("original321", invoke("a", 1));
        assertArrayEquals(new Object[]{"a123", 1}, originalArgs);
        assertEquals(Arrays.asList("before 1 a", "before 2 a1", "before 3 a12", "after 3 a123", "after 2 a12", "after 1 a1"), events);
    }

    // A script can hook the method which is called: the call goes on with the hooks it began with
    @Test
    public void hookedWhileCalled() throws Throwable {
        List<String> events = new ArrayList<>();
        backend.hook(method, new XBackend.Callback() {
            @Override
            void before(XCall call) {
                events.add("first");
                if (events.size() == 1)
                    backend.hook(method, new XBackend.Callback() {
                        @Override
                        void before(XCall call) {
                            events.add("second");
                        }
                    });
            }
        });
        invoke("a", 1);
        assertEquals(Arrays.asList("first"), events);
        invoke("a", 1);
        assertEquals(Arrays.asList("first", "first", "second"), events);
    }

    // A method the framework could not hook is not taken for hooked by the next hook
    @Test
    public void refusedByTheFramework() throws Throwable {
        refuses = new IllegalArgumentException("refused");
        XBackend.Callback callback = new XBackend.Callback() {
            @Override
            void after(XCall call) {
                call.setResult(call.getResult() + "+");
            }
        };
        assertSame(refuses, assertThrows(IllegalArgumentException.class, () -> backend.hook(method, callback)));
        refuses = null;
        backend.hook(method, callback);
        assertEquals(1, hookers);
        assertEquals("original+", invoke("a", 1));
    }

    // The frames of the hooks go once for all of them, also those of the exception a script replaces it with
    @Test
    public void exceptionWithoutHookFramesOfSeveralHooks() throws Throwable {
        targetThrows = true;
        List<StackTraceElement[]> seen = new ArrayList<>();
        for (int i = 0; i < 3; i++)
            backend.hook(method, new XBackend.Callback() {
                @Override
                void after(XCall call) {
                    seen.add(call.getThrowable().getStackTrace());
                    Throwable copy = new IllegalStateException("copy", call.getThrowable().getCause());
                    copy.setStackTrace(call.getThrowable().getStackTrace());
                    call.setThrowable(copy);
                }
            });
        StackTraceElement[] direct = new Throwable().getStackTrace();
        try {
            new Stub().target("a", 1);
            fail("No exception");
        } catch (IllegalStateException thrown) {
            assertEquals("copy", thrown.getMessage());
            seen.add(thrown.getStackTrace());
            seen.add(thrown.getCause().getStackTrace());
        }
        assertEquals(5, seen.size());
        for (StackTraceElement[] trace : seen)
            assertArrayEquals(Arrays.copyOfRange(direct, 1, direct.length), Arrays.copyOfRange(trace, 2, trace.length));
    }

    private enum Act {
        NOTHING, ARGUMENT_BEFORE, RESULT_BEFORE, EXCEPTION_BEFORE, FAILS_BEFORE, RESULT_AFTER, EXCEPTION_AFTER, FAILS_AFTER
    }

    // A hook which does one thing and tells what it sees
    private static XBackend.Callback acting(Act act, int id, List<String> events) {
        return new XBackend.Callback() {
            @Override
            void before(XCall call) {
                events.add("before " + id + Arrays.toString(call.args) + call.getResult() + call.getThrowable());
                if (act == Act.ARGUMENT_BEFORE)
                    call.args[0] = "changed " + id;
                else if (act == Act.RESULT_BEFORE)
                    call.setResult("before " + id);
                else if (act == Act.EXCEPTION_BEFORE)
                    call.setThrowable(new IllegalStateException("before " + id));
                else if (act == Act.FAILS_BEFORE)
                    throw new IllegalArgumentException("before " + id);
            }

            @Override
            void after(XCall call) {
                events.add("after " + id + Arrays.toString(call.args) + call.getResult() + call.getThrowable());
                if (act == Act.RESULT_AFTER)
                    call.setResult("after " + id);
                else if (act == Act.EXCEPTION_AFTER)
                    call.setThrowable(new IllegalStateException("after " + id));
                else if (act == Act.FAILS_AFTER)
                    throw new IllegalArgumentException("after " + id);
            }
        };
    }

    // The reference: each hook as an interceptor of its own, inside the one before it, like the framework runs them
    private Object nested(List<XBackend.Callback> callbacks, int index, Object[] args) throws Throwable {
        if (index == callbacks.size())
            return new FakeChain(this, args).proceed(args);
        XCall call = new XCall(method, this, args.clone());
        callbacks.get(index).before(call);
        if (!call.isReturnEarly()) {
            Object result = null;
            Throwable thrown = null;
            try {
                result = nested(callbacks, index + 1, call.args);
            } catch (Throwable ex) {
                thrown = ex;
            }
            call.setOutcome(result, thrown);
        }
        callbacks.get(index).after(call);
        if (call.hasThrowable())
            throw call.getThrowable();
        return call.getResult();
    }

    private interface Run {
        Object run() throws Throwable;
    }

    private static String outcome(Run run) {
        try {
            return "result " + run.run();
        } catch (Throwable ex) {
            return "exception " + ex;
        }
    }

    // Whatever up to three hooks of a method do, they and the caller see the same as with an interceptor for each of them
    @Test
    public void hooksRunLikeInterceptorsInsideEachOther() throws Exception {
        List<List<Act>> all = new ArrayList<>();
        for (Act a : Act.values()) {
            all.add(Arrays.asList(a));
            for (Act b : Act.values()) {
                all.add(Arrays.asList(a, b));
                for (Act c : Act.values())
                    all.add(Arrays.asList(a, b, c));
            }
        }
        for (Throwable original : new Throwable[]{null, new IllegalStateException("original")})
            for (List<Act> acts : all) {
                originalThrowable = original;
                setUp();
                List<String> expected = new ArrayList<>(), events = new ArrayList<>();
                List<XBackend.Callback> reference = new ArrayList<>();
                for (int i = 0; i < acts.size(); i++) {
                    reference.add(acting(acts.get(i), i, expected));
                    backend.hook(method, acting(acts.get(i), i, events));
                }
                originalArgs = null;
                expected.add(outcome(() -> nested(reference, 0, new Object[]{"a", 1})));
                expected.add(Arrays.toString(originalArgs));
                originalArgs = null;
                events.add(outcome(() -> invoke("a", 1)));
                events.add(Arrays.toString(originalArgs));
                assertEquals(acts + " " + original, expected, events);
            }
    }

    // Stands in for the stub LSPlant names after the hooked method
    private class Stub {
        @SuppressWarnings("UnusedReturnValue")
        Object target(Object... args) throws Throwable {
            return intercept(args);
        }
    }

    // Stands in for the frames of the framework which call the interceptor
    private Object intercept(Object... args) throws Throwable {
        return invoke(args);
    }

    private class FakeChain implements XposedInterface.Chain {
        private final Object thisObject;
        private final Object[] args;

        FakeChain(Object thisObject, Object[] args) {
            this.thisObject = thisObject;
            this.args = args;
        }

        @Override
        public Executable getExecutable() {
            return method;
        }

        @Override
        public Object getThisObject() {
            return thisObject;
        }

        @Override
        public List<Object> getArgs() {
            return Arrays.asList(args.clone());
        }

        @Override
        public Object getArg(int index) {
            return args[index];
        }

        @Override
        public Object proceed() throws Throwable {
            return proceed(args);
        }

        @Override
        public Object proceed(Object[] args) throws Throwable {
            originalArgs = args.clone();
            if (originalThrowable != null)
                throw originalThrowable;
            if (targetThrows)
                return target((String) args[0], (int) args[1]);
            return originalResult;
        }

        @Override
        public Object proceedWith(Object thisObject) throws Throwable {
            return proceed(args);
        }

        @Override
        public Object proceedWith(Object thisObject, Object[] args) throws Throwable {
            return proceed(args);
        }
    }
}
