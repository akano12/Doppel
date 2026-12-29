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

import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Map;

// What the engine needs of the framework which hooks methods, so tests can stand in for it, see ModernBackend
interface XBackend {
    void hook(Member member, Callback callback) throws Throwable;

    // Hooks which are installed together, which can be much faster than one after the other
    interface Batch {
        // Can hook at once, or fail to
        void hook(Member member, Callback callback) throws Throwable;

        // Hooks what is not hooked yet, and returns the errors of the methods which could not be
        Map<Member, Throwable> install();
    }

    default Batch batch() {
        return new Batch() {
            @Override
            public void hook(Member member, Callback callback) throws Throwable {
                XBackend.this.hook(member, callback);
            }

            @Override
            public Map<Member, Throwable> install() {
                return Collections.emptyMap();
            }
        };
    }

    // Runs the method in the interpreter, which calls the methods it calls through their hooks, also those which
    // the boot image compiled into it; false when the framework cannot
    default boolean deoptimize(Member member) throws Throwable {
        return false;
    }

    // Takes the frames of the hooks out of the stack trace of an exception and of its causes, wherever it was made
    default void hideHooks(Throwable ex) {
    }

    // The key which the manager left with the framework for the processes the framework loads the module into, which no
    // other app can read, see XProvider.joinScope; null when there is none
    default String getScopeKey() {
        return null;
    }

    void log(String message);

    void log(Throwable ex);

    // Hook all methods with the given name declared by the class, the number of which it returns; abstract methods have
    // no code to hook
    default int hookAll(Class<?> cls, String name, Callback callback) throws Throwable {
        int hooked = 0;
        for (Method method : cls.getDeclaredMethods())
            if (method.getName().equals(name) && !Modifier.isAbstract(method.getModifiers())) {
                hook(method, callback);
                hooked++;
            }
        return hooked;
    }

    abstract class Callback {
        void before(XCall call) throws Throwable {
        }

        void after(XCall call) throws Throwable {
        }
    }
}
