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

package eu.faircode.xlua

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.Log
import java.io.File
import java.util.zip.ZipFile

// Whether an app has the integrity protection of Google Play (pairip), which checks its process natively when it starts
// and crashes it on purpose when it finds a hooking framework: such an app crashes as soon as it is in the scope, also
// without any restriction, before a hook of Doppel runs, see the FAQ. Its library is extracted to the folder of the
// native libraries, or kept uncompressed in an APK of the app, like the split of the ABI of an install from Play.
object Protection {
    private const val TAG = "XLua.Protection"

    // The native library of pairip
    internal const val LIBRARY = "libpairipcore.so"

    // Reads the APKs of the app, so not on the main thread
    fun detects(context: Context, packageName: String): Boolean =
        try {
            detects(Util.getApplicationInfo(context.packageManager, packageName, 0))
        } catch (ignored: PackageManager.NameNotFoundException) {
            false
        }

    fun detects(app: ApplicationInfo): Boolean =
        detects(app.nativeLibraryDir, listOfNotNull(app.sourceDir) + (app.splitSourceDirs?.toList() ?: emptyList()))

    internal fun detects(libraryDir: String?, apks: List<String>): Boolean {
        if (libraryDir != null && File(libraryDir, LIBRARY).exists())
            return true
        // An APK which cannot be read, like one of an app being updated, tells nothing
        return apks.any { apk ->
            try {
                ZipFile(apk).use { zip ->
                    zip.entries().asSequence().any { it.name.startsWith("lib/") && it.name.endsWith("/$LIBRARY") }
                }
            } catch (ex: Exception) {
                Log.w(TAG, "$apk: $ex")
                false
            }
        }
    }
}
