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

import android.content.ContentValues;
import android.database.Cursor;
import android.database.DatabaseErrorHandler;
import android.database.DefaultDatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteDatabaseCorruptException;
import android.os.Environment;
import android.os.Process;
import android.util.Log;

import androidx.annotation.VisibleForTesting;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantReadWriteLock;

// Database of the service in system server: hook assignments, settings and custom hook definitions
class XDatabase {
    private static final String TAG = "XLua.Database";

    // Android deleted a corrupt database, with all restrictions: the user has to hear about it, see XProvider.loadData
    static volatile boolean lost = false;

    // A corrupt database is deleted by Android and a new one made, with a copy of the corrupt one kept for the user to have
    // looked at or repaired, the last few of them
    private static final DatabaseErrorHandler ON_CORRUPTION = db -> {
        corrupt(new File(db.getPath()));
        new DefaultDatabaseErrorHandler().onCorruption(db);
    };

    // Before a corrupt database is deleted
    private static void corrupt(File file) {
        Log.e(TAG, "Database corrupt, deleted: " + file);
        lost = true;
        keepCorrupt(file, System.currentTimeMillis());
    }

    // How many copies of corrupt databases stay
    static final int KEPT_CORRUPT = 2;
    private static final String CORRUPT = ".corrupt-";

    // A copy of a database file and its write-ahead log, which can hold rows still, next to it, named with the time, before
    // they are deleted; the older copies beyond KEPT_CORRUPT go, never the one just made, also after the clock was set back.
    // A copy which fails is logged, it does not keep the new database from being made.
    static void keepCorrupt(File file, long time) {
        try {
            File copy = new File(file.getPath() + CORRUPT + time);
            Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            File wal = new File(file.getPath() + "-wal");
            if (wal.exists())
                Files.copy(wal.toPath(), new File(copy.getPath() + "-wal").toPath(), StandardCopyOption.REPLACE_EXISTING);
            Log.i(TAG, "Corrupt database kept: " + copy);

            // The others, the newest first, by the time in the name
            File[] kept = file.getParentFile().listFiles((dir, name) ->
                    name.startsWith(file.getName() + CORRUPT) && !name.endsWith("-wal") && !name.equals(copy.getName()));
            if (kept != null) {
                Arrays.sort(kept, (a, b) -> Long.compare(corruptTime(b, file), corruptTime(a, file)));
                for (int i = KEPT_CORRUPT - 1; i < kept.length; i++) {
                    kept[i].delete();
                    new File(kept[i].getPath() + "-wal").delete();
                }
            }
        } catch (Throwable ex) {
            Log.w(TAG, "Corrupt database not kept: " + ex);
        }
    }

    private static long corruptTime(File copy, File file) {
        try {
            return Long.parseLong(copy.getName().substring((file.getName() + CORRUPT).length()));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    interface Operation<T> {
        T run(SQLiteDatabase db) throws Throwable;
    }

    private interface Migration {
        void run(SQLiteDatabase db) throws Throwable;
    }

    // Migration n upgrades the database to version n + 1
    private static final Migration[] MIGRATIONS = new Migration[]{
            db -> {
                db.execSQL("CREATE TABLE assignment (package TEXT NOT NULL, uid INTEGER NOT NULL, hook TEXT NOT NULL," +
                        " installed INTEGER, used INTEGER, restricted INTEGER, exception TEXT)");
                db.execSQL("CREATE UNIQUE INDEX idx_assignment ON assignment(package, uid, hook)");
                db.execSQL("CREATE TABLE setting (user INTEGER, category TEXT NOT NULL, name TEXT NOT NULL, value TEXT)");
                db.execSQL("CREATE UNIQUE INDEX idx_setting ON setting(user, category, name)");
            },
            db -> {
                db.execSQL("CREATE TABLE hook (id TEXT NOT NULL, definition TEXT NOT NULL)");
                db.execSQL("CREATE UNIQUE INDEX idx_hook ON hook(id, definition)");
            },
            db -> {
                db.execSQL("ALTER TABLE assignment ADD COLUMN old TEXT");
                db.execSQL("ALTER TABLE assignment ADD COLUMN new TEXT");
                db.execSQL("CREATE INDEX idx_assignment_used ON assignment(used)");
            },
            db -> {
                // Unique hook ids
                Map<String, XHook> hooks = new HashMap<>();
                try (Cursor cursor = db.query("hook", new String[]{"definition"}, null, null, null, null, null)) {
                    // A definition which cannot be read is left out, else the database could never be opened
                    while (cursor.moveToNext())
                        try {
                            XHook hook = XHook.fromJSON(cursor.getString(0));
                            hooks.put(hook.getId(), hook);
                        } catch (Throwable ex) {
                            Log.w(TAG, "Definition not converted: " + ex);
                        }
                }
                Log.i(TAG, "Converting definitions=" + hooks.size());

                db.execSQL("DROP INDEX idx_hook");
                db.execSQL("DELETE FROM hook");
                db.execSQL("CREATE UNIQUE INDEX idx_hook ON hook(id)");
                for (XHook hook : hooks.values()) {
                    ContentValues cv = new ContentValues();
                    cv.put("id", hook.getId());
                    cv.put("definition", hook.toJSON());
                    if (db.insertWithOnConflict("hook", null, cv, SQLiteDatabase.CONFLICT_REPLACE) < 0)
                        throw new Throwable("Error inserting hook");
                }
            },
            db -> {
                db.execSQL("CREATE TABLE `group` (package TEXT NOT NULL, uid INTEGER NOT NULL, name TEXT NOT NULL, used INTEGER)");
                db.execSQL("CREATE UNIQUE INDEX idx_group ON `group`(package, uid, name)");
            },
            db -> {
                // When a hook was assigned, for the apps restricted recently
                db.execSQL("ALTER TABLE assignment ADD COLUMN assigned INTEGER");
            },
            db -> {
                // The assignments of a user, by the range of its uids, see XProvider.WHERE_USER
                db.execSQL("CREATE INDEX idx_assignment_uid ON assignment(uid)");
            },
            db -> {
                // The assignments of a hook, which renames and removals look up, see upgrade and
                // XProvider.removeObsoleteAssignments
                db.execSQL("CREATE INDEX idx_assignment_hook ON assignment(hook)");
            },
            db -> {
                // No query uses it: the log is looked up by the uids of its user. Each report had to update it
                db.execSQL("DROP INDEX idx_assignment_used");
            }
    };

    // Built-in hook names moved to another group by this or former versions, or which leave out fewer packages than
    // before: name, group now and, for the latter, the packages it left out before, like excludePackages. The apps
    // which restrict the group a hook moved to, or which it left out before, get it once, like the hooks an update
    // adds, the apps which restrict the hook keep it, see XProvider.assignMovedBuiltins; a restore of a backup made
    // before the move does the same, see Backup.completingMoved. The other apps had a hook which left out fewer
    // packages already, unless their user switched it off, which stays. New rows go at the end, see MOVED_UNLISTED.
    static final String[][] MOVED = new String[][]{
            {"Build.getRadioVersion", "Use.Tracking"},
            {"MediaDrm.getPropertyByteArray", "Read.Identifiers"},
            {"SubscriptionInfo.getMcc", "Use.Tracking"},
            {"SubscriptionInfo.getMccString", "Use.Tracking"},
            {"SubscriptionInfo.getMnc", "Use.Tracking"},
            {"SubscriptionInfo.getMncString", "Use.Tracking"},
            {"SubscriptionInfo.toString/plmn", "Use.Tracking"},
            // These left out all packages of Google and com.android.* before, now none
            {"ContentResolver.query26/gsf_id", "Read.Identifiers", "com\\.android\\..*,com\\.google\\.android\\..*"},
            {"ContentProviderClient.query26/gsf_id", "Read.Identifiers", "com\\.android\\..*,com\\.google\\.android\\..*"},
    };

    // The first rows of MOVED, which every release that writes the list of built-in definitions into its backups but
    // not the list of moved ones (2.1 to 2.3) had already, so its backups were made after these moves, see
    // Backup.completingMoved
    static final int MOVED_UNLISTED = 7;

    // The ids of the moved built-in definitions, in the order of MOVED
    static List<String> movedIds() {
        List<String> ids = new ArrayList<>();
        for (String[] move : MOVED)
            ids.add(XHook.builtinId(move[0]));
        return ids;
    }

    // Whether a moved hook goes to an app which restricts its group, see MOVED: a hook moved to another group to every
    // such app, one which leaves out fewer packages only to an app it left out before
    static boolean movedFor(String id, String packageName) {
        for (String[] move : MOVED)
            if (XHook.builtinId(move[0]).equals(id)) {
                if (move.length < 3)
                    return true;
                for (String regex : Util.split(move[2]))
                    if (packageName.matches(regex))
                        return true;
                return false;
            }
        return true;
    }

    // Built-in hook names renamed by this and former versions: old name, new name, see upgrade and Backup.renamed
    static final String[][] RENAMED = new String[][]{
            // The NMEA listener of GpsStatus registers on Android 9 only, Android 10 and later return false
            {"LocationManager.addNmeaListener5", "LocationManager.addNmeaListener27"},
            // Geofences get their fake region where they leave the app, so the app reads back the region it set
            {"Geofence$Builder.setCircularRegion", "GeofencingRequest.writeToParcel"},
            {"TelephonyManager/getNetworkCountryIso", "TelephonyManager.getNetworkCountryIso"},
            {"TelephonyManager/getNetworkCountryIso.30", "TelephonyManager.getNetworkCountryIso.30"},
            {"TelephonyManager/getNetworkOperator", "TelephonyManager.getNetworkOperator"},
            {"TelephonyManager/getNetworkOperatorName", "TelephonyManager.getNetworkOperatorName"},
            {"TelephonyManager/getSimCountryIso", "TelephonyManager.getSimCountryIso"},
            {"TelephonyManager/getSimOperator", "TelephonyManager.getSimOperator"},
            {"TelephonyManager/getSimOperatorName", "TelephonyManager.getSimOperatorName"},
            {"SystemProperties.get", "SystemProperties.native_get/serial"},
            {"SystemProperties.get/default", "SystemProperties.native_get.default/serial"},
            // Settings.*.getString calls getStringForUser, which is hooked; Settings.System gives android_id from Secure
            {"Settings.Secure.getString", "Settings.Secure.getStringForUser/android_id"},
            {"Settings.Secure.getString/android_id", "Settings.Secure.getStringForUser/android_id"},
            {"Settings.System.getString/android_id", "Settings.Secure.getStringForUser/android_id"},
            {"Settings.Secure.getString/input_method", "Settings.Secure.getStringForUser/input_method"},
            {"Settings.Secure.getString/bluetooth_name", "Settings.Secure.getStringForUser/bluetooth_name"},
            {"Settings.Global.getString/device_name", "Settings.Global.getStringForUser/device_name"},
            // ContentResolver.query without a cancellation signal ends in the query of API 26, which is hooked
            {"ContentResolver.query1/calendars", "ContentResolver.query26/calendars"},
            {"ContentResolver.query1/call_log", "ContentResolver.query26/call_log"},
            {"ContentResolver.query1/contacts", "ContentResolver.query26/contacts"},
            {"ContentResolver.query1/blockednumber", "ContentResolver.query26/blockednumber"},
            {"ContentResolver.query1/mmssms", "ContentResolver.query26/mmssms"},
            {"ContentResolver.query1/voicemail", "ContentResolver.query26/voicemail"},
            {"ContentResolver.query1/gsf_id", "ContentResolver.query26/gsf_id"},
            {"ContentResolver.query1/fb_attribution", "ContentResolver.query26/fb_attribution"},
            {"ContentResolver.query1/oaid", "ContentResolver.query26/oaid"},
            // The query of API 16 calls the query of API 26, which is hooked
            {"ContentResolver.query16/hidden", "ContentResolver.query26/hidden"},
            {"ContentResolver.query16/calendars", "ContentResolver.query26/calendars"},
            {"ContentResolver.query16/call_log", "ContentResolver.query26/call_log"},
            {"ContentResolver.query16/contacts", "ContentResolver.query26/contacts"},
            {"ContentResolver.query16/blockednumber", "ContentResolver.query26/blockednumber"},
            {"ContentResolver.query16/mmssms", "ContentResolver.query26/mmssms"},
            {"ContentResolver.query16/voicemail", "ContentResolver.query26/voicemail"},
            {"ContentResolver.query16/gsf_id", "ContentResolver.query26/gsf_id"},
            {"ContentResolver.query16/fb_attribution", "ContentResolver.query26/fb_attribution"},
            {"ContentResolver.query16/oaid", "ContentResolver.query26/oaid"},
            {"ContentResolver.query16/identifiers", "ContentResolver.query26/identifiers"},
            {"ContentResolver.query16/tracking", "ContentResolver.query26/tracking"},
            {"ContentResolver.query16/applications", "ContentResolver.query26/applications"},
            {"ContentResolver.query16/debugging", "ContentResolver.query26/debugging"},
            {"ContentResolver.query16/settings", "ContentResolver.query26/settings"},
            {"ContentResolver.query16/battery", "ContentResolver.query26/battery"},
            {"ContentProviderClient.query16/calendars", "ContentProviderClient.query26/calendars"},
            {"ContentProviderClient.query16/call_log", "ContentProviderClient.query26/call_log"},
            {"ContentProviderClient.query16/contacts", "ContentProviderClient.query26/contacts"},
            {"ContentProviderClient.query16/blockednumber", "ContentProviderClient.query26/blockednumber"},
            {"ContentProviderClient.query16/mmssms", "ContentProviderClient.query26/mmssms"},
            {"ContentProviderClient.query16/voicemail", "ContentProviderClient.query26/voicemail"},
            {"ContentProviderClient.query16/gsf_id", "ContentProviderClient.query26/gsf_id"},
            {"ContentProviderClient.query16/fb_attribution", "ContentProviderClient.query26/fb_attribution"},
            {"ContentProviderClient.query16/oaid", "ContentProviderClient.query26/oaid"},
            {"ContentProviderClient.query16/identifiers", "ContentProviderClient.query26/identifiers"},
            {"ContentProviderClient.query16/tracking", "ContentProviderClient.query26/tracking"},
            {"ContentProviderClient.query16/applications", "ContentProviderClient.query26/applications"},
            {"ContentProviderClient.query16/debugging", "ContentProviderClient.query26/debugging"},
            {"ContentProviderClient.query16/settings", "ContentProviderClient.query26/settings"},
            {"ContentProviderClient.query16/battery", "ContentProviderClient.query26/battery"},
            // Runtime.exec starts processes with ProcessBuilder.start, which is hooked
            {"Runtime.exec", "ProcessBuilder.start"},
            {"Runtime.exec/identifiers", "ProcessBuilder.start/identifiers"},
            {"Runtime.exec/packages", "ProcessBuilder.start/packages"},
            {"Runtime.exec/timezone", "ProcessBuilder.start/timezone"},
            {"Runtime.exec/features", "ProcessBuilder.start/features"},
            {"Runtime.exec/biometrics", "ProcessBuilder.start/biometrics"},
            {"Runtime.exec/resources", "ProcessBuilder.start/resources"},
            {"Runtime.exec/commands", "ProcessBuilder.start/commands"},
            // The clipboard is read by the clipboard manager; parcels of clip data are also of drag and drop
            {"ClipData.createFromParcel", "ClipboardManager.getPrimaryClip"},
            // The callbacks of audio devices are registered and get the devices the app may see, of infoListFromPortList,
            // like Android calls them at the registration
            {"AudioManager.registerAudioDeviceCallback", "AudioManager.infoListFromPortList"},
            // The ids of AdServices are faked in the results of the service, so the ids an app makes itself keep their values
            {"AdId.getAdId", "GetAdIdResult.createFromParcel"},
            {"AdId.isLimitAdTrackingEnabled", "GetAdIdResult.createFromParcel"},
            {"AdId.constructor", "GetAdIdResult.createFromParcel"},
            {"AppSetId.getId", "GetAppSetIdResult.createFromParcel"},
            {"AppSetId.constructor", "GetAppSetIdResult.createFromParcel"},
            // The charge time and battery saver are faked at the binder proxies, which BatteryManager and PowerManager call
            {"BatteryManager.computeChargeTimeRemaining", "IBatteryStats.computeChargeTimeRemaining"},
            {"PowerManager.isPowerSaveMode", "IPowerManager.isPowerSaveMode"},
            // The getters of properties call the native methods, which are hooked; get(key) calls native_get(key), which
            // calls native_get(key, default) from Android 11, see LIMITED
            {"SystemProperties.get/operator", "SystemProperties.native_get/operator"},
            {"SystemProperties.get.default/operator", "SystemProperties.native_get.default/operator"},
            {"SystemProperties.getInt/operator", "SystemProperties.native_get_int/operator"},
            {"SystemProperties.getLong/operator", "SystemProperties.native_get_long/operator"},
            {"SystemProperties.get/device", "SystemProperties.native_get/device"},
            {"SystemProperties.get.default/device", "SystemProperties.native_get.default/device"},
            {"SystemProperties.getLong/device", "SystemProperties.native_get_long/device"},
            {"SystemProperties.getInt/device", "SystemProperties.native_get_int/device"},
            {"SystemProperties.get/serial", "SystemProperties.native_get/serial"},
            {"SystemProperties.get.default/serial", "SystemProperties.native_get.default/serial"},
            {"SystemProperties.getInt/serial", "SystemProperties.native_get_int/serial"},
            {"SystemProperties.getLong/serial", "SystemProperties.native_get_long/serial"},
            {"SystemProperties.get/debugging", "SystemProperties.native_get/debugging"},
            {"SystemProperties.get.default/debugging", "SystemProperties.native_get.default/debugging"},
            {"SystemProperties.getInt/debugging", "SystemProperties.native_get_int/debugging"},
            {"SystemProperties.getLong/debugging", "SystemProperties.native_get_long/debugging"},
            {"SystemProperties.getBoolean/debugging", "SystemProperties.native_get_boolean/debugging"},
            {"SystemProperties.get/locale", "SystemProperties.native_get/locale"},
            {"SystemProperties.get.default/locale", "SystemProperties.native_get.default/locale"},
            {"SystemProperties.get/resources", "SystemProperties.native_get/resources"},
            {"SystemProperties.get.default/resources", "SystemProperties.native_get.default/resources"},
            {"SystemProperties.get/timezone", "SystemProperties.native_get/timezone"},
            {"SystemProperties.get.default/timezone", "SystemProperties.native_get.default/timezone"},
            // These call the variants with a subscription and with an executor, which are hooked
            {"CarrierConfigManager.getConfig", "CarrierConfigManager.getConfigForSubId"},
            {"CarrierConfigManager.getConfig/keys", "CarrierConfigManager.getConfigForSubId/keys"},
            {"PowerManager.addThermalStatusListener", "PowerManager.addThermalStatusListener/executor"},
            {"PowerManager.addThermalHeadroomListener", "PowerManager.addThermalHeadroomListener/executor"},
    };

    // Built-in hooks which are left out on Android versions where their method calls one which is hooked in the same group:
    // name, the hook which does it there, and the first and the last of these versions. An app which restricts the left out
    // one gets the other one instead, see upgrade and Backup.renamedForThisSdk.
    static final Object[][] LIMITED = new Object[][]{
            {"Context.sendOrderedBroadcast/hidden", "Context.sendOrderedBroadcast.options/hidden", 34, 999},
            {"PackageManager.queryIntentActivityOptions", "PackageManager.queryIntentActivityOptions.33", 33, 999},
            {"PendingIntent.getActivity", "PendingIntent.getActivity/options", 28, 30},
            {"PendingIntent.getActivities", "PendingIntent.getActivities/options", 28, 30},
            {"NetworkStatsManager.queryDetailsForUid", "NetworkStatsManager.queryDetailsForUidTagState", 28, 28},
            {"NetworkStatsManager.queryDetailsForUidTag", "NetworkStatsManager.queryDetailsForUidTagState", 28, 28},
            {"SystemProperties.native_get/operator", "SystemProperties.native_get.default/operator", 30, 999},
            {"SystemProperties.native_get/device", "SystemProperties.native_get.default/device", 30, 999},
            {"TelephonyManager.getNetworkCountryIso", "TelephonyManager.getNetworkCountryIso.30", 30, 999},
            {"SystemProperties.native_get/serial", "SystemProperties.native_get.default/serial", 30, 999},
            {"TelephonyManager.registerTelephonyCallback", "TelephonyManager.registerTelephonyCallback.33", 33, 999},
            {"PackageManager.hasSystemFeature/camera", "PackageManager.hasSystemFeature/version/camera", 36, 999},
            {"PackageManager.queryIntentActivityOptions/speech", "PackageManager.queryIntentActivityOptions.33/speech", 33, 999},
            {"PendingIntent.getActivity/speech", "PendingIntent.getActivity/options/speech", 28, 30},
            {"PendingIntent.getActivities/speech", "PendingIntent.getActivities/options/speech", 28, 30},
            {"IntentSender.sendIntent/permission/speech", "IntentSender.sendIntent/executor/speech", 36, 999},
            {"IntentSender.sendIntent/options/speech", "IntentSender.sendIntent/executor/speech", 36, 999},
            {"PackageManager.hasSystemFeature/microphone", "PackageManager.hasSystemFeature/version/microphone", 36, 999},
            {"PackageManager.getPackageArchiveInfo/analytics", "PackageManager.getPackageArchiveInfo/flags/analytics", 33, 999},
            {"PackageManager.hasSystemFeature/biometrics", "PackageManager.hasSystemFeature/version/biometrics", 36, 999},
            {"SystemProperties.native_get/debugging", "SystemProperties.native_get.default/debugging", 30, 999},
            {"PackageManager.hasSystemFeature", "PackageManager.hasSystemFeature/version", 36, 999},
            {"InputDevice.getDevice", "InputManager.getInputDevice", 28, 33},
            {"SystemProperties.native_get/locale", "SystemProperties.native_get.default/locale", 30, 999},
            {"LocationManager.addNmeaListener24a", "LocationManager.addNmeaListener24b", 28, 29},
            {"LocationManager.registerGnssStatusCallback24a", "LocationManager.registerGnssStatusCallback24b", 28, 29},
            {"PackageManager.hasSystemFeature/sensors", "PackageManager.hasSystemFeature/version/sensors", 36, 999},
            {"SystemProperties.native_get/resources", "SystemProperties.native_get.default/resources", 30, 999},
            {"SystemProperties.native_get/timezone", "SystemProperties.native_get.default/timezone", 30, 999},
    };

    // The name of the hook which does what a built-in one does on other Android versions, or null, see LIMITED
    static String limitedTo(String name) {
        for (Object[] limited : LIMITED)
            if (limited[0].equals(name) && Util.SDK >= (int) limited[2] && Util.SDK <= (int) limited[3])
                return (String) limited[1];
        return null;
    }

    // Built-in hook names removed by this and former versions, without a definition which took over; their assignments
    // are removed unless a custom definition has the same id, like one of Downloads, see XProvider.removeObsoleteAssignments
    static final String[] REMOVED = new String[]{
            "ActivityManager.getRecentTasks", "ActivityManager.getRunningServices",
            "ActivityManager.getRunningTasks",
            "ActivityThread.handleBindService/notification", "AppEventsLogger.activateApp/context",
            "AppEventsLogger.activateApp/context/id", "AppEventsLogger.deactivateApp/context",
            "AppEventsLogger.deactivateApp/context/id", "BlockGuardOs.open",
            // The partitions are made of the hooked properties ro.<partition>.build.fingerprint and date.utc, which give
            // the fake build like Build.FINGERPRINT and TIME; an empty list has no device of Android 10 or later
            "Build.getFingerprintedPartitions",
            "Bundle.get/location",
            "CameraManager2.registerAvailabilityCallback", "CameraManager2.registerTorchCallback",
            "ContentProviderClient.query1/blockednumber",
            "ContentProviderClient.query1/calendars", "ContentProviderClient.query1/call_log",
            "ContentProviderClient.query1/contacts", "ContentProviderClient.query1/fb_attribution",
            "ContentProviderClient.query1/gsf_id", "ContentProviderClient.query1/mmssms",
            "ContentProviderClient.query1/oaid", "ContentProviderClient.query1/voicemail",
            "ContentResolver.openTypedAssetFile/hidden", "ContentResolver/query1", "ContentResolver/query16",
            "ContentResolver/query26", "Fabric.with/kits",
            "FlurryAgent.endTimedEvent/id", "FlurryAgent.endTimedEvent/id/parameters", "FlurryAgent.logEvent/id",
            "FlurryAgent.logEvent/id/parameters", "FlurryAgent.logEvent/id/parameters/timed",
            "FlurryAgent.logEvent/id/timed", "FlurryAgent.onEndSession", "FlurryAgent.onPageView",
            "FlurryAgent.onStartSession", "FlurryAgent.onStartSession/apikey", "FlurryAgent.setAge",
            "FlurryAgent.setGender", "FlurryAgent.setLocation", "GoogleAnalytics.getInstance",
            "GoogleAnalytics.setDryRun", "Intent.createFromParcel", "Intent.createFromParcel/activity_recognition",
            "MediaRecorder.start", "MediaRecorder.stop", "NetworkInfo.createFromParcel",
            "NetworkInterface.networkInterfaces", "NsdManager.registerServiceInfoCallback/request",
            "PlaceLikelihoodBuffer.get", "PlaceLikelihoodBuffer.getCount", "ProcessBuilder.command/array",
            "ProcessBuilder.command/list", "Runtime.exec/array", "Runtime.exec/array/env",
            "Runtime.exec/array/env/file", "Runtime.exec/cmd", "Runtime.exec/cmd/env", "Runtime.exec/cmd/env/file",
            "StorageVolume.getStorageUuid", "StorageVolume.getUuid", "SubscriptionInfo.getSubscriptionId",
            "System.systemProperties", "System.unchangeableSystemProperties",
            "SystemProperties.get.default/build", "SystemProperties.get.default/vendor",
            "SystemProperties.get/build", "SystemProperties.get/vendor", "SystemProperties.getBoolean",
            "SystemProperties.getInt", "SystemProperties.getLong", "WebView.constructor.11",
            "WebView.constructor.15", "WebView.constructor.1a", "WebView.constructor.1b", "WebView.constructor.1c",
            "WebView.constructor.21", "WebView.constructor.23", "WebView.constructor.5",
            // getDefaultSensor picks from getSensorList, which is hooked
            "SensorManager.getDefaultSensor", "SensorManager.getDefaultSensor/wakeup",
            // Not in any version of the APS SDK; AdRegistration.setConsentStatus is hooked
            "Aps.setConsentStatus",
            // Vibrator is hooked as SystemVibrator, see XHook.resolveClassName, like the hooks of that name
            "Vibrator.areEffectsSupported", "Vibrator.areAllEffectsSupported", "Vibrator.arePrimitivesSupported",
            "Vibrator.areAllPrimitivesSupported", "Vibrator.getPrimitiveDurations", "Vibrator.getResonantFrequency",
            "Vibrator.getQFactor", "Vibrator.getInfo",
            // The callbacks of install sessions are told only about the sessions the app may know, see install_sessions.lua
            "PackageInstaller.registerSessionCallback", "PackageInstaller.registerSessionCallback/handler",
            "LauncherApps.registerPackageInstallerSessionCallback",
            // The callbacks of package changes are told about the app itself, see launcher_callbacks.lua
            "LauncherApps.registerCallback", "LauncherApps.registerCallback/handler",
            // The media provider decides by the caller (permission, ownership) whether a photo has its location, not by
            // this URI, so the URI the hook gave back changed no location but was not the one of Android; the readers of
            // the tags are hooked
            "MediaStore.setRequireOriginal",
            // The account types tell only which apps are installed, which AccountManager.getAuthenticatorTypes/apps of
            // Get.Applications hides; with Read.Account alone PackageManager shows the apps whose types it left out
            "AccountManager.getAuthenticatorTypes",
            // The advertising ids of Play services and microG are faked by their service (ServiceDispatcher.doConnected/adid),
            // the one of Huawei is not there (Context.bindService/identifiers and the settings and providers of identifiers),
            // so the Info an app makes itself keeps its values
            "AdvertisingIdClient$Info.getId", "AdvertisingIdClient$Info.isLimitAdTrackingEnabled",
            "HuaweiAdvertisingIdClient$Info.getId", "HuaweiAdvertisingIdClient$Info.isLimitAdTrackingEnabled",
            // Hooks of Android 8.1 only, which Doppel no longer supports; Android 9 and later have hooks of their own
            "AutofillManager.setState.enabled", "LauncherApps.CallbackMessageHandler.postOnPackagesSuspended.27",
            "LinkProperties.compareAddresses", "LinkProperties.compareDnses", "LinkProperties.compareAllRoutes",
            "LinkProperties.compareAllInterfaceNames", "TelephonyManager.requestNetworkScan.27",
            "SubscriptionManager.getActiveSubscriptionInfoList.27", "ISub.getActiveSubscriptionInfoList.27",
            "Activity.dispatchActivityResult/projection", "CameraManager2.openCameraDeviceUserAsync/handler",
            "ServiceManagerProxy.listServices/biometrics",
            // The network specifier is the subscription id of the TelephonyManager, never null like the hook gave
            "TelephonyManager.getNetworkSpecifier",
            // Fake boot time of 2.2: hooks of SystemClock.elapsedRealtime do not reach compiled app code from Android 12,
            // so apps got a mix of fake and real times
            "AlarmManager.set", "AlarmManager.set/listener", "AlarmManager.setAndAllowWhileIdle", "AlarmManager.setExact",
            "AlarmManager.setExact/listener", "AlarmManager.setExactAndAllowWhileIdle",
            "AlarmManager.setInexactRepeating", "AlarmManager.setRepeating", "AlarmManager.setWindow",
            "AlarmManager.setWindow/executor", "AlarmManager.setWindow/listener", "BlockGuardOs.open/boot_time",
            "Location.getElapsedRealtimeMillis", "Location.getElapsedRealtimeNanos", "Location.setElapsedRealtimeNanos",
            "Process.getStartElapsedRealtime", "Process.getStartRequestedElapsedRealtime", "SystemClock.elapsedRealtime",
            "SystemClock.elapsedRealtimeNanos", "UnixNativeDispatcher.open/boot_time",
            // Only the fake secure screen lock used them, see REMOVED_SETTINGS
            "DevicePolicyManager.isActivePasswordSufficient",
            "DevicePolicyManager.isActivePasswordSufficientForDeviceRequirement", "DevicePolicyManager.setMaximumTimeToLock"
    };

    // Definitions of Downloads which are built-in definitions of the same id now: name and the last version of Downloads.
    // An installed copy of such a version would replace the built-in definition (see XProvider.loadHooks), so it is
    // removed on each start, and a backup does not restore it (see Backup.plan); its assignments, which are of the same
    // id, stay. A copy of a higher version, which its user made, stays, and one with other contents than the published one,
    // where there is a third value, see contents.
    static final Object[][] ADOPTED = new Object[][]{
            // The configuration has the codes of the operator of Mobile operator, see configuration_createfromparcel
            {"Configuration.createFromParcel", 5},
            // The ones of 2.0, which fake less, like always the same name of the Wi-Fi network, and of which the ones of
            // the MAC addresses are of Use.Tracking, so they stay real for an app which restricts Read.Identifiers only
            {"WifiInfo.getSSID", 1, -1254293117},
            {"WifiInfo.getBSSID", 1, -885757995},
            {"WifiInfo.getMacAddress", 1, -604020633},
            {"WifiInfo.getIpAddress", 1, -853394428},
            {"BluetoothAdapter.getAddress", 1, -31510136},
            {"BluetoothAdapter.getName", 1, -270848841},
            {"NetworkInterface.getHardwareAddress", 1, -1545839230},
            {"NetworkInterface.getInetAddresses", 1, -605749650},
            {"SubscriptionInfo.getCountryIso", 1, 465896091},
            {"TelephonyManager.getCellLocation", 4, -1542139258}
    };

    // Whether a definition is an installed copy of Downloads of one which is built in now, see ADOPTED
    static boolean isAdopted(JSONObject jhook) {
        for (Object[] adopted : ADOPTED)
            if (isDownloaded(jhook.optString("collection"), jhook.optInt("version", 0)) &&
                    adopted[0].equals(jhook.optString("name")) && jhook.optInt("version", 0) <= (int) adopted[1] &&
                    (adopted.length < 3 || contents(jhook) == (int) adopted[2]))
                return true;
        return false;
    }

    // What a user can change of a definition without raising its version, as one number
    static int contents(JSONObject jhook) {
        StringBuilder text = new StringBuilder();
        for (String field : new String[]{"group", "author", "description", "className", "methodName", "parameterTypes",
                "returnType", "minSdk", "maxSdk", "excludePackages", "enabled", "optional", "usage", "notify", "luaScript",
                "settings"})
            text.append(jhook.isNull(field) ? "" : jhook.opt(field)).append('\n');
        return text.toString().hashCode();
    }

    // Whether a definition with the id of a built-in one was installed from Downloads, where each has a version; a built-in
    // one has none, so one the user edited has 0, see HookForm
    static boolean isDownloaded(String collection, int version) {
        return (Util.COLLECTION_DEFAULT.equals(collection) && version > 0);
    }

    // Settings of all users and apps which no script reads anymore, removed on each start, see upgrade
    static final String[] REMOVED_SETTINGS = new String[]{
            // Restricted apps run only programs of their native library folder, so there are no allowed commands, see
            // commands_blocked.lua
            "commands.allowed", "commands.regex",
            // The fake secure screen lock: Use.Tracking always hides the lock, see device_details.lua
            "lock.type",
            // The fake boot time of 2.2, see REMOVED
            "value.boot_offset"
    };

    private final SQLiteDatabase db;
    // Reads run together, a write runs alone; fair, so reads do not hold off a write, and wait behind a queued one
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock(true);

    private XDatabase(SQLiteDatabase db) {
        this.db = db;
    }

    static XDatabase open() throws Throwable {
        File data = Environment.getDataDirectory();
        File dir = folder(new File(data, "system" + File.separator + "xlua"),
                new File(data, "system_de" + File.separator + "0" + File.separator + "xlua"));
        File file = new File(dir, "xlua.db");
        if (!dir.isDirectory() && !dir.mkdirs())
            throw new IOException("Cannot create " + dir);

        XDatabase database = open(file);

        // Owner and group (system): rwx for the folder, rw for the files, world: ---
        Util.setPermissions(dir.getAbsolutePath(), 0770, Process.SYSTEM_UID, Process.SYSTEM_UID);
        File[] files = dir.listFiles();
        if (files != null)
            for (File f : files)
                Util.setPermissions(f.getAbsolutePath(), 0660, Process.SYSTEM_UID, Process.SYSTEM_UID);
        return database;
    }

    // Any app can search /data/system and so see a folder there, but no app can search /data/system_de, so every name in
    // it gives an app EACCES, like on a device without Doppel; vold makes the folder of the system user 0 before system
    // server starts. The folder of older versions is copied, because rename refuses folders of different encryption keys,
    // and is kept in use, with all restrictions, when the copy fails, until the next start tries again.
    static File folder(File old, File dir) {
        try {
            File[] files = old.listFiles();
            if (files != null && !new File(dir, "xlua.db").exists()) {
                // Complete before the rename, so an interrupted copy leaves the old database in use
                File tmp = new File(dir.getPath() + ".tmp");
                delete(tmp);
                // The rename needs no folder or an empty one; files left there, like a write-ahead log, would fail it
                delete(dir);
                if (!tmp.mkdir())
                    throw new IOException("Cannot create " + tmp);
                for (File f : files)
                    try (FileOutputStream out = new FileOutputStream(new File(tmp, f.getName()))) {
                        Files.copy(f.toPath(), out);
                        out.getFD().sync();
                    }
                if (!tmp.renameTo(dir))
                    throw new IOException("Cannot rename " + tmp);
                Log.i(TAG, "Database moved from " + old + " to " + dir);
            }
            // Not mkdirs: the folder of user 0 belongs to vold
            if (!dir.isDirectory() && !dir.mkdir())
                throw new IOException("Cannot create " + dir);
            if (files != null)
                delete(old);
            return dir;
        } catch (IOException ex) {
            Log.e(TAG, Log.getStackTraceString(ex));
            return old;
        }
    }

    // The folders of the database hold only files
    private static void delete(File dir) {
        File[] files = dir.listFiles();
        if (files != null)
            for (File f : files)
                f.delete();
        dir.delete();
    }

    // A database file upgraded to the current version, a new one when it is corrupt; also for the test of the migrations,
    // see XDatabaseTest
    static XDatabase open(File file) throws Throwable {
        try {
            XDatabase database = openOnce(file);
            // Closed when the maintenance of the start found the corruption, see upgrade
            if (database.isOpen())
                return database;
        } catch (Throwable ex) {
            if (!isCorruption(ex))
                throw ex;
        }
        // Android 9 calls the handler only for the exception itself, not for one which has it as its cause, like of a damaged
        // android_metadata, which is read while opening, so the file is still there and would fail every start
        if (file.exists()) {
            corrupt(file);
            SQLiteDatabase.deleteDatabase(file);
        }
        return openOnce(file);
    }

    private static boolean isCorruption(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause())
            if (cause instanceof SQLiteDatabaseCorruptException)
                return true;
        return false;
    }

    private static XDatabase openOnce(File file) throws Throwable {
        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(file.getPath(), null, ON_CORRUPTION);
        // Write-ahead logging gives a connection pool, so reads (on every app start) do not wait for each other
        db.enableWriteAheadLogging();
        Log.i(TAG, "Database file=" + file);

        XDatabase database = new XDatabase(db);
        try {
            database.upgrade();
        } catch (Throwable ex) {
            db.close();
            throw ex;
        }
        return database;
    }

    // A corrupt database is closed by Android when a query or a statement finds it, also while it is in use
    boolean isOpen() {
        return db.isOpen();
    }

    private void upgrade() throws Throwable {
        for (int i = 0; i < MIGRATIONS.length; i++) {
            final int version = i + 1;
            if (db.needUpgrade(version)) {
                Log.i(TAG, "Database upgrade version " + version);
                final Migration migration = MIGRATIONS[i];
                write(db -> {
                    migration.run(db);
                    db.setVersion(version);
                    return null;
                });
            }
        }
        Log.i(TAG, "Database version=" + db.getVersion());

        // Most restrictions work without this (renamed hooks not until a start succeeds), none without the migrations: a
        // failure, like of a full disk, rolls back, where open would close the database and every restricted app would
        // start without hooks
        try {
            write(db -> {
                // A built-in definition the user edited under its former name keeps its apps, which would lose what the
                // user changed else; an installed copy of Downloads does not, the built-in one of now is better
                Set<String> edited = new HashSet<>();
                try (Cursor cursor = db.query("hook", new String[]{"id", "definition"}, null, null, null, null, null)) {
                    while (cursor.moveToNext())
                        try {
                            JSONObject jhook = new JSONObject(cursor.getString(1));
                            if (!isDownloaded(jhook.optString("collection"), jhook.optInt("version", 0)))
                                edited.add(cursor.getString(0));
                        } catch (JSONException ignored) {
                        }
                }

                for (String[] renamed : RENAMED)
                    if (!edited.contains(XHook.builtinId(renamed[0])))
                        rename(db, renamed[0], renamed[1]);
                // After the renames, which can give a hook which is left out on this Android version
                for (Object[] limited : LIMITED) {
                    String to = limitedTo((String) limited[0]);
                    if (to != null && !edited.contains(XHook.builtinId((String) limited[0])))
                        rename(db, (String) limited[0], to);
                }
                for (Object[] adopted : ADOPTED) {
                    String[] id = new String[]{XHook.builtinId((String) adopted[0])};
                    String definition = null;
                    try (Cursor cursor = db.query("hook", new String[]{"definition"}, "id = ?", id, null, null, null)) {
                        if (cursor.moveToFirst())
                            definition = cursor.getString(0);
                    }
                    // A definition which cannot be read stays, like loadHooks leaves it
                    boolean copy = false;
                    try {
                        copy = (definition != null && isAdopted(new JSONObject(definition)));
                    } catch (JSONException ignored) {
                    }
                    if (copy)
                        Log.i(TAG, "Removed copy of built-in hook " + id[0] + " rows=" + db.delete("hook", "id = ?", id));
                }
                for (String name : REMOVED_SETTINGS) {
                    int rows = db.delete("setting", "name = ?", new String[]{name});
                    if (rows > 0)
                        Log.i(TAG, "Removed setting " + name + " rows=" + rows);
                }
                // The reasons why apps ran without their hooks, which 2.4 stored and nothing read
                db.delete("setting", "user = -1 AND category = 'engine'", null);

                // Hooks are installed again and errors reported again after a restart; only the rows which changed
                // are written, else every boot would write all assignments of all apps
                ContentValues cv = new ContentValues();
                cv.put("installed", -1);
                cv.putNull("exception");
                Log.i(TAG, "Reset assigned hook data count=" +
                        db.update("assignment", cv, "installed IS NOT -1 OR exception IS NOT NULL", null));
                return null;
            });
        } catch (Throwable ex) {
            Log.e(TAG, Log.getStackTraceString(ex));
        }
    }

    // An assignment with the new id can exist already, then the one with the old id is removed
    private static void rename(SQLiteDatabase db, String name, String to) {
        String[] from = new String[]{XHook.builtinId(name)};
        ContentValues cv = new ContentValues();
        cv.put("hook", XHook.builtinId(to));
        long rows = db.updateWithOnConflict("assignment", cv, "hook = ?", from, SQLiteDatabase.CONFLICT_IGNORE);
        long removed = db.delete("assignment", "hook = ?", from);
        if (rows > 0 || removed > 0)
            Log.i(TAG, "Renamed hook " + from[0] + " into " + cv.get("hook") + " rows=" + rows + " removed=" + removed);
    }

    // For the test of the migrations, see XDatabaseTest; the service never closes its database, Android does when it is corrupt
    @VisibleForTesting
    void close() {
        db.close();
    }

    // Reads do not need a transaction, and no write runs during one, so its statements see one state; returned cursors
    // should be filled before returning. Not for what a lookup can do.
    <T> T read(Operation<T> operation) throws Throwable {
        lock.readLock().lock();
        try {
            return operation.run(db);
        } finally {
            lock.readLock().unlock();
        }
    }

    // A read which does not wait for a write, and which a write does not wait for: one statement, which sees what was
    // committed when it started. Write-ahead logging gives it a connection of its own while a write runs (see open), and it
    // never sees a write in progress. What read adds is one state for all statements of the read and for all windows of a
    // cursor, which Android fills by running the statement again (a row which moved meanwhile would show twice and another
    // not); so a lookup is one statement of which the rows fit the first window (2 MB), read into memory before returning.
    // The calls of apps which start (settings, the assignments of one app) are lookups, so none waits for a write.
    <T> T lookup(Operation<T> operation) throws Throwable {
        return operation.run(db);
    }

    // A write in a transaction
    <T> T write(Operation<T> operation) throws Throwable {
        lock.writeLock().lock();
        try {
            db.beginTransaction();
            try {
                T result = operation.run(db);
                db.setTransactionSuccessful();
                return result;
            } finally {
                db.endTransaction();
            }
        } finally {
            lock.writeLock().unlock();
        }
    }
}
