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

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// The integrity protection of Google Play in the libraries of an app, see Protection
class ProtectionTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun apk(name: String, vararg entries: String): String {
        val file = folder.newFile(name)
        ZipOutputStream(file.outputStream()).use { zip ->
            for (entry in entries) {
                zip.putNextEntry(ZipEntry(entry))
                zip.write(1)
                zip.closeEntry()
            }
        }
        return file.path
    }

    private fun libraries(vararg names: String): String {
        val dir = folder.newFolder()
        for (name in names)
            File(dir, name).writeText("")
        return dir.path
    }

    // Like an install from Play, which keeps the libraries in the split of the ABI
    @Test fun libraryInTheSplitOfTheAbi() {
        val base = apk("base.apk", "classes.dex", "AndroidManifest.xml")
        val split = apk("split_config.arm64_v8a.apk", "lib/arm64-v8a/libpairipcore.so", "lib/arm64-v8a/libmain.so")
        assertTrue(Protection.detects(libraries(), listOf(base, split)))
    }

    @Test fun libraryInTheBaseApk() {
        assertTrue(Protection.detects(null, listOf(apk("base.apk", "lib/x86_64/libpairipcore.so"))))
    }

    @Test fun libraryExtracted() {
        assertTrue(Protection.detects(libraries("libpairipcore.so"), listOf(apk("base.apk", "classes.dex"))))
    }

    @Test fun otherLibrariesAreNoProtection() {
        val base = apk("base.apk", "lib/arm64-v8a/libmain.so", "assets/libpairipcore.so.txt")
        assertFalse(Protection.detects(libraries("libmain.so"), listOf(base)))
    }

    // Only a native library counts, not a file of that name elsewhere in the APK
    @Test fun fileOutsideTheLibrariesIsNoProtection() {
        assertFalse(Protection.detects(null, listOf(apk("base.apk", "assets/libpairipcore.so"))))
    }

    @Test fun unreadableApkTellsNothing() {
        val broken = folder.newFile("broken.apk").apply { writeText("not a zip") }.path
        val missing = File(folder.root, "missing.apk").path
        assertFalse(Protection.detects(null, listOf(broken, missing)))
        assertTrue(Protection.detects(null, listOf(broken, apk("split.apk", "lib/arm64-v8a/libpairipcore.so"))))
    }
}
