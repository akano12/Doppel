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
import android.content.Context;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;

import hook.Interceptor;

// Hooks many methods at once with a library of Doppel's own, see app/src/main/cpp: the framework takes one after the other,
// which made an app with thousands of hooks start up to seconds later. The framework hooks what the library does not.
class BatchLibrary {
    // How the names of the classes of its stubs begin, see batch.cpp
    static final String STUBS = "$Proxy";

    private static volatile String apk = null;
    private static volatile String abi = null;

    // With the APK of the module; before any hook, since scripts change the fields of Build
    BatchLibrary(String apk) {
        String[] abis = (Process.is64Bit() ? Build.SUPPORTED_64_BIT_ABIS : Build.SUPPORTED_32_BIT_ABIS);
        BatchLibrary.abi = (abis == null || abis.length == 0 ? null : abis[0]);
        BatchLibrary.apk = apk;
    }

    // The first use loads it, which fails where the package has none for the processor or it does not know the ART
    private static final class Loaded {
        static final Method CALLBACK;
        static final Field BACKUP;

        static {
            try {
                CALLBACK = Interceptor.class.getDeclaredMethod("intercept", Object[].class);
                BACKUP = Interceptor.class.getDeclaredField("backup");
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException(ex);
            }
            load();
        }

        // Android writes to the log which library it loads, and for the first one of a class loader also where that has its
        // libraries, and an app can read its own log. So the path is the one of the open file and not of the APK, which names
        // Doppel, and it is loaded like by a class of Android, whose class loader has its place already. The library finds
        // this class by the class loader of the thread, and hides the APK itself, see batch.cpp.
        // Android blocks load0 for apps with target SDK 28 and later, but not for modules, tried with an app with target SDK 36
        // on Android 9 to 17. Without it the framework hooks all methods.
        @SuppressLint({"DiscouragedPrivateApi", "SoonBlockedPrivateApi"})
        private static void load() {
            Thread thread = Thread.currentThread();
            ClassLoader loader = thread.getContextClassLoader();
            try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(new File(apk), ParcelFileDescriptor.MODE_READ_ONLY)) {
                thread.setContextClassLoader(BatchLibrary.class.getClassLoader());
                Method load = Runtime.class.getDeclaredMethod("load0", Class.class, String.class);
                load.setAccessible(true);
                load.invoke(Runtime.getRuntime(), Context.class, "/proc/self/fd/" + fd.getFd() + "!/lib/" + abi + "/libbatch.so");
            } catch (IOException | ReflectiveOperationException ex) {
                throw new IllegalStateException(ex);
            } finally {
                thread.setContextClassLoader(loader);
            }
        }
    }

    // Whether the hook of the method stays. ART sets the entry point of a static method again when its class is initialized,
    // and the code of a native one when its library registers it, which the framework handles in its own hooks of ART and the
    // library does not, see batch.cpp. It also makes the stub of a method of a java.lang.reflect.Proxy in another way.
    boolean canHook(Executable method) {
        Class<?> cls = method.getDeclaringClass();
        boolean isNative = Modifier.isNative(method.getModifiers());
        if (Proxy.isProxyClass(cls) || (isNative && cls.getClassLoader() != Object.class.getClassLoader()))
            return false;
        return (!isNative && !Modifier.isStatic(method.getModifiers())) || isInitialized(cls);
    }

    boolean isInitialized(Class<?> cls) {
        return Loaded.CALLBACK != null && nativeInitialized(cls);
    }

    // Hooks each method with the interceptor at the same place; Interceptor.isInstalled tells which ones it could not, like one
    // which another module hooked before
    void hook(Executable[] methods, Interceptor[] interceptors) {
        nativeHook(methods, interceptors, Loaded.CALLBACK, Loaded.BACKUP);
    }

    // What makes the frames of the traces of an app, of an exception and of a thread, the same on Android 9 to 17; empty where
    // one of them cannot be hooked
    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi"})
    Executable[] traces() {
        try {
            Executable[] traces = {
                    Throwable.class.getDeclaredMethod("nativeGetStackTrace", Object.class),
                    Class.forName("dalvik.system.VMStack").getDeclaredMethod("getThreadStackTrace", Thread.class)};
            for (Executable trace : traces)
                if (!canHook(trace))
                    return new Executable[0];
            return traces;
        } catch (ReflectiveOperationException ex) {
            return new Executable[0];
        }
    }

    // Like XBackend.deoptimize, for a method the library hooked
    boolean deoptimize(Executable method) {
        return Loaded.CALLBACK != null && nativeDeoptimize(method);
    }

    // Not of interceptors: R8 keeps the names of the classes a native method names, so apps would find that of Interceptor
    private static native int nativeHook(Executable[] methods, Object[] interceptors, Method callback, Field backup);

    private static native boolean nativeDeoptimize(Executable method);

    private static native boolean nativeInitialized(Class<?> cls);
}
