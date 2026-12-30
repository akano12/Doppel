<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/hero-dark.svg">
    <img src="docs/images/hero-light.svg" width="100%" alt="Doppel: apps ask, your double answers. An app asks for the IMEI and gets none, like on a device without a modem, and another asks for the Android ID and gets a fake one instead of the real one">
  </picture>
</p>

<p align="center">
  <a href="https://github.com/akano12/Doppel/releases"><img src="https://img.shields.io/github/v/release/akano12/Doppel?label=release" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-9%2B-3DDC84" alt="Android 9 and later">
  <img src="https://img.shields.io/badge/Xposed-LSPosed%20%7C%20Vector-6E6E73" alt="Xposed module for LSPosed or Vector">
  <a href="#license"><img src="https://img.shields.io/badge/license-GPLv3-blue" alt="License GPL version 3"></a>
  <a href="https://xdaforums.com/t/module-6-0-lsposed-doppel-fake-data-for-apps-maintained-continuation-of-xprivacylua.4806280/"><img src="https://img.shields.io/badge/XDA-Thread-EA7100?logo=xdadevelopers&logoColor=white" alt="XDA Forums thread"></a>
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#installation">Install</a> ·
  <a href="#restrictions">Restrictions</a> ·
  <a href="FAQ.md">FAQ</a> ·
  <a href="#building">Building</a>
</p>

**Revoking a permission often makes an app crash. Doppel lets the app keep it and feeds it fake data instead**,
so the app keeps working and learns nothing true about you.

A doppelgänger is a person's ghostly twin: it looks like you, answers like you, and isn't you.
When an app asks for your location, contacts or device ID, your double answers in your place.

> [!NOTE]
> Doppel continues [XPrivacyLua](https://github.com/M66B/XPrivacyLua) by Marcel Bokhorst (M66B), which is not maintained anymore,
> with a new interface, updates for current Android versions and new restrictions, under the same license, the [GPL version 3](#license).

How it works
------------

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/how-it-works-dark.svg">
  <img src="docs/images/how-it-works-light.svg" width="100%" alt="An app asks Android for your IMEI, Doppel catches the call inside the app, and the app gets no IMEI, like on a device without a modem, and carries on">
</picture>

Your real data never reaches the app. Each hook that restricted an app shows up under *Activity*, with the time of its last restriction and, for most hooks, the real and the fake value.

What an app sees
----------------

<picture>
  <img src="docs/images/demo-light.gif" width="190" align="left" alt="Adding CPU Info to the framework scope from its screen in Doppel, approving the request, restricting all groups and opening its fake values">
</picture>
<img src="docs/images/spacer.svg" width="300" height="12" align="right" alt="">

| The app asks for             | Without Doppel     | With Doppel              |
|------------------------------|--------------------|--------------------------|
| Android ID                   | the real one       | a fake which stays       |
| IMEI                         | the real one       | none                     |
| Serial number                | the real one       | unknown                  |
| Location                     | where you are      | a place you choose       |
| Contacts, calendar, call log | all of them        | hidden                   |
| Other apps                   | all of them        | hidden                   |
| Battery                      | 84%, charging      | 80%, no charging details |
| Clipboard                    | what you copied    | nothing copied           |
| `getprop`, `pm`, `cat`       | the real values    | refused                  |

In the demo, CPU Info joins Doppel's scope from its screen in Doppel: approve the request of the framework, and *Restrict all* applies every group. The app then gets the fake values.

<br clear="left">

Features
--------

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/features-dark.svg">
  <img src="docs/images/features-light.svg" width="100%" alt="Restrict any app: user and system apps, by group or by single hook, and new apps as soon as they are installed. Fake values: an Android ID of each developer which stays the same, or one new each boot if you choose so, no IMEI unless you set one, and the location and time zone you choose. Activity: the hooks which restricted each app, with the real and the fake value. Your own hooks: edit, import and export hook definitions, or write your own in Lua. Downloads: extra definitions that come with Doppel, like more analytics SDKs and a domain firewall. Settings: backup and restore, themes, accent colors and app icons; multi-user, free and open source.">
</picture>

Screenshots
-----------

<table>
  <tr><td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="140" alt="Apps, with the recently installed and the recently restricted ones first"><br><sub>App list</sub></td><td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="140" alt="The screen of an app"><br><sub>Per-app restrictions</sub></td><td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="140" alt="Fake values"><br><sub>Fake values</sub></td><td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="140" alt="Activity"><br><sub>Restriction activity</sub></td><td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="140" alt="Hooks"><br><sub>Hooks</sub></td></tr>
  <tr><td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" width="140" alt="Downloads"><br><sub>Downloads</sub></td><td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7.png" width="140" alt="Settings"><br><sub>Settings</sub></td><td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8.png" width="140" alt="Choosing the groups to add to or remove from all the apps shown"><br><sub>Groups for several apps</sub></td><td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/9.png" width="140" alt="The activity of an app, with an opened entry which tells the real and the fake value and the hook"><br><sub>Activity of an app</sub></td><td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" width="140" alt="The script of a hook in the hook editor"><br><sub>Hook editor</sub></td></tr>
</table>

Installation
------------

Doppel needs Android 9 or later and a rooted device with LSPosed or Vector, with the
[modern libxposed API](https://github.com/libxposed/api) 101 or later: LSPosed 2.0.1 or Vector 2.1, or later.

1. Root the device, like with [Magisk](https://topjohnwu.github.io/Magisk/install.html)
2. Install and activate LSPosed or Vector, with the modern libxposed API
3. Install Doppel from the [releases](https://github.com/akano12/Doppel/releases) and enable it in the framework,
   with *System Framework* in its scope
4. Reboot
5. In Doppel, tap an app, turn on *In framework scope*, approve the request of the framework, and restrict all or some groups

> [!IMPORTANT]
> The scope needs *System Framework*, which hosts the Doppel service, and each app you want to restrict.
> Add only apps you restrict: the framework is loaded into every app in the scope.
>
> When you turn on *In framework scope* for an app, Doppel sends a scope request, which the framework shows as a notification: tap *Approve*.
> If it is gone from the screen, approve it in the notification shade. Until then nothing is applied to the app.

> [!CAUTION]
> If you tap *Never Ask* on a scope request, the framework refuses every later request of Doppel, for any app (*Could not change the scope*).
>
> * **LSPosed:** long press Doppel under *Modules* in the manager and tap *Reset scope request setting*.
> * **Vector 2.2:** there is no reset. Open Doppel under *Modules* in the manager, tick the apps you want to restrict and tap *Apply*.
>
> On Android 9, Vector 2.2 does not connect to Doppel, so *In framework scope* is not shown: add the apps in the manager too.

### Work profiles and other users

Doppel supports work profiles and other users: each has its own restricted apps, fake values and settings, and apps
cannot read those of another one. For a profile or user:

1. Install Doppel in it too, like from an app store in the profile, or with
   `adb shell pm install-existing --user <id> sk.akano12.doppel`
2. In the framework, enable Doppel for that user and add its apps to the scope; *System Framework* of the owner is enough
3. Open Doppel in the profile or user (the one with the briefcase for a work profile) to restrict its apps

Hook definitions are shared by all users, so only the main user can add, change or remove them, also from *Downloads*.

With *Use tracking*, restricted apps are not told about the other users and profiles of the device.

> [!WARNING]
> Uninstall XPrivacyLua first: both use the same service and data.
> A build signed with another key than the official release cannot update it; uninstall the official release first.
> Uninstalling Doppel deletes its restrictions, settings and custom hooks: back them up before in *Settings* > *Backup and restore*.

Restrictions
------------

A restriction hides data (an empty list) or fakes it (an empty or fake value). What you can choose yourself is in *Fake values*.
The details are in [hooks.json](app/src/main/assets/hooks.json).

<details>
<summary><b>Who you are</b> · 5 groups</summary>

* **Read account name**: a fake name, also in contacts and calendars
* **Read biometric sensors**: no fingerprint sensor, face or iris unlock
* **Read identifiers**: a fake Android ID and DRM id which stay the same, no serial number unless you set one; also hides
  or fakes the advertising and app set ID, the ids of device makers (OAID), MAC addresses, the ids of storage and USB
  devices and the install referrer of the Play Store
* **Read telephony data**: no IMEI or MEID unless you set one, no SIM serial or subscriber id, a fake phone number;
  up to Android 12 no SIMs are listed
* **Use tracking**: an unknown device model and build, the operator you choose or the test network, and nothing that names
  the maker in the hardware files, codecs, GPU, camera or fonts; also a fake device name, kernel, processor and
  WebView user agent, no key attestation, user-installed certificates or work profiles, and no next alarm. The device
  seems to have no screen lock, so apps which need one refuse to work, and others may show their content on the locked
  screen

</details>

<details>
<summary><b>Where you are</b> · 5 groups</summary>

* **Determine activity**: an unknown activity, no activity transitions or sleep events
* **Get location**: a fake location, no geofence events, satellite data or Wi-Fi positioning, and no location in photos and
  videos. A camera or gallery app restricted with it also saves them without their location
* **Get sensors**: no sensors; the proximity sensor cannot turn the screen off
* **Read languages**: fake languages, en-US unless you choose others. The app keeps the language chosen for it, else it shows
  its texts in a fake one
* **Read time zone**: a fake time zone, UTC unless you choose another

</details>

<details>
<summary><b>Your data</b> · 9 groups</summary>

* **Get calendars**: hide them
* **Get call log**: hide it
* **Get contacts**: hide contacts, optionally except (non) starred ones, and blocked numbers
* **Get messages**: hide SMS, MMS, SIM messages, voicemail and emergency alerts, also incoming ones
* **Read clipboard**: nothing copied, except the app's own copies
* **Learn typing**: ask the keyboard not to learn what is typed; keyboards can ignore it
* **Read notifications**: hide the notifications and media sessions of other apps
* **Detect screen sharing**: no screenshot callbacks (Android 14+), never in a screen recording (Android 15+), and no
  screens the device is cast or mirrored to
* **Read sync data**: hide it

</details>

<details>
<summary><b>Your device and apps</b> · 8 groups</summary>

* **Get applications**: hide other apps, except those in *Visible apps*, with their widgets, accounts, keyboards,
  accessibility services, usage statistics and package changes. Hidden apps cannot be reached either. System apps stay
  visible in some places, see [Limits](#limits)
* **Read battery**: the level in steps of 10 percent, at least 15, a typical charge time and battery saver off
* **Read debugging state**: developer options and debugging off, a release build, and no files of su, Magisk or Xposed
* **Read device features**: only the features in *Shown device features* and those every device has; without its feature there
  is no Bluetooth or NFC adapter, for example. No external keyboards and game controllers
* **Read device settings**: the values of a new device, and no ringtone, notification or alarm sound
* **Read memory and storage**: common sizes, with the free memory and space rounded down
* **Read network data**: hide cells, Wi-Fi networks, Bluetooth devices, local network discovery and the addresses of the
  device; a fake Wi-Fi name up to Android 11, none from Android 12
* **Read VPN state**: no VPN. A restricted VPN app cannot start its tunnel: the traffic goes out without it, or with
  lockdown the device is offline

</details>

<details>
<summary><b>Recording</b> · 3 groups</summary>

* **Record audio**: silence instead of the microphone, no speech recognition, no sound recorders of other apps
* **Record video**: no video recording and no screen capture, like after declining it
* **Use camera**: no camera and no torch

A `MediaRecorder` fails at its start or stop, like without a camera or without any data. An app which does not expect that can crash.

</details>

<details>
<summary><b>Actions and analytics</b> · 3 groups</summary>

* **Run commands**: system programs and shells, like `su`, `getprop`, `pm` or `sh`, fail like programs the app may not run
  (error=13, Permission denied). Programs in the app's own native library folder still run. The groups whose values
  commands could read refuse them too: *Get applications*, *Get sensors*, *Read biometric sensors*, *Read debugging
  state*, *Read device features*, *Read identifiers*, *Read languages*, *Read memory and storage*, *Read network data*,
  *Read telephony data*, *Read time zone*, *Read VPN state* and *Use tracking*
* **Send messages**: prevent sending SMS, MMS and data messages
* **Use analytics**: turn off or refuse consent for analytics, crash reporting and ad SDKs, like Firebase, Google Analytics,
  Adjust, AppsFlyer, Amplitude, Mixpanel, Segment, Branch, Sentry, Bugsnag, Unity Ads and AppLovin; also the consent
  strings of IAB and the topics of Android's ad services. Apps get no push messages through OneSignal

</details>

### Limits

<details>
<summary>What Doppel cannot do</summary>

**What the hooks do not reach**

* Native code: audio recorded with OpenSL ES or AAudio, like WhatsApp does, the NDK camera, files read natively, and the
  real system properties, languages, processors, GPU and sensors. Native code can also start programs itself.
* Services in isolated processes, the app zygote and an app's own `AppComponentFactory`, which run without or before the
  hooks and see the real `Build` values.
* Apps which call a service of Android with `IBinder.transact`, or get around the rules on hidden APIs.
* Apps with root access.
* Libraries inside an app which [obfuscated](https://developer.android.com/studio/build/shrink-code.html) their names, like
  for *Use analytics*, the location of photos and the activity of Play services.
* Web pages can still see the real time zone, and the GPU and processors in workers or in apps without androidx.webkit.
* Discovery of local devices with the app's own sockets, like mDNS or SSDP.
* Apps which share a process get only the hooks of the app it was started for.

**What stays visible**

* *Get applications*: system apps, in lookups of single apps and lists of components, because Android's own code in the app
  needs them; an app which calls the restricted one; the paths of installed apps; and the apps named in data you let the
  app read, like contacts, calendars, messages and calls.
* *Use tracking*: the notch and the rounded corners of the screen, the numbers in the carrier configuration, the emergency
  numbers, which tell the country, and the names of libraries in crash traces, which can name the maker.
* *Use camera*: an app can still open your camera app and gets the photo you take there.
* *Read telephony data*: the phone type, number of modems and state of the SIM. A phone with a modem but no IMEI is unusual,
  so set an IMEI if an app minds.
* *Read network data* and *Use tracking*: some real values in the raw form (parcel) of network, cell and call objects, like
  the Wi-Fi name on Android 9 to 11. Up to Android 13, apps with the Bluetooth permission get the address of a device
  as the id of its media route.
* *Read languages*: the installed voices for reading text aloud and the language the spell checker accepts.
* The boot time, by which apps can link each other until the device restarts, the id of an SD card or USB drive in the
  paths of its files, and the number of changes of the media database.
* On userdebug ROMs like LineageOS, calls, signal and the use of GPS in system properties, unless *Read debugging state* is
  restricted.
* An app which may change contacts, calls or messages can tell by a change whether an entry exists.

**What can surprise you**

* With *Get applications*, a hidden screen reader or password manager may not work in the app, also when it fills through
  autofill's compatibility mode, and the app can still notice that accessibility is on.
* Some SDKs store the opt-out of *Use analytics*: collection stays off after you remove the restriction, until the app turns
  it on again or its data is cleared.
* Keys an app made before it was restricted in *Use tracking* keep their attestation.
* Restricted apps can detect Doppel, see [the FAQ](FAQ.md#user-content-faq21).

</details>

Help
----

* Questions: see the [FAQ](FAQ.md), or ask in the [XDA thread](https://xdaforums.com/t/module-6-0-lsposed-doppel-fake-data-for-apps-maintained-continuation-of-xprivacylua.4806280/)
* Problems with Doppel: open an [issue](https://github.com/akano12/Doppel/issues)
* Problems with LSPosed or Vector itself: ask where the framework is supported

Doppel with Island and similar apps is not supported.

Contributing
------------

Pull requests are welcome for the documentation.
For code, please open an [issue](https://github.com/akano12/Doppel/issues) first.
Definitions to share go into Downloads, see [here](docs/DEFINE.md#sharing).
By contributing you agree to the license below.

Building
--------

<details>
<summary>Build from source</summary>

With [Android Studio](https://developer.android.com/studio), or from the command line with JDK 17 or later and the Android SDK (platform 37.1); the screens are in Kotlin with Jetpack Compose, which Gradle downloads, like the NDK and CMake for the native library once the licenses of the SDK are accepted, so nothing else needs to be installed:

```
./gradlew assembleDebug        # debug build
./gradlew assembleRelease      # release build, signed when keystore.properties exists
./gradlew testDebugUnitTest    # the hook definitions, the scripts, the service and the backup, on the JVM;
                               # the WebView page script needs node
./gradlew assembleDebugAndroidTest  # the tests on a device: database upgrades, service writes and fake files;
                               # assignments and a restore need Doppel active, else they are skipped
adb install -r -t app/build/outputs/apk/androidTest/debug/*.apk    # with the debug build installed, then:
adb shell am instrument -w sk.akano12.doppel.test/androidx.test.runner.AndroidJUnitRunner
scripts/check-service.sh       # on a rooted device or emulator with Doppel: whom the service answers
```

How the code fits together (package `eu.faircode.xlua`, kept from XPrivacyLua):

* **Entry point:** `XLuaModule` (*META-INF/xposed/java_init.list*) hands over to `XCore`, the hook engine, through `ModernBackend`.
  `hook.Interceptor` is outside the package, since apps can see it in stack traces: its name must not tell of Doppel.
* **Service:** runs in system server, where `XCore.hookSettings` hooks the settings provider. `XProvider` answers, with its
  database (`XDatabase`) in */data/system_de/0/xlua*, and only system server, Doppel and restricted apps for their own data.
* **In each app in the scope:** `XCore` asks the service for the hooks assigned to the app and installs them before the app's own
  code runs. `BatchLibrary` (*app/src/main/cpp*) hooks all their methods at once, since one by one takes up to seconds for an app
  with many; LSPosed or Vector hooks those it cannot, and all of them where the library does not work.
* **A hook:** a definition in [hooks.json](app/src/main/assets/hooks.json) with a Lua script of *app/src/main/assets*, run by the LuaJ
  copy in *org.luaj*, see [DEFINE.md](docs/DEFINE.md). The definitions of Downloads are in *repo*.
* **Screens:** `Activity*` and `Fragment*`, in Kotlin with Jetpack Compose and the look of `DoppelTheme`.
* **Tests:** run the scripts with Lua stand-ins (`Scripts`) and check every definition against the SDK (`HookDefinitionsTest`). A new or
  changed hook needs one.

</details>

Attribution
-----------

<details>
<summary>Doppel uses</summary>

* [LuaJ](https://sourceforge.net/projects/luaj/). Copyright 2007-2013 LuaJ. All rights reserved. See [license](https://luaj.sourceforge.net/license.txt).
* [AndroidX](https://developer.android.com/jetpack/androidx). Copyright (C) 2011 The Android Open Source Project. See [license](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/LICENSE.txt).
* [Material Components for Android](https://github.com/material-components/material-components-android). Copyright Google LLC. See [license](https://www.apache.org/licenses/LICENSE-2.0) (Apache License 2.0).
* [Kotlin](https://github.com/JetBrains/kotlin), [coroutines](https://github.com/Kotlin/kotlinx.coroutines) and [serialization](https://github.com/Kotlin/kotlinx.serialization). Copyright JetBrains s.r.o. and contributors. See [license](https://www.apache.org/licenses/LICENSE-2.0) (Apache License 2.0).
* [LSPlant](https://github.com/LSPosed/LSPlant) and [DexBuilder](https://github.com/LSPosed/DexBuilder), changed to hook many methods at once, see [app/src/main/cpp](app/src/main/cpp/README.md). Copyright LSPosed. See [license](https://github.com/LSPosed/LSPlant/blob/master/LICENSE) (LGPL-3.0).
* [xDL](https://github.com/hexhacking/xDL). Copyright (c) 2020-2025 HexHacking Team. See [license](https://github.com/hexhacking/xDL/blob/master/LICENSE) (MIT License).
* [parallel-hashmap](https://github.com/greg7mdp/parallel-hashmap). Copyright (c) 2019-2025 Gregory Popovitch. See [license](https://www.apache.org/licenses/LICENSE-2.0) (Apache License 2.0).
* [libxposed service](https://github.com/libxposed/service). See [license](https://github.com/libxposed/service/blob/master/LICENSE) (Apache License 2.0).
* [IBM Plex](https://github.com/IBM/plex) fonts, also in the images of this page. Copyright © 2017 IBM Corp. with Reserved Font Name "Plex". See [license](LICENSE-FONTS.txt) (SIL Open Font License 1.1).
* [Material Symbols](https://github.com/google/material-design-icons) icons, also in the images of this page. Copyright Google LLC. See [license](https://www.apache.org/licenses/LICENSE-2.0) (Apache License 2.0).
* The mobile operators of *Mobile operator*: the [MCC-MNC database](https://mcc-mnc.com/) of interactive digital media GmbH, and the carrier ids and names of the [carrier database](https://android.googlesource.com/platform/packages/providers/TelephonyProvider/+/main/assets/) of Android. Copyright (C) The Android Open Source Project. See [license](https://www.apache.org/licenses/LICENSE-2.0) (Apache License 2.0).

</details>

License
-------

Copyright (c) 2017-2022 Marcel Bokhorst. All rights reserved.<br>
Copyright (c) 2026 akano12. All rights reserved.

Doppel is free software under the [GNU General Public License version 3](LICENSE) or (at your option) any later version,
without any warranty.

*Android and Google Play are trademarks of Google LLC.*
