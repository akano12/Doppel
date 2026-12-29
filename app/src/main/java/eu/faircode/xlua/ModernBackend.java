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

import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Member;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import hook.Interceptor;
import io.github.libxposed.api.XposedInterface;

// The libxposed API of LSPosed and Vector
// https://github.com/libxposed/api
class ModernBackend implements XBackend {
    private static final String TAG = "XLua.Modern";

    private final XposedInterface xposed;
    // The hooks of each method, of which the framework has one, see Hooks
    private final Map<Member, Hooks> hooked = new ConcurrentHashMap<>();

    ModernBackend(XposedInterface xposed) {
        this.xposed = xposed;
    }

    @Override
    public void hook(Member member, Callback callback) {
        hooked.computeIfAbsent(member, Hooks::new).add(callback);
    }

    // All hooks of a method, as one interceptor of the framework: each restricted group hooks the same methods, and an
    // interceptor for each of them would put its frames on the stack one inside the other, so the walk of the stack for an
    // exception, like of a file which does not exist, or by a script took most of a call of a method with many hooks. They
    // run like interceptors inside each other, the first one hooked outermost: before in this order until one of them
    // answers, the method unless one did, and after in the reverse order for those whose before ran.
    private final class Hooks implements Interceptor.Hooks {
        private final Member member;
        // Replaced as a whole, so a call runs the hooks there were when it began
        private volatile Callback[] callbacks = new Callback[0];

        Hooks(Member member) {
            this.member = member;
        }

        synchronized void add(Callback callback) {
            Callback[] before = callbacks;
            Callback[] added = Arrays.copyOf(before, before.length + 1);
            added[before.length] = callback;
            // First, as the method can be called as soon as it is hooked
            callbacks = added;
            if (before.length == 0)
                try {
                    // Callbacks handle and report their own errors, so exceptions thrown here are intended:
                    // exceptions of scripts, like for a blocked camera, and exceptions of the original method.
                    // The protective mode would swallow them and call the original method instead.
                    xposed.hook((Executable) member)
                            .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                            .intercept(new Interceptor(this));
                } catch (Throwable ex) {
                    callbacks = before;
                    throw ex;
                }
        }

        @Override
        public Interceptor.Call before(XposedInterface.Chain chain) {
            return new Running(member, callbacks, chain);
        }
    }

    // A call of a hooked method, from the first before to the last after
    private static final class Running implements Interceptor.Call {
        private final Member member;
        private final Object thisObject;
        private final Callback[] callbacks;
        private final XCall[] calls;
        private Object[] args;
        // A result set before skips the hooks after this one and the original method, but its after is still called
        private boolean answered = false;
        private Throwable failed = null; // By the before which answered
        private int last = -1;
        private final XCore.Argument argument = XCore.Argument.begin();

        Running(Member member, Callback[] callbacks, XposedInterface.Chain chain) {
            this.member = member;
            this.thisObject = chain.getThisObject();
            this.callbacks = callbacks;
            this.calls = new XCall[callbacks.length];
            this.args = chain.getArgs().toArray();
            while (!answered && ++last < callbacks.length) {
                // Its own arguments, so a hook does not see what a later one changes
                XCall call = new XCall(member, thisObject, last == 0 ? args : args.clone(), argument);
                try {
                    callbacks[last].before(call);
                    calls[last] = call;
                    answered = call.isReturnEarly();
                } catch (Throwable ex) {
                    failed = ex;
                    answered = true;
                }
                args = call.args;
            }
        }

        @Override
        public Object[] getArgs() {
            return (answered ? null : args);
        }

        @Override
        public Object after(Object result, Throwable thrown) throws Throwable {
            argument.end();
            if (answered)
                thrown = failed;

            Throwable hidden = null;
            StackTraceElement[] here = null;
            // An exception whose constructor is hooked, like MediaCodec.CryptoException, has the frames too, though not thrown
            if (thrown == null && !answered && thisObject instanceof Throwable && member instanceof Constructor)
                try {
                    here = here();
                    hideMade((Throwable) thisObject, member, here);
                } catch (Throwable ignored) {
                }
            for (int i = Math.min(last, callbacks.length - 1); ; i--) {
                // Before after, so a copy a script makes of it, like with another message, has none either: setResult takes
                // the frames of Doppel out of the copy by their names, after which the others are no longer found by their
                // place. The stack is walked on the way out of an exception only, which costs about as much as making it,
                // and once for all hooks; an exception of the app's own class which refuses, or a stack too deep to walk,
                // is thrown as it is.
                if (thrown != null && thrown != hidden) {
                    hidden = thrown;
                    try {
                        if (here == null)
                            here = here();
                        hideHook(thrown, member, here);
                    } catch (Throwable ignored) {
                    }
                }
                if (i < 0)
                    break;

                XCall call = calls[i];
                if (call == null) // Its before failed
                    continue;
                if (!call.isReturnEarly())
                    call.setOutcome(result, thrown);
                try {
                    callbacks[i].after(call);
                    result = call.getResult();
                    thrown = call.getThrowable();
                } catch (Throwable ex) {
                    result = null;
                    thrown = ex;
                }
            }
            if (thrown != null)
                throw thrown;
            return result;
        }

        // The stack from the interceptor down, empty when it is not on it
        private static StackTraceElement[] here() {
            StackTraceElement[] trace = new Throwable().getStackTrace();
            int interceptor = 0;
            while (interceptor < trace.length && !Interceptor.isFrame(trace[interceptor]))
                interceptor++;
            return Arrays.copyOfRange(trace, interceptor, trace.length);
        }
    }

    @Override
    public boolean deoptimize(Member member) {
        return xposed.deoptimize((Executable) member);
    }

    // Preferences of the module which the framework keeps: the manager writes them, see Scope, a hooked process reads them
    static final String SCOPE_GROUP = "scope";
    static final String SCOPE_KEY = "key";

    @Override
    public String getScopeKey() {
        try {
            return xposed.getRemotePreferences(SCOPE_GROUP).getString(SCOPE_KEY, null);
        } catch (Throwable ex) {
            // Like a framework which keeps no preferences: the scope the manager told counts then
            XCore.log(ex);
            return null;
        }
    }

    // On a device without Doppel the stack trace of an exception of a method goes from the method straight to its caller.
    // The frames in between are those of the hook: the call of the original method by the framework, the interceptors
    // and the stub which LSPlant made to stand in for the method. An exception made under this call, so its trace ends with
    // the frames below here, loses them, and so do its causes and suppressed ones.
    // shortcut: an exception a script makes has no frame of the method to keep and keeps its frames, and so does a trace
    // taken inside the method, like by a callback of the app it calls, where only the framework hides them, like LSPosed
    // 2.2.1, but not Vector 2.2; none of them names Doppel in a release build, see Interceptor. Upgrade when an app is seen
    // looking at them; the reports of StrictMode, which are such traces, lose them in hideHooks
    static void hideHook(Throwable ex, Member member, StackTraceElement[] here) {
        for (Throwable next : Util.withCauses(ex)) {
            StackTraceElement[] trace = unhooked(next.getStackTrace(), here, member);
            if (trace != null)
                next.setStackTrace(trace);
        }
    }

    // The trace without the frames of the hook, or null when it was not made under the call whose stack is here,
    // with here[0] the frame of the interceptor; the frames are found by their place, since the framework's
    // are obfuscated and a release build renames the one of the interceptor
    static StackTraceElement[] unhooked(StackTraceElement[] trace, StackTraceElement[] here, Member member) {
        if (!madeUnder(trace, here))
            return null;
        int interceptor = trace.length - here.length;

        // The original method is the nearest frame above the interceptor which has its class and name
        boolean constructor = (member instanceof Constructor);
        String cls = member.getDeclaringClass().getName();
        String name = (constructor ? "<init>" : member.getName());
        int original = interceptor - 1;
        while (original >= 0 && !(cls.equals(trace[original].getClassName()) && name.equals(trace[original].getMethodName())))
            original--;
        if (original < 0)
            return null;

        int stub = stub(here, member);
        if (stub < 0)
            return null;

        int below = here.length - stub - 1;
        StackTraceElement[] result = new StackTraceElement[original + 1 + below];
        System.arraycopy(trace, 0, result, 0, original + 1);
        System.arraycopy(trace, trace.length - below, result, original + 1, below);
        return result;
    }

    // A trace which is not made under a call the caller knows: the one of a report of StrictMode has the frames of each
    // hooked method on the stack, and its cause can be the trace of an earlier call, like the one which opened a file
    // which was not closed
    @Override
    public void hideHooks(Throwable ex) {
        for (Throwable next : Util.withCauses(ex)) {
            StackTraceElement[] trace = next.getStackTrace();
            StackTraceElement[] kept = unhooked(trace);
            if (kept.length != trace.length)
                next.setStackTrace(kept);
        }
    }

    // The trace without the frames of all hooks in it. Around each interceptor of Doppel, up to the next one, the original
    // method above it and the stub below it are the nearest frames with the same name of which the upper one is of a
    // hooked method: the frames of the framework repeat names too. Frames of a hook without both, like those of a trace a
    // script made, go by their names.
    StackTraceElement[] unhooked(StackTraceElement[] trace) {
        List<StackTraceElement> kept = new ArrayList<>();
        int from = 0; // The first frame which is not kept or left out yet
        for (int i = 0; i < trace.length; i++) {
            if (!Interceptor.isFrame(trace[i]))
                continue;
            for (int stub = i + 1, original = -1; original < 0 && stub < trace.length && !Interceptor.isFrame(trace[stub]); stub++) {
                original = original(trace, from, i, trace[stub].getMethodName());
                if (original >= 0) {
                    kept.addAll(Arrays.asList(trace).subList(from, original + 1));
                    from = stub + 1;
                }
            }
        }
        kept.addAll(Arrays.asList(trace).subList(from, trace.length));
        return XParam.withoutHookFrames(kept.toArray(new StackTraceElement[0]));
    }

    // The nearest frame of a hooked method above the interceptor whose stub has this name, or -1
    private int original(StackTraceElement[] trace, int from, int interceptor, String stub) {
        String name = ("constructor".equals(stub) ? "<init>" : stub);
        for (int i = interceptor - 1; i >= from && !Interceptor.isFrame(trace[i]); i--)
            if (name.equals(trace[i].getMethodName()) && isHooked(trace[i].getClassName(), name))
                return i;
        return -1;
    }

    private boolean isHooked(String cls, String name) {
        for (Member member : hooked.keySet())
            if (cls.equals(member.getDeclaringClass().getName()) &&
                    name.equals(member instanceof Constructor ? "<init>" : member.getName()))
                return true;
        return false;
    }

    // The trace of an exception starts below the frames of its own class and the classes it extends, like its constructors
    static void hideMade(Throwable made, Member constructor, StackTraceElement[] here) {
        StackTraceElement[] trace = made.getStackTrace();
        int stub = stub(here, constructor);
        if (stub < 0 || !madeUnder(trace, here))
            return;
        int from = trace.length - here.length + stub + 1;
        while (from < trace.length && isClassOf(made, trace[from].getClassName()))
            from++;
        made.setStackTrace(Arrays.copyOfRange(trace, from, trace.length));
    }

    private static boolean isClassOf(Throwable made, String name) {
        for (Class<?> cls = made.getClass(); cls != Object.class; cls = cls.getSuperclass())
            if (cls.getName().equals(name))
                return true;
        return false;
    }

    // Whether the trace ends with the frames below here[0], the interceptor
    private static boolean madeUnder(StackTraceElement[] trace, StackTraceElement[] here) {
        int interceptor = trace.length - here.length;
        if (interceptor < 1)
            return false;
        for (int i = 1; i < here.length; i++)
            if (!here[i].equals(trace[interceptor + i]))
                return false;
        return true;
    }

    // The stub is the first frame below the interceptor, here[0], with the name LSPlant gives it, the one of the method or
    // "constructor"; without it only the frame of the interceptor goes. -1 when the interceptor is not on the stack
    private static int stub(StackTraceElement[] here, Member member) {
        String name = (member instanceof Constructor ? "constructor" : member.getName());
        for (int i = 1; i < here.length; i++)
            if (name.equals(here[i].getMethodName()))
                return i;
        return here.length == 0 ? -1 : 0;
    }

    @Override
    public void log(String message) {
        xposed.log(Log.INFO, TAG, message);
    }

    @Override
    public void log(Throwable ex) {
        xposed.log(Log.ERROR, TAG, String.valueOf(ex.getMessage()), ex);
    }
}
