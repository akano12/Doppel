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

import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.system.ErrnoException;
import android.system.Os;
import android.system.StructStat;

import org.junit.Test;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.ZeroArgFunction;
import org.luaj.vm2.lib.jse.CoerceJavaToLua;
import org.luaj.vm2.lib.jse.CoerceLuaToJava;
import org.luaj.vm2.lib.jse.JsePlatform;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

// Lua values set by scripts are converted to the types of the hooked methods,
// and scripts hide the packages of other apps
public class XParamTest {
    private static final int UID = 10123;

    @SuppressWarnings("unused")
    private static String field;

    @SuppressWarnings("unused")
    public static Object replaced(Object value) {
        return value;
    }

    @SuppressWarnings("unused")
    public static int count(int value, String text) {
        return value;
    }

    @SuppressWarnings("unused")
    public static void run() {
    }

    // Like NetworkStats.Bucket: private fields, a long among them, and constants
    private static class Bucket {
        @SuppressWarnings("unused")
        public static final int STATE_ALL = -1;
        private int uid;
        private long end;
    }

    // Like a bucket of a subclass an app passes
    private static class AppBucket extends Bucket {
    }

    // The fields of a class are copied exactly, a long past 2^53 too, which a Lua number is not after arithmetic, also into a subclass;
    // a class of which reflection reaches no fields fails, like the hidden API rules leave them out
    @Test
    public void copyFields() throws Exception {
        Bucket from = new Bucket();
        from.uid = 10200;
        from.end = (1L << 53) + 1;
        Bucket to = new AppBucket();
        XParam.copyFields(Bucket.class, from, to);
        assertEquals(10200, to.uid);
        assertEquals(9007199254740993L, to.end);
        try {
            XParam.copyFields(AppBucket.class, from, to);
            fail("Copied no fields");
        } catch (NoSuchFieldException ignored) {
        }
    }

    // Like a StructStatVfs, of which the fields are final, which ART lets reflection set once accessible; not final
    // here, since newer JVMs warn about it and will refuse it
    private static class StatVfs {
        public long f_fsid;

        StatVfs(long fsid) {
            f_fsid = fsid;
        }
    }

    private static long fake(long real, String seed, int bits) throws Throwable {
        StatVfs vfs = new StatVfs(real);
        long fake = XParam.fakeLong(vfs, StatVfs.class.getField("f_fsid"), seed, bits);
        assertEquals(fake, vfs.f_fsid);
        return fake;
    }

    // A fake long is exact past 2^53, which a Lua number is not after arithmetic: ids which differ in the low bits only, or of which
    // the sign is set, like the id of a file system of a UUID, give their own fakes, the same for the same id and seed,
    // and fit the width of a 32-bit process. In 64 bits they have the forms of bionic, which sign extends the low int:
    // bit 31 clear, or bit 31 set and the high half all ones; both come out.
    @Test
    public void fakeLong() throws Throwable {
        long one = fake((1L << 60) + 1, "id", 64);
        long two = fake((1L << 60) + 2, "id", 64);
        long negative = fake(0xffffffffd3609fe8L, "id", 64);
        assertNotEquals(one, two);
        assertNotEquals(one, negative);
        boolean set = false;
        boolean clear = false;
        for (long real : new long[]{0xffffffffd3609fe8L, 0xffffffff8cf62429L, 0x8b5c283902ba2bd9L, 1L << 40, 1})
            for (int i = 0; i < 16; i++) {
                long fake = fake(real, "id" + i, 64);
                assertTrue(Long.toHexString(fake), (fake & 0x80000000L) == 0 || (fake >>> 32) == 0xffffffffL);
                set |= (fake & 0x80000000L) != 0;
                clear |= (fake & 0x80000000L) == 0 && (fake >>> 32) != 0;
            }
        assertTrue(set && clear);
        assertEquals(one, fake((1L << 60) + 1, "id", 64));
        assertNotEquals(one, fake((1L << 60) + 1, "other", 64));
        assertNotEquals((1L << 60) + 1, one);
        long narrow = fake(0x04970d6bL, "id", 32);
        assertTrue(narrow > 0 && narrow < (1L << 32));
        assertNotEquals(narrow, fake(0x04970d6cL, "id", 32));
    }

    // Like a Lua number returned to Java code expecting an Object
    private static Object lua(double value) {
        return CoerceLuaToJava.coerce(LuaValue.valueOf(value), Object.class);
    }

    // Other paths of a file, like apps open them to get around a filter of the plain path (see XParam.opens);
    // the links resolved by the file system are left to the device
    @Test
    public void pathsOfAFile() {
        String file = "/proc/meminfo";
        for (String path : new String[]{"/proc/meminfo", "//proc/meminfo", "/proc//meminfo", "/proc/./meminfo",
                "proc/meminfo", "/proc/self/root/proc/meminfo", "/proc/1234/root/proc/meminfo",
                "/proc/thread-self/root//proc/meminfo", "/proc/self/task/1234/root/proc/meminfo",
                "/proc/self/cwd/proc/meminfo", "/proc/self/task/1234/cwd/proc/meminfo"})
            assertTrue(path, XParam.isPath(path, file));
        for (String path : new String[]{"/proc/meminfo2", "/data/proc/meminfo", "/proc/self/meminfo", "/proc/vmstat"})
            assertFalse(path, XParam.isPath(path, file));
    }

    // The plain path for the filters of XCore, the path itself when plain already
    @Test
    public void plainPaths() {
        assertEquals("/sys/devices/system/cpu/possible", XParam.plainPath("/sys/devices/system/./cpu/possible"));
        assertEquals("/sys/devices/system/cpu", XParam.plainPath("/sys/devices/system/cpu/./."));
        assertEquals("/proc/sys/kernel/osrelease", XParam.plainPath("/proc/self/root/proc/sys/kernel//osrelease"));
        assertEquals("/", XParam.plainPath("/."));
        assertEquals("/data/.hidden", XParam.plainPath("/data/.hidden"));
        // Links of a thread and links after each other, which apps can use to get around a filter of the plain path
        assertEquals("/data/adb", XParam.plainPath("/proc/self/task/1234/root/data/adb"));
        assertEquals("/data/adb", XParam.plainPath("/proc/self/root/proc/thread-self/root/data/adb"));
        assertEquals("/proc/self/task/1234/stat", XParam.plainPath("/proc/self/task/1234/stat"));
        // The working directory of an app is the root; other folders of that name stay
        assertEquals("/dev/su", XParam.plainPath("/proc/self/cwd/dev/su"));
        assertEquals("/data/adb", XParam.plainPath("/proc/self/root/proc/self/cwd/data/adb"));
        assertEquals("/data/cwd/file", XParam.plainPath("/data/cwd/file"));
        // Only the file system can resolve /../, see the filters of XCore
        assertEquals("/vendor/etc/init/../media_codecs.xml", XParam.plainPath("/vendor/etc/init/../media_codecs.xml"));
        // The link to the root itself is the root
        assertEquals("/", XParam.plainPath("/proc/self/root"));
        assertEquals("/", XParam.plainPath("/proc/123/task/124/cwd"));
        assertEquals("/data/root", XParam.plainPath("/data/root"));
        String plain = "/proc/meminfo";
        assertTrue(plain == XParam.plainPath(plain));
    }

    // Before Android 11 a text goes to a file of the app; without a folder for it a text larger than a pipe surely holds
    // fails, which the hook reports
    @Test(expected = IllegalArgumentException.class)
    public void largeTextWithoutFolder() throws Throwable {
        XParam.oldFile(null, new byte[4097], false);
    }

    // So does a small text of a regular file as long as the file, like tablet_core_hardware.xml (3897 bytes on Android
    // 10) without the sensor features, which a pipe would turn into a FIFO of no length for fstat
    @Test(expected = IllegalArgumentException.class)
    public void smallTextOfAFileAsLongWithoutFolder() throws Throwable {
        XParam.oldFile(null, new byte[3897], true);
    }

    // A small text, like of boot_id, goes to a removed file of the app too when there is a folder, not to a pipe; the
    // stubs of Android open no file (null) and have no pipe (it would fail), so the text is empty, which writes nothing
    @Test
    public void smallTextInAFile() throws Throwable {
        File folder = Files.createTempDirectory("cache").toFile();
        try {
            assertNull(XParam.oldFile(folder, new byte[0], false));
            assertEquals(0, folder.list().length);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            folder.delete();
        }
    }

    // A folder in which no file can be made fails a text a pipe cannot take, like no folder
    @Test
    public void textsWithoutAUsableFolder() throws Throwable {
        File folder = File.createTempFile("cache", null);
        try {
            for (boolean sameSize : new boolean[]{false, true})
                try {
                    XParam.oldFile(folder, new byte[sameSize ? 3897 : 4097], sameSize);
                    fail("Made a file in " + folder);
                } catch (IOException expected) {
                }
        } finally {
            //noinspection ResultOfMethodCallIgnored
            folder.delete();
        }
    }

    // A file of /proc tells the size 0 and one of /sys a page, whatever their text, so a fake tells the same; other files
    // tell their length, which the fake has then
    @Test
    public void sizeOfFakedFiles() {
        assertEquals(0, XParam.sizeOf(0, 37, 37));
        assertEquals(4096, XParam.sizeOf(4096, 4, 4));
        assertEquals(25000, XParam.sizeOf(30000, 30000, 25000));
    }

    // Like FIONREAD and FileInputStream.available of Android: the size less the position, none past the end
    @Test
    public void availableOfFakedFiles() {
        assertEquals(0, XParam.available(0, 0));
        assertEquals(0, XParam.available(0, 37));
        assertEquals(4096, XParam.available(4096, 0));
        assertEquals(4092, XParam.available(4096, 4));
        assertEquals(0, XParam.available(4096, 5000));
        assertEquals(25000, XParam.available(25000, 0));
    }

    // The context of system server has no cache folder, and a call which opened nothing has no file to fake
    @Test
    public void nothingToFake() throws Exception {
        assertNull(XParam.cacheFolder(new ContextWrapper(null) {
            @Override
            public File getCacheDir() {
                throw new RuntimeException("No data directory found for package android");
            }
        }));
        XParam param = param(new XCall(XParamTest.class.getMethod("replaced", Object.class), null, new Object[]{null}));
        try {
            param.setFileText("fake");
            fail("No file");
        } catch (Throwable ex) {
            assertEquals("No file opened", ex.getMessage());
        }
    }

    // Fakes are told apart by device, inode and change time, so a file which gets the inode of a removed fake is no fake;
    // the fakes asked about last stay
    @Test
    public void fakedFilesKept() {
        String first = XParam.fakedKey(5, 1, 1700000000, 1);
        assertNotEquals(first, XParam.fakedKey(5, 1, 1700000000, 2));
        assertNotEquals(first, XParam.fakedKey(6, 1, 1700000000, 1));
        try {
            XParam.fakedFiles.put(first, new XParam.Faked(null, 0, "/proc/cpuinfo", "/memfd:file (deleted)"));
            String second = XParam.fakedKey(5, 2, 1700000000, 1);
            XParam.fakedFiles.put(second, new XParam.Faked(null, 0, "/proc/version", "/memfd:file (deleted)"));
            assertEquals("/proc/cpuinfo", XParam.fakedFiles.get(first).path);
            for (int i = 3; i <= XParam.FAKED_MAX + 1; i++)
                XParam.fakedFiles.put(XParam.fakedKey(5, i, 1700000000, 1), new XParam.Faked(null, 0, "/proc/meminfo", ""));
            assertEquals(XParam.FAKED_MAX, XParam.fakedFiles.size());
            assertEquals("/proc/cpuinfo", XParam.fakedFiles.get(first).path);
            assertNull(XParam.fakedFiles.get(second));
        } finally {
            XParam.fakedFiles.clear();
        }
    }

    // A fake of the fake of an earlier hook of the same open, like of two properties of one property area, answers like
    // the file the app opened, with the size that file tells; the earlier fake, which is closed, is gone
    @Test
    public void fakesOfFakes() {
        String area = "/dev/__properties__/u:object_r:exported_system_prop:s0";
        String memfd = "/memfd:file (deleted)";
        StructStat stat = new StructStat(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        try {
            XParam.addFaked("1:2:3.4", new XParam.Faked(stat, 131072, area, null), "5:6:7.8", memfd, 131072, 131072);
            XParam.addFaked("5:6:7.8", new XParam.Faked(null, 131072, memfd, null), "5:9:7.9", memfd, 131072, 131072);
            XParam.Faked faked = XParam.fakedFiles.get("5:9:7.9");
            assertSame(stat, faked.stat);
            assertEquals(area, faked.path);
            assertEquals(131072, faked.size);
            assertEquals(memfd, faked.link);
            assertNull(XParam.fakedFiles.get("5:6:7.8"));
            // A file of /proc tells 0, whatever the fakes; another file the length of the last fake
            XParam.addFaked("1:3:3.4", new XParam.Faked(null, 0, "/proc/cpuinfo", null), "5:10:8.1", memfd, 900, 950);
            XParam.addFaked("5:10:8.1", new XParam.Faked(null, 950, memfd, null), "5:11:8.2", memfd, 950, 990);
            assertEquals("/proc/cpuinfo", XParam.fakedFiles.get("5:11:8.2").path);
            assertEquals(0, XParam.fakedFiles.get("5:11:8.2").size);
            XParam.addFaked("1:4:3.4", new XParam.Faked(null, 30000, "/system/etc/fonts.xml", null), "5:12:8.3", memfd,
                    30000, 25000);
            XParam.addFaked("5:12:8.3", new XParam.Faked(null, 25000, memfd, null), "5:13:8.4", memfd, 25000, 20000);
            assertEquals(20000, XParam.fakedFiles.get("5:13:8.4").size);
        } finally {
            XParam.fakedFiles.clear();
        }
    }

    // Methods with the names of the hooked ones of Android which the tests cannot reach, see unfakedCalls
    @SuppressWarnings("unused")
    private static class Hooked {
        long size(FileDescriptor fd) {
            return 0;
        }

        long getLength(File file) {
            return 0;
        }

        long getLastModifiedTime(File file) {
            return 0;
        }

        void open(String path) {
        }

        int fcntlInt(FileDescriptor fd, int cmd, int arg) {
            return 0;
        }
    }

    // The calls about a descriptor of a fake, or about its path, answer like about the file the fake replaced, a file of
    // /sys here; not those about other files, paths which lead to no file, links of the app to the link of the fake
    // and other methods
    @Test
    public void unfakedCalls() throws Exception {
        File file = File.createTempFile("faked", null);
        try (FileInputStream in = new FileInputStream(file); RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            FileDescriptor other = new FileDescriptor();
            Map<Object, String> keys = new HashMap<>();
            keys.put(in.getFD(), "fake");
            keys.put(raf.getFD(), "fake");
            keys.put("/proc/self/fd/57", "fake");
            // The path of a File, the same on Unix, with the separator of Windows where the tests run there
            keys.put(new File("/proc/self/fd/57").getPath(), "fake");
            keys.put(other, "other");
            XParam.Keys keyOf = (f) -> {
                if (!keys.containsKey(f))
                    throw new ErrnoException("stat", 2);
                return keys.get(f);
            };
            String link = "/memfd:file (deleted)";
            // The stubs of Android give a stat of zeros, so a modification time of 0
            StructStat stat = new StructStat(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            XParam.fakedFiles.put("fake", new XParam.Faked(stat, 4096, "/sys/devices/system/cpu/possible", link));
            Method available = FileInputStream.class.getMethod("available");
            Method length = RandomAccessFile.class.getMethod("length");
            Method size = Hooked.class.getDeclaredMethod("size", FileDescriptor.class);
            Method getLength = Hooked.class.getDeclaredMethod("getLength", File.class);
            Method getLastModifiedTime = Hooked.class.getDeclaredMethod("getLastModifiedTime", File.class);
            Method readlink = Os.class.getMethod("readlink", String.class);
            Method open = Hooked.class.getDeclaredMethod("open", String.class);
            Method fcntl = Hooked.class.getDeclaredMethod("fcntlInt", FileDescriptor.class, int.class, int.class);
            assertEquals(4096, XParam.unfaked(new XCall(available, in, new Object[0]), 4, keyOf));
            assertEquals(4096L, XParam.unfaked(new XCall(length, raf, new Object[0]), 4L, keyOf));
            assertEquals(4096L, XParam.unfaked(new XCall(size, null, new Object[]{in.getFD()}), 4L, keyOf));
            assertNull(XParam.unfaked(new XCall(size, null, new Object[]{other}), 4L, keyOf));
            assertEquals(4096L, XParam.unfaked(new XCall(getLength, null, new Object[]{new File("/proc/self/fd/57")}), 4L, keyOf));
            assertNull(XParam.unfaked(new XCall(getLength, null, new Object[]{new File("/proc/self/fd/58")}), 0L, keyOf));
            File fd57 = new File("/proc/self/fd/57");
            assertEquals(0L, XParam.unfaked(new XCall(getLastModifiedTime, null, new Object[]{fd57}), 1700000000000L, keyOf));
            assertNull(XParam.unfaked(new XCall(getLastModifiedTime, null, new Object[]{new File("/proc/self/fd/58")}),
                    1700000000000L, keyOf));
            Object[] path = new Object[]{"/proc/self/fd/57"};
            assertEquals("/sys/devices/system/cpu/possible", XParam.unfaked(new XCall(readlink, null, path), link, keyOf));
            assertEquals("/sys/devices/system/cpu/possible",
                    XParam.unfaked(new XCall(readlink, null, path), link.getBytes(StandardCharsets.UTF_8), keyOf));
            assertNull(XParam.unfaked(new XCall(readlink, null, path), "/proc/self/fd/57", keyOf));
            // The hook of a second group, like Read.Debugging next to Use.Tracking, gets the answer of the first and
            // leaves it as it is
            assertNull(XParam.unfaked(new XCall(readlink, null, path), "/sys/devices/system/cpu/possible", keyOf));
            assertEquals(4096L, XParam.unfaked(new XCall(length, raf, new Object[0]), 4096L, keyOf));
            assertEquals(0L, XParam.unfaked(new XCall(getLastModifiedTime, null, new Object[]{fd57}), 0L, keyOf));
            assertNull(XParam.unfaked(new XCall(open, null, path), 57, keyOf));
            // The access mode of F_GETFL (3) is read-only, the other flags stay, like O_LARGEFILE of a file in memory
            // (O_RDWR | 0x8000 on x86_64); not F_GETFD (1), other files or a read-only fake
            assertEquals(0x8000, XParam.unfaked(new XCall(fcntl, null, new Object[]{in.getFD(), 3, 0}), 0x8002, keyOf));
            assertNull(XParam.unfaked(new XCall(fcntl, null, new Object[]{in.getFD(), 1, 0}), 1, keyOf));
            assertNull(XParam.unfaked(new XCall(fcntl, null, new Object[]{other, 3, 0}), 0x8002, keyOf));
            assertNull(XParam.unfaked(new XCall(fcntl, null, new Object[]{in.getFD(), 3, 0}), 0x8000, keyOf));
        } finally {
            XParam.fakedFiles.clear();
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    @Test
    public void wholeNumbers() {
        assertEquals(5000000000L, XParam.coerceValue(long.class, lua(5000000000d)));
        assertEquals(7L, XParam.coerceValue(long.class, lua(7)));
        assertEquals(7, XParam.coerceValue(int.class, lua(7)));
        assertEquals((short) 7, XParam.coerceValue(short.class, lua(7)));
        assertEquals((byte) 7, XParam.coerceValue(byte.class, lua(7)));
    }

    @Test
    public void floatingNumbers() {
        assertEquals(1.5d, XParam.coerceValue(double.class, lua(1.5)));
        assertEquals(1.5f, XParam.coerceValue(float.class, lua(1.5)));
        assertEquals(7d, XParam.coerceValue(double.class, lua(7)));
    }

    // The boxed types a method can return or take, like the java.lang.Long of ExifInterface.getGpsDateTime
    @Test
    public void boxedNumbers() {
        assertEquals(7L, XParam.coerceValue(Long.class, lua(7)));
        assertEquals(7, XParam.coerceValue(Integer.class, lua(7)));
        assertEquals(1.5f, XParam.coerceValue(Float.class, lua(1.5)));
        assertEquals(7d, XParam.coerceValue(Double.class, lua(7)));
        assertEquals(42L, XParam.coerceValue(Long.class, "42"));
        assertEquals(Integer.class, XParam.coerceValue(Object.class, lua(7)).getClass());
        assertEquals(Integer.class, XParam.coerceValue(Number.class, lua(7)).getClass());
        assertEquals("42", XParam.coerceValue(Object.class, "42"));
    }

    // Values which do not fit are left as they are, so XParam reports the wrong type
    @Test
    public void noLossyConversion() {
        assertEquals(Double.class, XParam.coerceValue(int.class, lua(1.5)).getClass());
        assertEquals(Double.class, XParam.coerceValue(int.class, lua(5000000000d)).getClass());
        assertEquals(Integer.class, XParam.coerceValue(byte.class, lua(300)).getClass());
    }

    @Test
    public void strings() {
        assertEquals(42, XParam.coerceValue(int.class, "42"));
        assertEquals(42L, XParam.coerceValue(long.class, "42"));
        assertEquals("42", XParam.coerceValue(String.class, "42"));
        // A text of Lua, which luaj passes as a String, for a method which takes the bytes of a path, like renameat
        Object path = CoerceLuaToJava.coerce(LuaValue.valueOf("/sys/a/cid~"), Object.class);
        assertArrayEquals("/sys/a/cid~".getBytes(StandardCharsets.UTF_8), (byte[]) XParam.coerceValue(byte[].class, path));
    }

    private static ApplicationInfo app(int uid, int flags) {
        ApplicationInfo ai = new ApplicationInfo();
        ai.uid = uid;
        ai.flags = flags;
        return ai;
    }

    private static Context context(int uid) {
        ApplicationInfo ai = app(uid, 0);
        return new ContextWrapper(null) {
            @Override
            public String getPackageName() {
                return "test.app";
            }

            @Override
            public ApplicationInfo getApplicationInfo() {
                return ai;
            }
        };
    }

    private static XParam param() throws NoSuchFieldException {
        return param(UID);
    }

    private static XParam param(int uid) throws NoSuchFieldException {
        return new XParam(context(uid), XParamTest.class.getDeclaredField("field"), new HashMap<>());
    }

    private static XParam param(XCall call) {
        return new XParam(context(UID), call, new HashMap<>());
    }

    // A field cannot be read with an exception
    @Test
    public void fieldThrowable() throws Throwable {
        try {
            param().setResult(new IllegalStateException("blocked"));
            fail("Throwable for a field");
        } catch (IllegalArgumentException ignored) {
        }
    }

    // Arguments set by scripts must fit the parameters of the method
    @Test
    public void arguments() throws NoSuchMethodException {
        Method count = XParamTest.class.getMethod("count", int.class, String.class);
        XParam param = param(new XCall(count, null, new Object[]{1, "one"}));
        param.setArgument(0, lua(7));
        assertEquals(7, param.getArgument(0));
        param.setArgument(1, null);
        assertNull(param.getArgument(1));

        try {
            param.setArgument(0, null);
            fail("Null for a primitive");
        } catch (IllegalArgumentException ex) {
            assertEquals("Expected argument #0 int got null", ex.getMessage());
        }
        try {
            param.setArgument(1, lua(7));
            fail("Number for a string");
        } catch (IllegalArgumentException ignored) {
        }
        try {
            param.setArgument(2, null);
            fail("Argument out of range");
        } catch (ArrayIndexOutOfBoundsException ignored) {
        }
    }

    // Where a method takes or gives any object, a number has the class of the one it replaces, to which the app casts it,
    // when it fits, else its own; so does a character
    @Test
    public void numbersKeepTheirClass() throws Throwable {
        Method replaced = XParamTest.class.getMethod("replaced", Object.class);
        Object[][] cases = {{5L, 7L}, {5f, 7f}, {(short) 5, (short) 7}, {(byte) 5, (byte) 7}, {5.0, 7.0}, {5, 7}, {'a', '\u0007'},
                {"text", 7}, {null, 7}};
        for (Object[] each : cases) {
            XCall call = new XCall(replaced, null, new Object[]{each[0]});
            XParam param = param(call);
            param.setArgument(0, lua(7));
            assertEquals(each[1], param.getArgument(0));
            call.setResult(each[0]);
            param.setResult(lua(7));
            assertEquals(each[1], param.getResult());
        }
        XParam param = param(new XCall(replaced, null, new Object[]{(byte) 1}));
        param.setArgument(0, lua(1000));
        assertEquals(1000, param.getArgument(0));
    }

    // A char is a number in Lua, which a script gives back, or a text of one character
    @Test
    public void characters() {
        for (Class<?> type : new Class<?>[]{char.class, Character.class}) {
            assertEquals('A', XParam.coerceValue(type, 65));
            assertEquals('A', XParam.coerceValue(type, "A"));
            assertEquals("AB", XParam.coerceValue(type, "AB"));
            assertEquals(65536, XParam.coerceValue(type, 65536));
        }
    }

    // The largest long is no double, so 2^63 is no long, while a long passed on is one
    @Test
    public void largestLong() {
        assertEquals(Long.MAX_VALUE, XParam.coerceValue(long.class, Long.MAX_VALUE));
        assertEquals(Long.MIN_VALUE, XParam.coerceValue(long.class, -0x1p63));
        assertEquals(0x1p63, XParam.coerceValue(long.class, 0x1p63));
    }

    // Results set by scripts must fit the return type, a throwable is thrown instead of returned
    @Test
    public void results() throws Throwable {
        Method count = XParamTest.class.getMethod("count", int.class, String.class);
        XCall call = new XCall(count, null, new Object[]{1, "one"});
        XParam param = param(call);
        param.setResult(lua(7));
        assertEquals(7, param.getResult());
        assertTrue(call.isReturnEarly());

        try {
            param.setResult(null);
            fail("Null for a primitive");
        } catch (IllegalArgumentException ex) {
            assertEquals("Expected return int got null", ex.getMessage());
        }
        try {
            param.setResult(true);
            fail("Boolean for a number");
        } catch (IllegalArgumentException ignored) {
        }

        param.setResult(new IllegalStateException("blocked"));
        assertTrue(param.getException() instanceof IllegalStateException);
        assertNull(param.getResult());

        // A void method is skipped with a null result, which is the only result it can have
        XCall run = new XCall(XParamTest.class.getMethod("run"), null, new Object[0]);
        param = param(run);
        param.setResult(null);
        assertTrue(run.isReturnEarly());
        try {
            param.setResult(lua(7));
            fail("Value for void");
        } catch (IllegalArgumentException ignored) {
        }
    }

    // A throwable a script makes, and its cause, have the frames from the hooked method down, here this test, without
    // those of LuaJ, the engine and the reflection of luajava; a throwable with frames of its own keeps them
    @Test
    public void throwablesWithoutHookFrames() throws Throwable {
        Method count = XParamTest.class.getMethod("count", int.class, String.class);
        XCall call = new XCall(count, null, new Object[]{1, "one"});
        Globals globals = JsePlatform.standardGlobals();
        globals.set("param", CoerceJavaToLua.coerce(param(call)));
        StackTraceElement[] here = new Throwable().getStackTrace();
        globals.load("local cause = luajava.newInstance('java.io.IOException', 'cause')\n" +
                "param:setResult(luajava.newInstance('java.lang.IllegalStateException', 'blocked', cause))").call();
        Throwable thrown = call.getThrowable();
        assertEquals("blocked", thrown.getMessage());
        assertEquals("cause", thrown.getCause().getMessage());
        Throwable suppressed = new IOException("suppressed");
        suppressed.setStackTrace(new StackTraceElement[]{new StackTraceElement("org.luaj.vm2.LuaClosure", "execute", null, 1),
                new StackTraceElement("app.Main", "run", null, 1)});
        Throwable outer = new IOException("outer");
        outer.addSuppressed(suppressed);
        assertEquals("app.Main", XParam.withoutHookFrames(outer).getSuppressed()[0].getStackTrace()[0].getClassName());
        assertEquals(1, suppressed.getStackTrace().length);
        // Below this test, whose frame is of the engine's package too
        List<StackTraceElement> below = Arrays.asList(here).subList(1, here.length);
        assertEquals(below, Arrays.asList(thrown.getStackTrace()));
        assertEquals(below, Arrays.asList(thrown.getCause().getStackTrace()));

        StackTraceElement[] own = {new StackTraceElement("libcore.io.Linux", "open", null, -2),
                new StackTraceElement("com.example.App", "open", "App.java", 12)};
        Exception copy = new IllegalStateException("copy");
        copy.setStackTrace(own);
        param(call).setResult(copy);
        assertArrayEquals(own, call.getThrowable().getStackTrace());
    }

    // The frames of the hook are left out, the reflection of luajava above them too, the hooker of the framework and the
    // reflection of the app stay
    @Test
    public void hookFrames() {
        String[] classes = {"java.lang.reflect.Constructor", "java.lang.reflect.Constructor",
                "org.luaj.vm2.lib.jse.JavaConstructor", "org.luaj.vm2.LuaClosure", "eu.faircode.xlua.XCore$3",
                "eu.faircode.xlua.ModernBackend$$ExternalSyntheticLambda0", "org.lsposed.lspd.impl.LSPosedBridge",
                "LSPHooker_", "libcore.io.IoBridge", "java.lang.reflect.Method", "com.example.App"};
        StackTraceElement[] frames = new StackTraceElement[classes.length];
        for (int i = 0; i < classes.length; i++)
            frames[i] = new StackTraceElement(classes[i], "m", null, i);
        assertArrayEquals(Arrays.copyOfRange(frames, 7, 11), XParam.withoutHookFrames(frames));
    }

    // The message of an exception, which scripts cannot set themselves (see package_probe)
    @Test
    public void exceptionMessage() throws Throwable {
        Exception ex = new IllegalStateException("Package com.example.bank.x123456789 not found");
        param().setMessage(ex, "Package com.example.bank not found");
        assertEquals("Package com.example.bank not found", ex.getMessage());
    }

    @Test
    public void visibleApplications() throws NoSuchFieldException {
        XParam param = param();
        assertTrue(param.isVisible(null));
        assertTrue("Own uid", param.isVisible(app(UID, 0)));
        assertTrue("System", param.isVisible(app(1000, ApplicationInfo.FLAG_SYSTEM)));
        assertTrue("Updated system", param.isVisible(app(10001, ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)));
        assertFalse("Other app", param.isVisible(app(10124, ApplicationInfo.FLAG_INSTALLED)));
    }

    // Uids which do not need a lookup
    @Test
    public void visibleUids() throws NoSuchFieldException {
        XParam param = param();
        assertTrue("Own uid", param.isUidVisible(UID));
        assertTrue("System", param.isUidVisible(1000));
        assertTrue("System of another user", param.isUidVisible(1001000));
        assertTrue("Root", param.isUidVisible(0));
    }

    // Processes with a system uid, like system server, see the apps any other app sees
    @Test
    public void systemProcess() throws NoSuchFieldException {
        assertFalse(param().isSystem());
        for (int uid : new int[]{1000, 1001, 1001000}) {
            XParam param = param(uid);
            assertTrue(param.isSystem());
            assertFalse("Other app", param.isVisible(app(10124, ApplicationInfo.FLAG_INSTALLED)));
        }
    }

    @Test
    public void installedPackages() throws NoSuchFieldException {
        XParam param = param();
        assertTrue("Own package", param.isInstalledVisible("test.app"));
        assertFalse("No package", param.isInstalledVisible(null));
        assertTrue("Own package in a list", param.isOwnPackage("test.app"));
        assertTrue("No package in a list", param.isOwnPackage(null));
    }

    // Packages the user lets an app see (packages.visible) stay visible like the app itself, by name, by a name ending
    // in *, in lists of whole apps and by their application info, without a lookup; others stay hidden
    @Test
    public void allowedPackages() throws NoSuchFieldException {
        Map<String, String> settings = new HashMap<>();
        settings.put(XParam.VISIBLE_PACKAGES, " com.example.module , org.example.* ,");
        XParam param = new XParam(context(UID), XParamTest.class.getDeclaredField("field"), settings);
        assertTrue(param.isAllowedPackage("com.example.module"));
        assertTrue(param.isAllowedPackage("org.example.module"));
        assertFalse(param.isAllowedPackage("com.example.module.other"));
        assertFalse(param.isAllowedPackage("org.other"));
        assertFalse(param.isAllowedPackage(null));
        assertTrue("Lookup", param.isPackageVisible("com.example.module"));
        assertTrue("List of whole apps", param.isOwnPackage("org.example.module"));
        ApplicationInfo allowed = app(10124, ApplicationInfo.FLAG_INSTALLED);
        allowed.packageName = "com.example.module";
        assertTrue("Application info", param.isVisible(allowed));
        ApplicationInfo other = app(10125, ApplicationInfo.FLAG_INSTALLED);
        other.packageName = "other.app";
        assertFalse("Other app", param.isVisible(other));

        // Without the setting, and after it changed, of another app
        assertFalse(param().isAllowedPackage("com.example.module"));
        settings.put(XParam.VISIBLE_PACKAGES, "other.app");
        assertTrue(param.isVisible(other));
        assertFalse(param.isAllowedPackage("com.example.module"));
    }

    // A lookup without the hooks gets a copy of an intent of the app of Android's own class, so the overrides of a
    // subclass of the app do not run there
    @Test
    public void plainIntents() throws NoSuchFieldException {
        Intent app = new Intent() {
            @Override
            public String resolveTypeIfNeeded(ContentResolver resolver) {
                throw new AssertionError("Code of the app");
            }
        };
        Intent plain = param().plainIntent(app);
        assertSame(Intent.class, plain.getClass());
        assertNotSame(app, plain);
    }

    // Values are kept per object by identity, like NsdManager knows listeners, without calling hashCode or equals of the
    // app; null is a scope too
    @Test
    public void valuesByIdentity() throws NoSuchFieldException {
        class Listener {
            @Override
            public boolean equals(Object other) {
                throw new AssertionError("equals");
            }

            @Override
            public int hashCode() {
                throw new AssertionError("hashCode");
            }

            // For the log of debug builds
            @Override
            public String toString() {
                return "Listener";
            }
        }
        XParam param = param();
        Listener first = new Listener(), second = new Listener();
        param.putValue("nsd.blocked", true, first);
        assertEquals(true, param.getValue("nsd.blocked", first));
        assertNull(param.getValue("nsd.blocked", second));
        param.putValue("nsd.blocked", null, first);
        assertNull(param.getValue("nsd.blocked", first));
        param.putValue("global", 7, null);
        assertEquals(7, param.getValue("global", null));
    }

    // The lookups of scripts do not run the hooks of the app, also when they fail
    @Test
    public void unhooked() throws NoSuchFieldException {
        XParam param = param();
        assertFalse(XCore.inService());
        LuaValue result = param.unhooked(new ZeroArgFunction() {
            @Override
            public LuaValue call() {
                return LuaValue.valueOf(XCore.inService());
            }
        });
        assertTrue(result.toboolean());
        assertFalse(XCore.inService());

        try {
            param.unhooked(new ZeroArgFunction() {
                @Override
                public LuaValue call() {
                    throw new LuaError("lookup");
                }
            });
            fail("Error not passed on");
        } catch (LuaError ignored) {
        }
        assertFalse(XCore.inService());
    }

    // A property area like bionic builds it (prop_area::add and find_property): the header, the root, from Android 11
    // the backup of a value, then for each property the nodes of the parts of its name, each in the binary tree of its
    // siblings, shorter parts first, and the property with its serial, its value and its name, all aligned to 4 bytes;
    // a value of 92 bytes or more after it, with the error message and its offset in place of the value
    // (prop_area::new_prop_info)
    private static ByteBuffer areaOf(boolean backup, String... properties) {
        ByteBuffer area = ByteBuffer.allocate(128 * 1024).order(ByteOrder.nativeOrder());
        area.putInt(8, 0x504f5250).putInt(12, 0xfc6ed0ab);
        int used = 20 + (backup ? 92 : 0);
        for (String property : properties) {
            String name = property.substring(0, property.indexOf('='));
            byte[] value = property.substring(name.length() + 1).getBytes(StandardCharsets.UTF_8);
            int node = 0;
            for (String part : name.split("\\.")) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                int link = 128 + node + 16;
                while (true) {
                    int child = area.getInt(link);
                    if (child == 0) {
                        area.putInt(link, used);
                        area.putInt(128 + used, bytes.length);
                        for (int i = 0; i < bytes.length; i++)
                            area.put(128 + used + 20 + i, bytes[i]);
                        node = used;
                        used += (20 + bytes.length + 1 + 3) & ~3;
                        break;
                    }
                    byte[] other = new byte[area.getInt(128 + child)];
                    for (int i = 0; i < other.length; i++)
                        other[i] = area.get(128 + child + 20 + i);
                    int order = (bytes.length != other.length ? Integer.compare(bytes.length, other.length) :
                            new String(bytes, StandardCharsets.UTF_8).compareTo(new String(other, StandardCharsets.UTF_8)));
                    if (order == 0) {
                        node = child;
                        break;
                    }
                    link = 128 + child + (order < 0 ? 8 : 12);
                }
            }
            area.putInt(128 + node + 4, used);
            int info = used;
            byte[] full = name.getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < full.length; i++)
                area.put(128 + used + 96 + i, full[i]);
            used += (96 + full.length + 1 + 3) & ~3;
            if (value.length >= 92) {
                byte[] error = "Must use __system_property_read_callback() to read".getBytes(StandardCharsets.UTF_8);
                area.putInt(128 + info, error.length << 24 | (1 << 16));
                for (int i = 0; i < error.length; i++)
                    area.put(128 + info + 4 + i, error[i]);
                area.putInt(128 + info + 4 + 56, used - info);
                for (int i = 0; i < value.length; i++)
                    area.put(128 + used + i, value[i]);
                used += (value.length + 1 + 3) & ~3;
            } else {
                area.putInt(128 + info, value.length << 24);
                for (int i = 0; i < value.length; i++)
                    area.put(128 + info + 4 + i, value[i]);
            }
        }
        area.putInt(0, used);
        return area;
    }

    private static boolean holds(ByteBuffer area, String text) {
        return new String(area.array(), StandardCharsets.ISO_8859_1).contains(text);
    }

    private static String fakeOf(ByteBuffer area, String property) {
        String[] properties = XParam.listProperties(area.array());
        for (int i = 0; i < properties.length; i += 2)
            if (properties[i].equals(property))
                return properties[i + 1];
        return null;
    }

    // A long fake, like the fingerprint of a build whose type has a longer name, is written over a long value, or at the
    // end of the data like Android adds one, when it is longer or the value is not; without room for it nothing changes
    @Test
    public void longFakesInPropertyAreas() {
        char[] chars = new char[110];
        Arrays.fill(chars, 'r');
        String real = "real/" + new String(chars);
        String shorter = "fake/" + new String(chars, 0, 100);
        String longer = "fake/" + new String(chars) + ":user/release-keys";
        String[] others = {"ro.build.id=AP1A", "ro.build.zzz=last"};
        for (String fake : new String[]{shorter, longer}) {
            ByteBuffer area = areaOf(false, "ro.build.fingerprint=" + real, others[0], others[1]);
            int used = area.getInt(0);
            assertEquals(real, XParam.replaceProperty(area.array(), "ro.build.fingerprint", fake, false));
            assertEquals(fake, fakeOf(area, "ro.build.fingerprint"));
            assertFalse(holds(area, "real/"));
            assertEquals(fake.length() > real.length() ? used + ((fake.length() + 4) & ~3) : used, area.getInt(0));
            assertEquals("AP1A", fakeOf(area, "ro.build.id"));
            assertEquals("last", fakeOf(area, "ro.build.zzz"));
        }

        // The same bytes as Android makes for the value, when it is the last one
        ByteBuffer area = areaOf(false, "ro.build.id=AP1A", "ro.build.fingerprint=short");
        assertEquals("short", XParam.replaceProperty(area.array(), "ro.build.fingerprint", longer, false));
        assertArrayEquals(areaOf(false, "ro.build.id=AP1A", "ro.build.fingerprint=" + longer).array(), area.array());

        area.putInt(0, area.capacity() - 128 - 8);
        byte[] before = area.array().clone();
        assertNull(XParam.replaceProperty(area.array(), "ro.build.id", longer, false));
        assertArrayEquals(before, area.array());
    }

    // Android leaves the bytes of an older, longer value after a shorter one, also after an empty one, and in the backup
    @Test
    public void olderValuesInPropertyAreas() {
        ByteBuffer area = areaOf(true, "ril.iccid.sim1=", "persist.sys.timezone=UTC");
        int info = 128 + area.getInt(128 + area.getInt(128 + area.getInt(128 + area.getInt(128 + 16) + 16) + 16) + 4);
        assertEquals(0, area.getInt(info));
        byte[] old = "8949012".getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < old.length; i++) {
            area.put(info + 5 + i, old[i]);
            area.put(128 + 20 + 1 + i, old[i]);
        }
        assertNull("Still empty", XParam.replaceProperty(area.array(), "ril.iccid.sim1", "1", true));
        assertFalse(holds(area, "8949012"));
        assertEquals("", fakeOf(area, "ril.iccid.sim1"));
        assertEquals(0, area.get(128 + 20));
    }

    // The value of a property in a property area, which apps can read as a file (/dev/__properties__), becomes the
    // fake one, without older values after it or in the backup; other properties, parts of names and files which are
    // no property area stay
    @Test
    public void propertyAreaValues() {
        ByteBuffer area = areaOf(false, "persist.sys.usb.config=adb", "persist.sys.timezone=America/Argentina/Buenos_Aires",
                "persist.sys.locale=de-DE", "sys.boot_completed=1", "persist.sys.a=b", "persist.sys.timezone_confidence=100",
                "ro.build.id=AP1A", "persist.sys.language=", "persist.sys.zzzzzzzz=z");
        byte[] other = areaOf(false, "persist.sys.usb.config=adb", "persist.sys.timezone=Europe/Kyiv",
                "persist.sys.locale=de-DE", "sys.boot_completed=1", "persist.sys.a=b", "persist.sys.timezone_confidence=100",
                "ro.build.id=AP1A", "persist.sys.language=", "persist.sys.zzzzzzzz=z").array();
        assertEquals("America/Argentina/Buenos_Aires",
                XParam.replaceProperty(area.array(), "persist.sys.timezone", "Europe/Kyiv", false));
        // The same bytes as an area made with the fake value, its length in the serial too
        assertArrayEquals(other, area.array());
        assertFalse(holds(area, "Buenos"));
        assertEquals("Europe/Kyiv", XParam.replaceProperty(area.array(), "persist.sys.timezone", "UTC", false));
        assertNull("Nothing changed", XParam.replaceProperty(area.array(), "persist.sys.timezone", "UTC", false));
        assertEquals("de-DE", XParam.replaceProperty(area.array(), "persist.sys.locale", "en-US", false));
        assertEquals("100", XParam.replaceProperty(area.array(), "persist.sys.timezone_confidence", "100x", false));
        assertEquals("z", XParam.replaceProperty(area.array(), "persist.sys.zzzzzzzz", "", false));
        assertNull("Empty", XParam.replaceProperty(area.array(), "persist.sys.zzzzzzzz", "y", false));
        assertNull("Empty", XParam.replaceProperty(area.array(), "persist.sys.language", "en", false));
        for (String missing : new String[]{"persist.sys", "persist.sys.timezon", "persist.sys.timezone.x", "persist.sys.b",
                "persist..timezone", "", "vendor.sys.timezone"})
            assertNull(missing, XParam.replaceProperty(area.array(), missing, "UTC", false));
        assertEquals("1", XParam.replaceProperty(area.array(), "sys.boot_completed", "0", false));
        assertEquals("adb", XParam.replaceProperty(area.array(), "persist.sys.usb.config", "mtp", false));
        assertEquals("AP1A", XParam.replaceProperty(area.array(), "ro.build.id", "UNKNOWN", false));
        assertNull(XParam.replaceProperty(new byte[]{1, 2, 3}, "persist.sys.timezone", "UTC", false));
        assertNull(XParam.replaceProperty(new byte[128 * 1024], "persist.sys.timezone", "UTC", false));
        // A long value, of ro. properties only, which is elsewhere, becomes a value in place without the flag of a long
        // one, like Android keeps a value of its length, without the bytes of the real one
        String fingerprint = "google/sdk_gphone64_x86_64/emulator64_x86_64_arm64:12/SE1A.220826.008/10564458:userdebug/dev-keys";
        ByteBuffer flagged = areaOf(false, "ro.build.fingerprint=" + fingerprint, "ro.build.id=SE1A");
        int info = 128 + flagged.getInt(128 + flagged.getInt(128 + flagged.getInt(128 + flagged.getInt(128 + 16) + 16) + 16) + 4);
        assertEquals(1 << 16, flagged.getInt(info) & (1 << 16));
        String fake = "unknown/unknown/unknown:12/unknown/unknown:unknown/unknown";
        assertEquals(fingerprint, XParam.replaceProperty(flagged.array(), "ro.build.fingerprint", fake, false));
        assertFalse(holds(flagged, "sdk_gphone"));
        assertFalse(holds(flagged, "__system_property_read_callback"));
        assertEquals(fake.length() << 24, flagged.getInt(info));
        assertEquals(fake, new String(flagged.array(), info + 4, fake.length(), StandardCharsets.UTF_8));
        assertEquals(0, flagged.get(info + 4 + fake.length()));
        assertNull("Nothing changed", XParam.replaceProperty(flagged.array(), "ro.build.fingerprint", fake, false));
        assertEquals("SE1A", XParam.replaceProperty(flagged.array(), "ro.build.id", "unknown", false));
        ByteBuffer same = areaOf(false, "ro.build.fingerprint=" + fingerprint);
        assertNull("Same", XParam.replaceProperty(same.array(), "ro.build.fingerprint", fingerprint, false));

        // Android 11: the backup holds the value before the last change, which becomes the fake one, unless it is empty
        ByteBuffer backup = areaOf(true, "persist.sys.timezone=Europe/London");
        byte[] berlin = "Europe/Berlin".getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < berlin.length; i++)
            backup.put(128 + 20 + i, berlin[i]);
        assertEquals("Europe/London", XParam.replaceProperty(backup.array(), "persist.sys.timezone", "UTC", true));
        assertFalse(holds(backup, "Berlin"));
        assertFalse(holds(backup, "London"));
        assertEquals("UTC", new String(backup.array(), 128 + 20, 3, StandardCharsets.UTF_8));
        assertEquals(0, backup.get(128 + 20 + 3));
        ByteBuffer clean = areaOf(true, "persist.sys.timezone=Europe/London");
        assertEquals("Europe/London", XParam.replaceProperty(clean.array(), "persist.sys.timezone", "UTC", true));
        assertEquals(0, clean.get(128 + 20));
    }

    // The properties of a property area by their whole names, which scripts compare with patterns, like of the IMEIs of
    // vendors, with their values, also empty ones and long ones; files which are no property area give none
    @Test
    public void propertyAreaNames() {
        String fingerprint = "google/sdk_gphone64_x86_64/emulator64_x86_64_arm64:12/SE1A.220826.008/10564458:userdebug/dev-keys";
        ByteBuffer area = areaOf(true, "ril.serialnumber=R58M1234", "gsm.sim.preiccid_0=89490", "persist.sys.imei1=4901542",
                "gsm.operator.numeric=310260,", "ril.iccid.sim1=", "gsm.operator.alpha=T-Mobile",
                "ro.odm.build.fingerprint=" + fingerprint);
        String[] properties = XParam.listProperties(area.array());
        Map<String, String> found = new HashMap<>();
        for (int i = 0; i < properties.length; i += 2)
            assertNull(properties[i], found.put(properties[i], properties[i + 1]));
        Map<String, String> expected = new HashMap<>();
        expected.put("ril.serialnumber", "R58M1234");
        expected.put("gsm.sim.preiccid_0", "89490");
        expected.put("persist.sys.imei1", "4901542");
        expected.put("gsm.operator.numeric", "310260,");
        expected.put("ril.iccid.sim1", "");
        expected.put("gsm.operator.alpha", "T-Mobile");
        expected.put("ro.odm.build.fingerprint", fingerprint);
        assertEquals(expected, found);
        assertEquals(0, XParam.listProperties(new byte[]{1, 2, 3}).length);
        assertEquals(0, XParam.listProperties(new byte[128 * 1024]).length);
    }
}
