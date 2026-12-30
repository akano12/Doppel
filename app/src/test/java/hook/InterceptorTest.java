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

import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// What of Doppel an app finds on its stack while a hooked method runs
public class InterceptorTest {
    private static StackTraceElement frame(String cls, String method) {
        return new StackTraceElement(cls, method, "SourceFile", 12);
    }

    // The names of the packages of Doppel are kept in a release build, see proguard-rules.pro
    @Test
    public void nameDoesNotTellOfDoppel() {
        String name = Interceptor.class.getName();
        assertFalse(name, name.startsWith("eu.faircode.xlua."));
        assertFalse(name, name.toLowerCase().contains("doppel") || name.toLowerCase().contains("xposed"));
    }

    // R8 keeps the names of the classes in the signature of a native method, so with this one a release build would not
    // rename it
    @Test
    public void notNamedByNativeMethods() throws Exception {
        for (Method method : Class.forName("eu.faircode.xlua.BatchLibrary").getDeclaredMethods())
            if (Modifier.isNative(method.getModifiers()))
                assertFalse(method.toString(), method.toString().contains(Interceptor.class.getName()));
    }

    @Test
    public void onlyItsOwnFrame() {
        assertTrue(Interceptor.isFrame(frame(Interceptor.class.getName(), "intercept")));
        assertFalse(Interceptor.isFrame(frame(Interceptor.class.getName(), "isFrame")));
        assertFalse(Interceptor.isFrame(frame("okhttp3.internal.http.CallServerInterceptor", "intercept")));
    }
}
