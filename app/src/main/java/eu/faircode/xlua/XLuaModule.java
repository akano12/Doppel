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

import android.os.Process;

import androidx.annotation.NonNull;

import io.github.libxposed.api.XposedModule;

// Entry point for the modern libxposed API (META-INF/xposed/java_init.list)
// https://github.com/libxposed/api
// The framework instantiates the module and attaches itself before onModuleLoaded.
public class XLuaModule extends XposedModule {
    private boolean systemServer = false;
    private XCore core = null;
    private boolean hooked = false;

    @Override
    public void onModuleLoaded(@NonNull ModuleLoadedParam param) {
        systemServer = param.isSystemServer();
        if (systemServer)
            XLog.inSystemServer();
        core = new XCore(new ModernBackend(this, systemServer ? null : new BatchLibrary(getModuleApplicationInfo().sourceDir)));
        XCore.log("Loaded in " + param.getProcessName() + ":" + Process.myUid() +
                " framework=" + getFrameworkName() + " " + getFrameworkVersion() + " api=" + getApiVersion());
    }

    @Override
    public void onSystemServerStarting(@NonNull SystemServerStartingParam param) {
        if (core == null)
            return;
        try {
            core.hookAndroid(param.getClassLoader());
        } catch (Throwable ex) {
            XCore.log(ex);
        }
    }

    @Override
    public void onPackageReady(@NonNull PackageReadyParam param) {
        if (core == null)
            return;
        String packageName = param.getPackageName();
        // The settings provider is loaded into system server, which has the scope 'system'
        if (hooked || !(systemServer
                ? XCore.SETTINGS_PACKAGE.equals(packageName)
                : XCore.isApp(packageName, param.isFirstPackage())))
            return;
        // Once: Vector calls this, against the API, each time the class loader of a package is updated (LoadedApk
        // .updateApplicationInfo), like after each change of an overlay of Android, as for the colors of a wallpaper, and
        // each call would add the same hooks again
        hooked = true;
        try {
            if (systemServer)
                core.hookSettings(param.getClassLoader());
            else
                core.hookApplication(packageName, param.getClassLoader());
        } catch (Throwable ex) {
            XCore.log(ex);
        }
    }
}
