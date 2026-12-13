package eu.faircode.xlua;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.content.ContextWrapper;

import org.json.JSONObject;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

// Definitions of the same class are resolved once, all to the same name, see XProvider.loadHooks
public class ResolveClassNameTest {
    private static XHook hook(String name, String className) throws Exception {
        return XHook.fromJSONObject(new JSONObject()
                .put("collection", "Privacy").put("group", "Test").put("name", name).put("author", "test")
                .put("className", className).put("methodName", "m").put("parameterTypes", new org.json.JSONArray())
                .put("minSdk", 28).put("luaScript", "function after() end"));
    }

    @Test
    public void eachClassIsResolvedOnce() throws Exception {
        int[] lookups = new int[1];
        Context context = new ContextWrapper(null) {
            @Override
            public String getSystemServiceName(Class<?> cls) {
                lookups[0]++;
                return "service";
            }

            @Override
            public Context getApplicationContext() {
                return this;
            }

            @Override
            public Object getSystemService(String name) {
                return new StringBuilder();
            }
        };
        Map<String, String> resolved = new HashMap<>();
        XHook a = hook("a", "java.lang.CharSequence");
        XHook b = hook("b", "java.lang.CharSequence");
        XHook missing1 = hook("c", "com.example.Missing");
        XHook missing2 = hook("d", "com.example.Missing");
        for (XHook hook : new XHook[]{a, b, missing1, missing2})
            hook.resolveClassName(context, resolved);

        assertEquals(1, lookups[0]);
        assertEquals("java.lang.StringBuilder", a.getResolvedClassName());
        assertEquals("java.lang.StringBuilder", b.getResolvedClassName());
        assertEquals("com.example.Missing", missing1.getResolvedClassName());
        assertEquals("com.example.Missing", missing2.getResolvedClassName());
    }
}
