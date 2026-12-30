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

package hook;

import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

import io.github.libxposed.api.XposedInterface;

// The only code of Doppel which stays on the stack while a hooked method runs. There an app can find it: in a stack trace
// it takes in code of its own which the method calls, where the library does not hide the frames of hooks, with StackWalker
// from Android 14 also where it does, and in the stacks of all threads Android writes when the app does not respond (ApplicationExitInfo
// .getTraceInputStream). So its name must not tell of Doppel: it is outside eu.faircode.xlua, whose names
// proguard-rules.pro keeps, and a release build renames it.
public final class Interceptor implements XposedInterface.Hooker {
    // The hooks of a method
    public interface Hooks {
        // Runs what the hooks do before the method, with null as the object of a static one
        Call before(Object thisObject, Object[] args);
    }

    // One call of the method
    public interface Call {
        // For the method, or null when a hook answered in its place
        Object[] getArgs();

        // Runs what the hooks do after the method, and returns or throws what the caller gets
        Object after(Object result, Throwable thrown) throws Throwable;
    }

    private final Hooks hooks;
    private final boolean isStatic;
    // The original method, set by the library before it hooks the method, see BatchLibrary; null with the framework
    @SuppressWarnings("unused")
    private Method backup;

    public Interceptor(Executable method, Hooks hooks) {
        this.hooks = hooks;
        this.isStatic = Modifier.isStatic(method.getModifiers());
    }

    // Whether the library hooked the method
    public boolean isInstalled() {
        return backup != null;
    }

    // Called by the stub of the library in place of the method, with its object first unless it is static
    @SuppressWarnings("unused")
    public Object intercept(Object[] all) throws Throwable {
        Object thisObject = (isStatic ? null : all[0]);
        Call call = hooks.before(thisObject, isStatic ? all : Arrays.copyOfRange(all, 1, all.length));
        Object[] args = call.getArgs();
        Object result = null;
        Throwable thrown = null;
        if (args != null)
            try {
                result = backup.invoke(thisObject, args);
            } catch (InvocationTargetException ex) {
                thrown = ex.getCause();
            } catch (Throwable ex) {
                thrown = ex;
            }
        return call.after(result, thrown);
    }

    @Override
    public Object intercept(XposedInterface.Chain chain) throws Throwable {
        Call call = hooks.before(chain.getThisObject(), chain.getArgs().toArray());
        Object[] args = call.getArgs();
        Object result = null;
        Throwable thrown = null;
        if (args != null)
            try {
                result = chain.proceed(args);
            } catch (Throwable ex) {
                thrown = ex;
            }
        return call.after(result, thrown);
    }

    // Whether a frame of a stack trace is the one of intercept: by the name of the class in this build, since an app can
    // have methods named intercept too, like the interceptors of OkHttp
    public static boolean isFrame(StackTraceElement frame) {
        return "intercept".equals(frame.getMethodName()) && Interceptor.class.getName().equals(frame.getClassName());
    }
}
