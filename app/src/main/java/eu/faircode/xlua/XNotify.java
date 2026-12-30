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

import android.annotation.SuppressLint;
import android.app.LocaleManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.usage.UsageEvents;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.LocaleList;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

// Notifications of the service in system server, shown to the user of an app.
// The context is a context of the user, with the resources of system server.
final class XNotify {
    private static final String TAG = "XLua.Notify";

    // New apps and errors, which pop up; restrictions, which do not. An app cannot raise the importance of a channel, and
    // lowers it only while the user changed nothing on it, so the former channel of all notifications is the channel
    // which pops up.
    private static final String CHANNEL_ALERTS = "xlua";
    private static final String CHANNEL_USAGE = "xlua_usage";

    // The tags of all notifications start with xlua_, and those of an app end with its package, see tag; the id is its uid
    private static final String TAG_PREFIX = "xlua_";
    private static final String TAG_NEW_APP = TAG_PREFIX + "new_app";
    private static final String TAG_EXCEPTION = TAG_PREFIX + "exception";
    private static final String TAG_UNHOOKED = TAG_PREFIX + "unhooked";
    private static final String TAG_USAGE = TAG_PREFIX + "use_"; // + group
    private static final String TAG_DATA_LOST = TAG_PREFIX + "data_lost";
    private static final String TAG_DATA_FAILED = TAG_PREFIX + "data_failed";
    private static final String TAG_BACKUP_FAILED = TAG_PREFIX + "backup_failed";

    private static final String APP_NAME = "Doppel"; // Like app_name, which is not translated

    // Resources of the module version which runs, see loadResources
    private static volatile Resources resources = null;

    // The languages of the names of the channels, which all users share, see getSettingsContext, so they are those of the
    // user notified last, null when the channels are to be made; and the hidden method which posts, looked up once
    private static volatile LocaleList channels = null;
    private static volatile Method notifyMethod = null;

    // The field of a listener of system server which tells whether the system itself registered it, see hideFromListeners
    private static volatile Field systemField = null;

    // The methods of all versions which call isVisibleToListener, sendAccessibilityEvent or the reports to usage stats,
    // see deoptimize
    private static final Set<String> CALLERS = new HashSet<>(Arrays.asList(
            "getActiveNotificationsFromListener", "getSnoozedNotificationsFromListener", "addToListIfNeeded",
            "makeRankingUpdateLocked", "notifyPostedLocked", "prepareNotifyPostedLocked", "notifyRemovedLocked",
            "notifyRankingUpdateLocked", "updateUriPermissionsForActiveNotificationsLocked", "onNotificationEnqueued",
            "onNotificationEnqueuedLocked", "notifyAssistantSnoozedLocked", "onNotificationsSeenLocked",
            "notifyAssistantLocked", "notifyAssistantFeedbackReceived", "buzzBeepBlinkLocked",
            "reportSeen", "reportUserInteraction", "maybeRecordInterruptionLocked", "setNotificationsShownFromListener",
            "snoozeNotificationLocked", "onNotificationVisibilityChanged", "onNotificationClick", "onNotificationActionClick",
            "onNotificationDirectReplied", "onNotificationSmartReplySent", "onNotificationExpansionChanged",
            // Android 17 calls isVisibleToListener here too
            "cancelNotificationsFromListener"));

    private XNotify() {
    }

    // The code in system server keeps running after an update of the module until a reboot,
    // with the resource ids of its own version, which an update can change, so the resources are kept
    static void loadResources(Context context) throws PackageManager.NameNotFoundException {
        resources = context.getPackageManager().getResourcesForApplication(BuildConfig.APPLICATION_ID);
    }

    // The notification of an app is updated at most this often, per tag: a hook which notifies on each use, or an app which
    // reports in a loop, would else keep the notification service of system server busy, which does not limit the
    // notifications of system server; the update says the same each time, but for the name of a hook which failed
    static final long MIN_INTERVAL = 5000L;
    // By the time of the last update of each tag of each app, which are as many as apps are there and groups they use
    // shortcut: cleared when it grows past MAX_TRACKED, so a few updates come early then; upgrade to removing the entries of
    // removed apps if it ever grows that much
    private static final Map<String, Long> updated = new ConcurrentHashMap<>();
    static final int MAX_TRACKED = 8192;

    // Whether a notification may be updated now (ms of a clock which does not go back); counts as the update
    static boolean due(Map<String, Long> updated, String key, long now) {
        if (updated.size() > MAX_TRACKED)
            updated.clear();
        boolean[] due = {false};
        updated.compute(key, (k, last) -> {
            if (last == null || now - last >= MIN_INTERVAL || now < last) {
                due[0] = true;
                return now;
            }
            return last;
        });
        return due[0];
    }

    private static boolean due(int userid, String tag) {
        return due(updated, userid + ":" + tag, SystemClock.elapsedRealtime());
    }

    // The tag of a notification of an app: with its package, since apps can share the uid, which is the id
    static String tag(String kind, String packageName) {
        return kind + ":" + packageName;
    }

    // Whether a notification is of an app; a group of a user can have any name, a package has no colon
    static boolean isOf(String tag, String packageName) {
        return (tag != null && tag.startsWith(TAG_PREFIX) && tag.endsWith(":" + packageName));
    }

    // An app used a restricted function; hooks which notify on each use update the notification without alerting
    static void notifyUsage(Context context, int userid, int uid, String packageName, String group, String hookid)
            throws Throwable {
        String tag = tag(TAG_USAGE + group, packageName);
        if (!due(userid, tag))
            return;
        context = getSettingsContext(context);
        Notification.Builder builder = getBuilder(context, false);
        builder.setOnlyAlertOnce(true);
        builder.setSmallIcon(android.R.drawable.ic_dialog_info);
        builder.setContentTitle(getText(context, r -> r.getString(R.string.msg_usage, Groups.getTitle(r, group))));
        builder.setContentText(getLabel(context, packageName));
        if (BuildConfig.DEBUG)
            builder.setSubText(hookid);
        builder.setContentIntent(getAppIntent(context, uid, packageName));
        notifyAsUser(context, tag, uid, builder.build(), userid);
    }

    // A hook of an app failed
    static void notifyException(Context context, int userid, int uid, String packageName, String hookid) throws Throwable {
        String tag = tag(TAG_EXCEPTION, packageName);
        if (!due(userid, tag))
            return;
        context = getSettingsContext(context);
        Notification.Builder builder = getBuilder(context, true);
        builder.setSmallIcon(android.R.drawable.ic_dialog_alert);
        // Several hooks of an app can fail at once, each with its own report
        builder.setOnlyAlertOnce(true);
        builder.setContentTitle(getText(context, r -> r.getString(R.string.msg_exception, hookid)));
        builder.setContentText(getLabel(context, packageName));
        builder.setContentIntent(getAppIntent(context, uid, packageName));
        notifyAsUser(context, tag, uid, builder.build(), userid);
    }

    // A restricted app ran with its real values, because the service did not answer when it started or runs another version of
    // the module, see XProvider.ENGINE_HOOK; told once per app and boot, see XProvider.Report.notifyUnhooked
    static void notifyUnhooked(Context context, int userid, int uid, String packageName) throws Throwable {
        context = getSettingsContext(context);
        Notification.Builder builder = getBuilder(context, true);
        builder.setSmallIcon(android.R.drawable.ic_dialog_alert);
        builder.setOnlyAlertOnce(true);
        builder.setContentTitle(getText(context, r -> r.getString(R.string.msg_unhooked)));
        builder.setContentText(getLabel(context, packageName));
        builder.setContentIntent(getAppIntent(context, uid, packageName));
        notifyAsUser(context, tag(TAG_UNHOOKED, packageName), uid, builder.build(), userid);
    }

    // The database was corrupt and is gone (lost), so no app is restricted anymore, which looks like a fresh install;
    // or the service could not load its data, so the restricted apps which start meanwhile run without hooks
    static void notifyData(Context context, int userid, boolean lost) throws Throwable {
        context = getSettingsContext(context);
        Notification.Builder builder = getBuilder(context, true);
        builder.setSmallIcon(android.R.drawable.ic_dialog_alert);
        int title = (lost ? R.string.msg_data_lost : R.string.msg_data_failed);
        int text = (lost ? R.string.msg_data_lost_hint : R.string.msg_data_failed_hint);
        builder.setContentTitle(getText(context, r -> r.getString(title)));
        // Up to Android 11 a notification without a style or actions cannot be expanded, which leaves one line of the text
        String hint = getText(context, r -> r.getString(text));
        builder.setContentText(hint);
        builder.setStyle(new Notification.BigTextStyle().bigText(hint));
        Intent main = new Intent()
                .setClassName(BuildConfig.APPLICATION_ID, ActivityMain.class.getName())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        builder.setContentIntent(PendingIntent.getActivity(context, 0, main,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        notifyAsUser(context, lost ? TAG_DATA_LOST : TAG_DATA_FAILED, 0, builder.build(), userid);
    }

    // An automatic backup failed, with why, see XProvider.notifyBackup; a later failure replaces it
    static void notifyBackup(Context context, int userid, String reason) throws Throwable {
        context = getSettingsContext(context);
        Notification.Builder builder = getBuilder(context, true);
        builder.setSmallIcon(android.R.drawable.ic_dialog_alert);
        builder.setContentTitle(getText(context, r -> r.getString(R.string.msg_auto_failed)));
        builder.setContentText(reason);
        builder.setStyle(new Notification.BigTextStyle().bigText(reason));
        Intent main = new Intent()
                .setClassName(BuildConfig.APPLICATION_ID, ActivityMain.class.getName())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        builder.setContentIntent(PendingIntent.getActivity(context, 0, main,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        notifyAsUser(context, TAG_BACKUP_FAILED, 0, builder.build(), userid);
    }

    // An app was installed
    static void notifyNewApp(Context context, int userid, int uid, String packageName) throws Throwable {
        context = getSettingsContext(context);
        Notification.Builder builder = getBuilder(context, true);
        builder.setSmallIcon(android.R.drawable.ic_dialog_alert);
        builder.setContentTitle(getText(context, r -> r.getString(R.string.msg_review_settings)));
        builder.setContentText(getLabel(context, packageName));
        builder.setContentIntent(getAppIntent(context, uid, packageName));
        notifyAsUser(context, tag(TAG_NEW_APP, packageName), uid, builder.build(), userid);
    }

    // Other apps with notification access, like the companion app of a watch, would get these notifications, and with them
    // that Doppel runs and which apps it restricts: they go only to the listeners the system registered itself, the status
    // bar, so other listeners see what they see on a device without Doppel, where these notifications do not exist.
    // This check also serves their lists of active and snoozed notifications, the ranking and the removals. The changes
    // of Doppel's channels and the list of channels of a listener with a companion device leave them out too, usage stats,
    // which apps with usage access read, get no event of them, and accessibility services get no notification event of
    // them, so screen readers do not announce them, also not to the user, like for a notification which does not exist.
    // The compiler of system server may have inlined the hooked methods into their callers, out of reach of the hooks,
    // which is likely for small ones, like isVisibleToListener up to Android 11, so their callers run in the interpreter.
    // All callers run in the interpreter from boot, also where no app is restricted, like makeRankingUpdateLocked, which
    // notifyPostedLocked and notifyRankingUpdateLocked run for each listener over all notifications under the lock of the
    // notifications
    // shortcut: a vendor build which R8 optimizes otherwise or a framework whose deoptimization does not reach the
    // callers still bypasses the hooks
    // shortcut: an accessibility service can still read them in the shade and in the window where they pop up, a status
    // bar which a vendor does not register as system loses them, the rare notification of the settings provider itself
    // after a restore of the hotspot settings on Android 11 to 14 loses its usage events too, and a listener can still
    // cancel them with all others and, when it guesses their keys or names, snooze them, up to Android 16 mark them shown
    // or cancel them one by one, update Doppel's channels with a companion device or, from later releases of Android 15,
    // make a conversation channel of them, where Android without them throws or, from later releases of Android 16, answers
    // null; answer that if probes use it
    // A step which fails, like for a method a vendor changed, is logged and keeps none of the others from running
    static void hideFromListeners(XBackend backend, ClassLoader classLoader) throws Throwable {
        // AOSP frameworks/base: services/core/java/com/android/server/notification/NotificationManagerService.java
        String name = "com.android.server.notification.NotificationManagerService";
        Class<?> service = Class.forName(name, false, classLoader);
        Class<?> listeners = Class.forName(name + "$NotificationListeners", false, classLoader);
        Class<?> assistants = Class.forName(name + "$NotificationAssistants", false, classLoader);
        Class<?> snooze = findClass(name + "$SnoozeNotificationRunnable", classLoader);
        // Up to Android 13 the service alerts itself, later releases of Android 14 have both, of which a flag chooses one
        Class<?> attention = findClass("com.android.server.notification.NotificationAttentionHelper", classLoader);

        // boolean isVisibleToListener(StatusBarNotification sbn, [int notificationType,] ManagedServiceInfo listener)
        int hooked = 0;
        try {
            hooked = backend.hookAll(service, "isVisibleToListener", new XBackend.Callback() {
                @Override
                void after(XCall call) {
                    if (Boolean.TRUE.equals(call.getResult()) &&
                            hide(() -> isOwn((StatusBarNotification) call.args[0]) && !isSystem(call.args[call.args.length - 1])))
                        call.setResult(false);
                }
            });
        } catch (Throwable ex) {
            XCore.log(ex);
        }
        if (hooked == 0)
            XCore.log("Notifications not hidden: no isVisibleToListener method of " + name + " hooked");

        // protected void notifyNotificationChannelChanged(String pkg, UserHandle user, NotificationChannel channel,
        //   int modificationType), which tells the listeners with a companion device, from Android 11 the system ones and
        // from Android 12 the assistant too; the status bar does not need the changes of Doppel's channels, which come
        // with each notification
        for (Method method : listeners.getDeclaredMethods())
            if (method.getName().equals("notifyNotificationChannelChanged") && method.getParameterTypes()[0] == String.class)
                try {
                    backend.hook(method, new XBackend.Callback() {
                        @Override
                        void before(XCall call) {
                            if (hide(() -> call.args[2] != null && isOwn((String) call.args[0], getId(call.args[2]))))
                                call.setResult(null);
                        }
                    });
                    hooked++;
                } catch (Throwable ex) {
                    XCore.log(ex);
                }

        // void sendAccessibilityEvent(Notification notification, CharSequence packageName) up to Android 10,
        // void sendAccessibilityEvent(NotificationRecord record) from Android 11, in NotificationAttentionHelper too in later
        // releases of Android 14 and only there from Android 15, boolean from Android 17, which returns whether it sent the
        // event: false, Android's own answer with accessibility off, since null for a boolean would throw in the caller
        XBackend.Callback accessibility = new XBackend.Callback() {
            @Override
            void before(XCall call) {
                if (hide(() -> (call.args.length == 2
                        ? isOwn(String.valueOf(call.args[1]), ((Notification) call.args[0]).getChannelId())
                        : isOwn(getSbn(call.args[0])))))
                    call.setResult(((Method) call.method).getReturnType() == boolean.class ? Boolean.FALSE : null);
            }
        };
        for (Class<?> cls : new Class<?>[]{service, attention})
            if (cls != null)
                try {
                    hooked += backend.hookAll(cls, "sendAccessibilityEvent", accessibility);
                } catch (Throwable ex) {
                    XCore.log(ex);
                }

        // The events of usage stats, which apps with usage access read: from Android 9 maybeRecordInterruptionLocked calls
        // public void reportInterruptiveNotification(String packageName, String channelId, int userId) of the local service
        // next to the history of notifications, which only the system reads and which keeps them; the local service gets
        // public void reportEvent(String packageName, int userId, int eventType) when a notification is seen or used,
        // by reportSeen and reportUserInteraction, without the channel, but only Doppel's notifications are of the
        // settings provider in normal use, see getSettingsContext
        // AOSP frameworks/base: services/usage/java/com/android/server/usage/UsageStatsService.java
        try {
            Class<?> stats = Class.forName("com.android.server.usage.UsageStatsService$LocalService", false, classLoader);
            hooked += backend.hookAll(stats, "reportInterruptiveNotification", new XBackend.Callback() {
                @Override
                void before(XCall call) {
                    if (hide(() -> isOwn((String) call.args[0], (String) call.args[1])))
                        call.setResult(null);
                }
            });
            backend.hook(stats.getDeclaredMethod("reportEvent", String.class, int.class, int.class), new XBackend.Callback() {
                @Override
                void before(XCall call) {
                    // UsageEvents.Event.USER_INTERACTION and NOTIFICATION_SEEN, which is hidden
                    if (hide(() -> XCore.SETTINGS_PACKAGE.equals(call.args[0]) &&
                            (call.args[2].equals(UsageEvents.Event.USER_INTERACTION) || call.args[2].equals(10))))
                        call.setResult(null);
                }
            });
            hooked++;
        } catch (Throwable ex) {
            XCore.log(ex);
        }

        // The binder and the delegate, which the status bar tells what the user sees and does, are of classes without a
        // name of their own, the binder up to Android 16, so they are taken from the objects, of which the service makes
        // one each
        try {
            hooked += backend.hookAll(service, "onStart", new XBackend.Callback() {
                @Override
                void after(XCall call) {
                    XCore.enterService();
                    try {
                        hideFromBinder(backend, getField(service, call.thisObject, "mService").getClass());
                    } catch (Throwable ex) {
                        XCore.log(ex);
                    }
                    try {
                        Class<?> delegate = getField(service, call.thisObject, "mNotificationDelegate").getClass();
                        Log.i(TAG, "Delegate deoptimized=" + deoptimize(backend, delegate));
                    } catch (Throwable ex) {
                        XCore.log(ex);
                    } finally {
                        XCore.leaveService();
                    }
                }
            });
        } catch (Throwable ex) {
            XCore.log(ex);
        }

        int deoptimized = deoptimize(backend, service, listeners, assistants, snooze, attention);
        Log.i(TAG, "Listener hooks=" + hooked + " deoptimized=" + deoptimized);
    }

    private static void hideFromBinder(XBackend backend, Class<?> binder) {
        int deoptimized = deoptimize(backend, binder);
        int hooked = 0;
        try {
            // ParceledListSlice<NotificationChannel> getNotificationChannelsFromPrivilegedListener(
            //   INotificationListener token, String pkg, UserHandle user), of which the list is made for the call
            hooked = backend.hookAll(binder, "getNotificationChannelsFromPrivilegedListener", new XBackend.Callback() {
                @Override
                void after(XCall call) {
                    Object slice = call.getResult();
                    if (slice != null)
                        hide(() -> {
                            Iterator<?> channels = ((List<?>) slice.getClass().getMethod("getList").invoke(slice)).iterator();
                            while (channels.hasNext())
                                if (isOwn((String) call.args[1], getId(channels.next())))
                                    channels.remove();
                            return true;
                        });
                }
            });
        } catch (Throwable ex) {
            XCore.log(ex);
        }
        Log.i(TAG, "Listener binder hooks=" + hooked + " deoptimized=" + deoptimized);
    }

    // A class which only some versions have, else null
    private static Class<?> findClass(String name, ClassLoader classLoader) {
        try {
            return Class.forName(name, false, classLoader);
        } catch (ClassNotFoundException ignored) {
            return null;
        }
    }

    // The callers of the hooked methods of all versions, in the service, its binder, delegate, listeners, assistants,
    // snoozing and the helper which alerts, run in the interpreter, which calls the hooked methods also where the compiler
    // inlined them; a method which cannot be deoptimized keeps its compiled code, without stopping the others
    private static int deoptimize(XBackend backend, Class<?>... classes) {
        int count = 0;
        for (Class<?> cls : classes)
            if (cls != null)
                for (Method method : cls.getDeclaredMethods())
                    if ((CALLERS.contains(method.getName()) || isAccessor(method)) && !Modifier.isAbstract(method.getModifiers()))
                        try {
                            if (backend.deoptimize(method))
                                count++;
                            else
                                Log.w(TAG, "Cannot deoptimize " + method);
                        } catch (Throwable ex) {
                            Log.w(TAG, "Deoptimize " + method + ": " + ex);
                        }
        return count;
    }

    // Up to Android 11 the inner classes call isVisibleToListener, which is private there, through an accessor:
    // static boolean access$NNNN(NotificationManagerService service, StatusBarNotification sbn, ManagedServiceInfo listener)
    private static boolean isAccessor(Method method) {
        Class<?>[] types = method.getParameterTypes();
        return (Modifier.isStatic(method.getModifiers()) && method.getReturnType() == boolean.class && types.length == 3 &&
                types[0] == method.getDeclaringClass() && types[1] == StatusBarNotification.class);
    }

    // A check of system server for the service, so the hooks of system server do not restrict it,
    // often under the lock of its notifications: an error keeps the answer of Android
    private static boolean hide(Callable<Boolean> check) {
        XCore.enterService();
        try {
            return check.call();
        } catch (Throwable ex) {
            XCore.log(ex);
            return false;
        } finally {
            XCore.leaveService();
        }
    }

    // Notifications of system server of any user on the channels of Doppel, also the summary which Android posts to group
    // them, which has the channel of one of them
    @SuppressLint("NewApi") // StatusBarNotification.getUid is a hidden public method on Android 9, and this runs in system server
    private static boolean isOwn(StatusBarNotification sbn) {
        return (Util.getAppId(sbn.getUid()) == Process.SYSTEM_UID && isOwnChannel(sbn.getNotification().getChannelId()));
    }

    // Without a uid: Doppel posts as system server with the package of the settings provider, see getSettingsContext;
    // earlier versions posted new apps as the framework, where their channel stays
    private static boolean isOwn(String pkg, String channel) {
        return (("android".equals(pkg) || XCore.SETTINGS_PACKAGE.equals(pkg)) && isOwnChannel(channel));
    }

    private static boolean isOwnChannel(String channel) {
        return (CHANNEL_ALERTS.equals(channel) || CHANNEL_USAGE.equals(channel));
    }

    // The notification of a record of system server, of which the field is not public on any version, nor the getter
    // Android 11 and later have; it is read from the class which declares it, also for a subclass a vendor made
    private static StatusBarNotification getSbn(Object record) throws ReflectiveOperationException {
        for (Class<?> cls = record.getClass(); cls != null; cls = cls.getSuperclass())
            try {
                return (StatusBarNotification) getField(cls, record, "sbn");
            } catch (NoSuchFieldException ignored) {
            }
        throw new NoSuchFieldException("sbn");
    }

    // A field of an object of system server, declared by the class, of which a vendor may make a subclass
    private static Object getField(Class<?> cls, Object obj, String name) throws ReflectiveOperationException {
        Field field = cls.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(obj);
    }

    // NotificationChannel.getId by reflection, since the tests cannot stand in for the final class
    private static String getId(Object channel) throws ReflectiveOperationException {
        return (String) channel.getClass().getMethod("getId").invoke(channel);
    }

    // ManagedServiceInfo.isSystem: set for the listeners which the system registers itself, like the status bar
    private static boolean isSystem(Object listener) throws ReflectiveOperationException {
        Field field = systemField;
        if (field == null) {
            field = listener.getClass().getField("isSystem");
            systemField = field;
        }
        return field.getBoolean(listener);
    }

    // Doppel was removed for all users: after a restart no hook hides its channels anymore, which Android deletes with their
    // notifications of the owner
    static void deleteChannels(Context context) throws Throwable {
        NotificationManager nm = getSettingsContext(context).getSystemService(NotificationManager.class);
        channels = null;
        nm.deleteNotificationChannel(CHANNEL_ALERTS);
        nm.deleteNotificationChannel(CHANNEL_USAGE);
        Log.i(TAG, "Deleted channels");
    }

    // An app was removed: its usage, error and new app notifications, which are notifications of system server
    static void cancelApp(Context context, int userid, int uid, String packageName) throws Throwable {
        context = getSettingsContext(context);
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        // public void cancelAsUser(String tag, int id, UserHandle user)
        Method mCancelAsUser = nm.getClass().getDeclaredMethod(
                "cancelAsUser", String.class, int.class, UserHandle.class);

        // The active notifications of system server of the user of the context, all tags of custom groups too
        Set<String> tags = new HashSet<>();
        for (StatusBarNotification sbn : nm.getActiveNotifications()) {
            String tag = sbn.getTag();
            if (sbn.getId() == uid && isOf(tag, packageName))
                tags.add(tag);
        }

        for (String tag : tags)
            mCancelAsUser.invoke(nm, tag, uid, Util.getUserHandle(userid));
        Log.i(TAG, "Cancelled " + tags.size() + " tags of " + packageName + ":" + uid + " as " + userid);
    }

    // All notifications and channels of Doppel are in the package of the settings provider, which hosts the service and has
    // no notifications of its own in normal use, so Android does not group them with those of the framework, of which
    // a listener would then see a group without them, and they are cancelled in one package; the receiver of new and
    // removed apps has a context of the framework for the user, of which a package context keeps the user. Both keep the
    // op package of the framework, which a package context takes from the context it is made from, so Android takes the
    // posts for every user as of the calling uid 1000 of system server, under which the channels are, and the receiver
    // may cancel the posts of the service
    static Context getSettingsContext(Context context) throws PackageManager.NameNotFoundException {
        if (XCore.SETTINGS_PACKAGE.equals(context.getPackageName()))
            return context;
        return context.createPackageContext(XCore.SETTINGS_PACKAGE, 0);
    }

    // Resources of the module, not of system server, in the language the user of the context chose for the app, else in the
    // one of the device. They are changed in place, since new ones would need the file of the version which runs, which an
    // update can remove, see loadResources; their assets are shared, so only under the lock, see getText
    // shortcut: before Android 13 only the app knows its language, see AppLocalesMetadataHolderService in the manifest, so
    // the one of the device is used there; upgrade to a setting the app writes if it is missed
    // Since Android 13 the system loads the languages of the apps when the user unlocks the device, so a notification from
    // before that, like the one of notifyData, has the language of the device too
    @SuppressLint("AppBundleLocaleChanges") // Doppel is installed as an APK, which has all languages
    @SuppressWarnings("deprecation")
    private static Resources getResources(Context context) throws PackageManager.NameNotFoundException {
        Resources loaded = resources;
        if (loaded == null)
            loaded = context.getPackageManager().getResourcesForApplication(BuildConfig.APPLICATION_ID);
        LocaleList locales = LocaleList.getEmptyLocaleList();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            try {
                locales = context.getSystemService(LocaleManager.class).getApplicationLocales(BuildConfig.APPLICATION_ID);
            } catch (IllegalArgumentException ex) {
                // Like for a user who removed Doppel, whose apps others still restrict: not known for the user
                Log.w(TAG, "Language of the device: " + ex);
            }
        if (locales.isEmpty())
            locales = Resources.getSystem().getConfiguration().getLocales();
        Configuration config = new Configuration(loaded.getConfiguration());
        if (!locales.equals(config.getLocales())) {
            config.setLocales(locales);
            loaded.updateConfiguration(config, loaded.getDisplayMetrics());
        }
        return loaded;
    }

    // A text of the module in the language of the user of the context: users with other languages can get notifications at the
    // same time, and the language is set on the resources which all share
    private static final Object textLock = new Object();

    private static <T> T getText(Context context, Function<Resources, T> text) throws PackageManager.NameNotFoundException {
        synchronized (textLock) {
            return text.apply(getResources(context));
        }
    }

    private static CharSequence getLabel(Context context, String packageName) throws PackageManager.NameNotFoundException {
        PackageManager pm = context.getPackageManager();
        return pm.getApplicationLabel(Util.getApplicationInfo(pm, packageName, 0));
    }

    private static Notification.Builder getBuilder(Context context, boolean high) {
        Notification.Builder builder = new Notification.Builder(context, high ? CHANNEL_ALERTS : CHANNEL_USAGE);
        builder.setCategory(Notification.CATEGORY_STATUS);
        builder.setVisibility(Notification.VISIBILITY_SECRET);
        builder.setAutoCancel(true);
        // The service posts as system server, which would show as Settings Storage; system server may name the app
        // (Notification.EXTRA_SUBSTITUTE_APP_NAME, a system API)
        Bundle extras = new Bundle();
        extras.putString("android.substName", APP_NAME);
        builder.addExtras(extras);
        return builder;
    }

    // Opens the restrictions of the app, on top of the screens open in the task of Doppel, like an editor with changes
    // which are not saved: the main screen under it only brings the task to the front, being the root of the task, and
    // gives Back and Up a place to go when Doppel was not running.
    // System server may start the screen, which is not exported. One pending intent per app: Android tells them apart by
    // the request code, here the uid, which no other app of the user has, and by the data of the intent, here the package,
    // not by its extras, since apps can share a uid, where a code of a hash of both could be the one of another app.
    private static PendingIntent getAppIntent(Context context, int uid, String packageName) {
        Intent main = new Intent()
                .setClassName(BuildConfig.APPLICATION_ID, ActivityMain.class.getName());
        Intent app = new Intent()
                .setClassName(BuildConfig.APPLICATION_ID, ActivityApp.class.getName())
                .setData(Uri.fromParts("package", packageName, null))
                .putExtra(ActivityApp.EXTRA_PACKAGE, packageName)
                .putExtra(ActivityApp.EXTRA_UID, uid);
        // The first intent starts the task (NEW_TASK is added to it), the others go on top of it
        return PendingIntent.getActivities(context, uid, new Intent[]{main, app},
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static void notifyAsUser(Context context, String tag, int id, Notification notification, int userid) throws Throwable {
        NotificationManager nm = context.getSystemService(NotificationManager.class);

        // The languages and the names of the channels in them, together, see getText
        Object[] names = getText(context, r -> new Object[]{
                r.getConfiguration().getLocales(), r.getString(R.string.channel_alerts), r.getString(R.string.channel_usage)});
        LocaleList locales = (LocaleList) names[0];
        if (!locales.equals(channels)) {
            NotificationChannel alerts = new NotificationChannel(CHANNEL_ALERTS,
                    (String) names[1], NotificationManager.IMPORTANCE_HIGH);
            alerts.setSound(null, Notification.AUDIO_ATTRIBUTES_DEFAULT);
            nm.createNotificationChannel(alerts);

            NotificationChannel usage = new NotificationChannel(CHANNEL_USAGE,
                    (String) names[2], NotificationManager.IMPORTANCE_DEFAULT);
            usage.setSound(null, Notification.AUDIO_ATTRIBUTES_DEFAULT);
            nm.createNotificationChannel(usage);
            channels = locales;
        }

        // public void notifyAsUser(String tag, int id, Notification notification, UserHandle user)
        Method mNotifyAsUser = notifyMethod;
        if (mNotifyAsUser == null) {
            mNotifyAsUser = nm.getClass().getDeclaredMethod(
                    "notifyAsUser", String.class, int.class, Notification.class, UserHandle.class);
            notifyMethod = mNotifyAsUser;
        }
        mNotifyAsUser.invoke(nm, tag, id, notification, Util.getUserHandle(userid));
        Log.i(TAG, "Notified " + tag + ":" + id + " as " + userid);
    }
}
