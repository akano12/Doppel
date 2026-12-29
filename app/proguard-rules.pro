# https://developer.android.com/build/shrink-code

# Preserve the line number information for debugging stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Doppel
# XLuaModule is the entry point (META-INF/xposed/java_init.list),
# XHook and XParam are accessed from Lua scripts by reflection
-keep class eu.faircode.xlua.XLuaModule { *; }
-keep class eu.faircode.xlua.XHook { *; }
-keep class eu.faircode.xlua.XParam { *; }
# Readable stack traces in the errors shown by the app and in the crashes of a problem report (Crashes), the code is small;
# XParam.withoutHookFrames finds the frames of the engine and of LuaJ by these names. Not of hook.Interceptor, which stays on
# the stack of hooked methods, where apps find it
-keepnames class eu.faircode.xlua.** { *; }
# The stubs of the library (app/src/main/cpp) call this method, and the library sets this field; the class is still renamed
-keepclassmembers class hook.Interceptor {
    public java.lang.Object intercept(java.lang.Object[]);
    private java.lang.reflect.Method backup;
}

# LuaJ creates these library functions by reflection (LibFunction.bind), the rest can be shrunk;
# no wildcard, it would also keep DebugLib, which XCore loads only in debug builds
-keepclassmembers class org.luaj.vm2.lib.Bit32Lib$Bit32LibV,org.luaj.vm2.lib.Bit32Lib$Bit32Lib2,org.luaj.vm2.lib.jse.LuajavaLib { <init>(); }
-keepnames class org.luaj.vm2.** { *; }
