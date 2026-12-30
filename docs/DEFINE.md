Defining hooks
==============

Introduction
------------

Doppel allows you to define Xposed hooks without developing an Xposed module.

Defined hooks can be added and updated at run time,
with the big advantage that no reboot is required to test a new or changed hook
(except for persistent system apps, which Doppel marks *Persistent*).
To apply an updated definition an app just needs to be stopped (force closed) and started again.
An easy way to do this is with *Stop* or *Stop automatically* on the screen of the app in Doppel.

Doppel allows you to select which apps a definition should be applied to.

Definition
----------

Hook definitions describe where to hook and what to do when the hook executes.

The *where to hook* is described as:

* Which [class](https://developer.android.com/reference/java/lang/Class.html)
* Which [method](https://developer.android.com/reference/java/lang/reflect/Method.html)

In the well documented [Android API](https://developer.android.com/reference/packages.html) you can find class and method names.
Methods which are not documented are in the [source code of Android](https://cs.android.com/).

The *what to do* is described in the form of a [Lua](https://www.lua.org/pil/contents.html) script.

An exported definition in [JSON](https://en.wikipedia.org/wiki/JSON) format looks like this:

```JSON
{
  "collection": "Privacy",
  "group": "Read.Telephony",
  "name": "TelephonyManager.getDeviceId",
  "author": "M66B",
  "version": 1,
  "description": "Let the telephony manager return NULL as device ID",
  "className": "android.telephony.TelephonyManager",
  "methodName": "getDeviceId",
  "parameterTypes": [],
  "returnType": "java.lang.String",
  "minSdk": 28,
  "maxSdk": 999,
  "enabled": true,
  "optional": false,
  "usage": true,
  "notify": false,
  "settings": [
    "setting_name1",
    "setting_name2"
  ],
  "luaScript": "function after(hook, param)\n    local result = param:getResult()\n    if result == nil then\n        return false\n    end\n\n    param:setResult(nil)\n    return true\nend\n"
}
```

<br>

Note that you can conveniently edit hook definitions in Doppel (*Hooks* tab), so there is no need to edit JSON files.
Definitions can be imported from and exported to JSON files there too.
A script can call any Java code with the rights of the app it runs in, and of the system for *Android* (system server),
so import definitions from people you trust only. An import and a restore name the definitions of the file first.

<br>

* Required are *collection*, *group*, *name*, *author*, *className*, *parameterTypes*, *minSdk* and *luaScript*; the others are optional
* The *collection* and *name* attributes are used to uniquely identify a hook; the name of a collection cannot have a comma
* For convenience Doppel applies hooks by *group*; a group of Doppel, like *Read.Telephony*, is shown by its title,
  like *Read telephony data*, another group by its name
* The *version* is a number which *Downloads* uses to offer updates of an installed definition
* The *description* is optional and is shown in the hook editor and in *Downloads*
* The attributes *minSdk* and *maxSdk* determine for which [Android versions](https://source.android.com/docs/setup/reference/build-numbers) (API level) the hook should be used (*maxSdk* is optional, default 999: all later versions)
* The optional attributes *minApk* and *maxApk* limit the hook to a range of version codes of the app
* The optional attribute *excludePackages* is a comma separated list of [regular expressions](https://developer.android.com/reference/java/util/regex/Pattern) of package names the hook should not be applied to, like `com\.google\..*`; an expression has to match the whole name and cannot have a comma
* Setting *enabled* to *false* will switch the hook off (default *true*)
* Setting *optional* to *true* will suppress error messages about the class or method not being found (default *false*)
* The optional attribute *deoptimize* lists methods which call the hooked method, as class and method name,
  like `android.os.StatFs.<init>` for the constructors of *StatFs*. The boot image of Android can have small methods compiled
  into the methods which call them, and those calls then skip the hook. Doppel runs the methods of these names
  (all of them, whatever their parameters) in the interpreter, so that they call the hooked method through the hook.
  A method which the device does not have is skipped. These methods run slower, so name only callers that a test on a device
  showed to skip the hook. The hook editor keeps the attribute but does not show it
* The attribute *builtin* tells a definition of the app from a custom or downloaded one; the app sets it, exported definitions leave it out
* Setting *usage* to *false* means that executing the hook will not be reported (default *true*)
* Setting *notify* to *true* will result in showing notifications when the hook is applied (default *false*),
  at most every 5 seconds for each group; it needs *usage*
* Settings (custom values) can be set with *Fake values* in the settings (for all apps) or on the screen of an app (for that app),
  and read using *param:getSetting('setting_name1')*; an app setting takes precedence over the setting for all apps.
  List the names of the settings a script reads in *settings*, so that *Fake values* offers a field for each of them

*Collections* in *Settings* selects which *collection*s of hooks Doppel should use.

Parameter and return types are Java class names, like *java.lang.String*, *android.net.Uri* or *int*,
nested classes with a $ sign, like *android.content.pm.PackageManager$NameNotFoundException*,
and arrays with [] after the type, like *int[]* or *java.lang.String[]*.
The *returnType* has to be the return type of the method, or a subclass of it (the type of the field for a field).
Leave *returnType* out to skip this check, like for a method of a library in the app whose result the script does not use:
R8 can make such a method return void when the app does not use the result. An *optional* hook whose method has another return type is skipped like a missing method, without an error; *Check* in the hook editor tells.

The Lua script from the above definition without the JSON escapes looks like this:

```Lua
function after(hook, param)
    local result = param:getResult()
    if result == nil then
        return false
    end

    param:setResult(nil)
    return true
end
```

There should be a *before* and/or an *after* function, which will be executed before/after the hooked method is/has been executed.
These functions always have exactly two parameters, in the example named *hook* and *param*.
The *hook* parameter can be used to get meta information about the hook.
The *param* parameter can be used to get or set the current arguments and the current result.
The current arguments are typically modified *before* the hooked method is executed.
The result can be set *before* the hooked method is executed,
which will result in the actual method not executing (thus replacing the method),
or can be set *after* the hooked method has been executed.

The functions of *hook* ([all](../app/src/main/java/eu/faircode/xlua/XHook.java)):

* *getName()*, *getGroup()*, *getCollection()*, *getId()* (*collection.name*), *getVersion()* and *getSettings()* of the definition
* *getClassName()*: the name of the hooked class
* *getMethodName()*: the name of the hooked method, on which a script shared by several definitions can branch
* *getParameterTypes()*: the parameter types of the definition as an array of class names
* *getReturnType()*: the return type as a class name, like to fake a value of the right type

The functions of *param* ([all](../app/src/main/java/eu/faircode/xlua/XParam.java)):

* *getThis()*: the current object instance or *nil* if the method is static, and for a field
* *getArgument(index)* and *setArgument(index, value)*: the arguments, zero based; a field has none
* *getResult()* and *setResult(value)*: the result, available after the hooked method has been executed;
  setting it *before* skips the method, but not the *after* function; a throwable is thrown instead of returned.
  A result or argument of a type the method does not have is an error. A whole number becomes the type of number the method has,
  or, where it takes or returns any object, the type of the number it replaces
* *getException()*: the exception the hooked method threw, in *after*
* *getSetting(name)*: a setting (fake value) of the app, else of all apps; the *settings* of the definition only tell
  which values *Fake values* shows, see above
* *getApplicationContext()*: the context of the app, see remarks below
* *getPackageName()*, *getUid()* and *isSystem()*: the app and whether it runs with a system uid (below 10000),
  like system server and Settings; preinstalled apps like Google Play services do not
* *findClass(name)* and *isInstance(object, className)*: classes of the app, see remarks below
* *setMessage(throwable, message)*: changes the message of an exception, like to take a name out of it
* *copyFields(className, from, to)*: copies the fields the class declares, also private ones, from one object to another,
  also into an object of a subclass, of which Lua does not see these fields
* *isPackageVisible(packageName)*, *isUidVisible(uid)*, *isVisible(applicationInfo)* and *isInstalledVisible(packageName)*:
  whether another app is visible to the app, see the group *Get applications*
* *isOwnPackage(packageName)*: whether a package is the app itself or one the user lets it see, for lists of whole apps
* *withoutHiddenOwners(cursor)*: the cursor of the media provider with *owner_package_name* null for the apps which
  are not visible, else as it is, *nil* for a cursor without the column
* *getValue(name, scope)* and *putValue(name, value, scope)*: values kept with an object, see remarks below
* *unhooked(function)*: runs a function without the hooks of the app on the thread, for lookups of the script itself
* *plainIntent(intent)*: a copy of an intent of the app for such a lookup, of Android's own class and without extras
  and clip data, so no code of the app runs without the hooks; *nil* for a *content:* uri whose type stays unknown
* *plainQueryArgs(bundle)*: a copy of a query Bundle of the app for such a lookup, with only the strings, string arrays
  and ints of its *android:query-arg-* keys (*null* for other values), so no value of the app is parcelled there
* *opens(path)*, *getFileText()*, *setFileText(text)*, *readFile(path)* and *uuidOf(seed)*: see remarks below
* *getProperties()* and *setPropertyValues(names, values)*: the names and values, one after the other, of a file of
  */dev/\_\_properties\_\_* the hooked method opened, and fake values for them, like *setFileText*; the real values which were replaced
  are returned, *nil* for the others. A property without a value stays without one

The other public functions of *XParam* and *XHook* are for the built-in scripts and can change.

The before/after function **must** return *true* when something was done and **must** return *false* otherwise.
Doppel shows when *true* was returned last.
Optionally the function can return the original and the fake value as text too, like *return true, old, fake*,
which the *Activity* tab shows.

Special cases
-------------

You can hook into a constructor by omitting the method name.

A hook of a system service class, *ContentResolver* or *PackageManager* hooks the class of the actual service object,
which can be a subclass; *hook:getClassName()* still returns the class of the definition.

You can modify the value of a static field, also a private one, by prefixing the method name with a # character;
the *after* function runs once, when the hook is installed, for example:

```JSON
  "methodName": "#SERIAL"
```

Note that *final static* fields (constants) might be optimized 'away' at compile time,
so setting such a field might not work because it doesn't exist at run time anymore.

Another special case is hooking a method of the object in a public static field using the syntax *[field name]:[method name]*, for example:

```JSON
  "methodName": "CREATOR:createFromParcel"
```

Remarks
-------

A common problem when developing an Xposed module is getting [a context](https://developer.android.com/reference/android/content/Context.html).
With Doppel you can simply get the context of the app like this:

```Lua
    local context = param:getApplicationContext()
```

The hooks are installed before the *Application* of the app is made, so this is the base context of the app:
everything like *getPackageManager*, *getSystemService* and *getContentResolver* works,
but *getApplicationContext()* of the context itself can be *nil* while the app starts.

You can write to the Android logcat using the *log* function:

```Lua
    log('hello world')
    log(some_object) -- will call toString()
```

A log line starts with the word *Log* followed by the package name and uid of the app and the id of the hook (*collection.name*)
and ends with the text and its Lua type, so it is always clear which hook and app a line belongs to.
Release builds write them in system server only: an app can read its own log lines, which would tell it that the module is there,
so the processes of apps log nothing, and nothing is made of the value either, whose *toString* would run code of the app.
Debug builds write them everywhere, so do not log real values, like identifiers, in scripts you share.

You can hook a method of an object the script gets hold of, like a listener or the settings of a WebView,
with the *hook* function:

```Lua
    hook(settings, 'setUserAgentString', function(when, param)
        if when == 'before' then
            param:setArgument(0, 'Mozilla/5.0')
        end
    end)
```

This hooks the methods with that name which the class of the object declares or inherits, once per definition,
but not the default methods of an interface, nor those of *java.lang.Object*.
The function is called before and after each execution of them with *when* (*before* or *after*),
a *param* like the one of the *before*/*after* functions, and the arguments given to *hook* after the function, if any.
Like the *before* and *after* functions of the definition it returns *true* when it restricted something, which counts as a use of the hook;
any other value, also nothing, counts as none. An error in it is reported like an error of those functions, and is not passed to the app;
a method which does not exist is only logged. A hook is installed once the framework hooked the method, and another thread which
hooks the same method meanwhile waits for it. The functions of a script which hooks run one at a time in the runtime they were made in,
also with the *before* and *after* function of the hook on that thread; one which waits more than a second for that runs anyway.
Scripts cannot change the libraries (*string*, *table*, *math*, the metatable of strings and the others): that is an error.
*xpcall* and *load* work for the script itself: the handler of *xpcall* is called for errors of its own functions only,
and a chunk which *load* makes gets the globals of the script.
The methods are hooked for the class, so the function runs for every object of it, also when the app calls one itself;
to change only the objects the script was given, keep them with *param:putValue(name, value, object)*
and compare *param:getThis()*, like [telephonymanager_listen](../app/src/main/assets/telephonymanager_listen.lua) does.
Inside a *before*/*after* function whose first parameter is named *hook* the global *hook* is hidden by that parameter,
so name the parameter differently there, like [webview_constructor](../app/src/main/assets/webview_constructor.lua) does.

The first error in the definition, like class or method not found, or a compile time or run time error of/in the Lua script will result in a status bar notification.
Tapping the error notification opens the screen of the app, where the failed group has an error icon which shows the details of the error.

*luajava.bindClass* and *luajava.newInstance* load classes with the context class loader of the current thread,
which can be a class loader that does not know the classes of the app, like classes of Google Play services.
To use such classes, load them with *param:findClass*:

```Lua
    local cls = param:findClass('com.google.android.gms.location.DetectedActivity')
    local detected = luajava.new(cls, 4, 100)
```

A script can define a *filter* function, which returns the values of the first argument of the hooked method the script is for,
or *nil* for all calls. The other calls do not run the script, so a method which is called very often can be hooked,
like opening files, except a value containing `/../`, which always runs it, so the script must check such a value itself.
Only texts, files and paths of java.nio are compared, the last two by their path,
and an *int*, like the code of a binder transaction, by its decimal text only, like *'1598246212'*;
with any other first argument, or none, the script never runs:

```Lua
function filter(hook)
    return { '/proc/meminfo' }
end
```

The function is called once, when the hook is installed, with the *hook* of the definition and the package name of the app,
so *filter* is a reserved name: a script must not use it for a function of its own.
The function *after* is compared by the argument as it is after the method, so a function *before* which replaces a matching
argument by another value keeps *after* from running.

A second value the function returns is the index (zero based) of the argument to compare instead of the first one,
like `return { 'android_id' }, 1` for the name of *Settings.Secure.getStringForUser(resolver, name, user)*;
paths and links are resolved for the first argument only, so another argument matches by its text.

A value ending in \* stands for all values starting with the text before it, like */sys/\** for the files of */sys*,
for a script which tells the paths apart itself;
likewise a value like *\*meminfo\** starting and ending in \* stands for all values containing the text between.
A value starting with *!* is a folder no path in which matches, by its text or by the path its links lead to,
like *'!/data/data/' .. package* for the own files of the app inside a folder of another value.
An absolute path which matches no value by its text matches by the path its links lead to,
like a link the app made itself to */proc/meminfo*, and so does a relative path of a file
(a *java.io.File*, a path of java.nio or a text of the classes of files), from the root, which apps run in;
a call which acts on a link itself, like *lstat*, *readlink*, *mkdir* or *open* with *O_NOFOLLOW* or with *O_CREAT* and *O_EXCL*,
matches by the name in the folder the links before it lead to.

A script which several groups hook the same method with, and which acts the same whatever the group of its hook,
can define a *shared* function, which returns true for such a *hook*. Of its hooks of one method only the first
is installed then, so a call runs the script once instead of once for each restricted group,
like [commands_blocked](../app/src/main/assets/commands_blocked.lua) does; its use is reported for the group of that hook only.
Like *filter* it is called once, when the hook is installed, so *shared* is a reserved name too.

For a hooked method which opens a file and returns its file descriptor, like *libcore.io.BlockGuardOs.open*,
or the number of one, like *sun.nio.fs.UnixNativeDispatcher.open* for java.nio,
*param:getFileText()* reads the file, and *param:setFileText(text)* lets the app read the text instead, from memory;
before Android 11 from a temporary file in the cache folder of the app, which is removed right away, or from a pipe when there is no such folder.
Both are an error when no file was opened, so check that *param:getException()* is *nil* and *param:getResult()* is not first.
A filter value like */proc/meminfo* also matches other forms of the path, like *//proc/meminfo*, *proc/meminfo* or
*/proc/self/root/proc/meminfo*, and a path with a folder *..* always goes to the script. *param:opens(path)* tells whether
the file opened, the first argument, is the file of the path, by any of these forms and also by a link.
*param:readFile(path)* reads a file like the app does, with its hooks,
and *param:uuidOf(seed)* gives a random looking UUID, which is the same for the same seed.

A script is executed once per hook and thread to define its functions, so a script must not assign globals other than
functions; use *local* for other values, else the hook is not installed ("Globals not allowed"). Other hooks with the same
script and other threads do not see these values: share them with *putValue* and *getValue*.

Lua libraries available to scripts: the basic functions (without *dofile* and *loadfile*), *bit32*, *math*, *string*,
*table*, *os* with only *time*, *date*, *clock* and *difftime*, and *luajava* to use Java classes.
There are no *io*, *coroutine* and *package* (*require*) libraries, and *debug* is only there in debug builds.

The language is Lua 5.2, with some differences to watch for:

* Lua has numbers of one kind, with 53 bits. A Java *long* stays exact as long as a script only passes it on or makes a text of it,
  but not after a calculation, and two large ones which are close compare as equal.
* *tostring* and *..* make a text of a number with decimals with about 7 digits, so use *string.format*, like
  `string.format('%.6f', latitude)`.
* The last argument of a Java method with a variable number of arguments (*String...*) has to be a table, like `{ 'a', 'b' }`.
* *nil* for a Java *int*, *boolean* or another primitive type, also in its form as an object, becomes 0 or *false*.
* A pattern with several `-` or `*` can take very long on a long text, while the app waits.

[LuaJ](https://luaj.sourceforge.net/) globals are not thread safe.
If you need global caching, you can use something like this:

```Lua
    local scope = param:getApplicationContext()
    param:putValue(name, value, scope)
    local value = param:getValue(name, scope)
```

The value is kept as long as the scope object is there, or as long as the app runs without a scope (*nil*).
The scope is an object of the app or of Android, not a text or a number, of which Java can make a new object each time.
A value which is the scope object, or refers to it, keeps the object forever: use a mark like *true* or a *WeakReference* then.
So does a function which uses *param*, like one of a proxy, since *param* has the object, the arguments and the result of the call.

On the *Hooks* tab you can edit built-in definitions, which will result in making a copy of the definition.
You could for example enable usage notifications or change returned fake values.
*Restore built-in* in the hook editor deletes the copy.

You can find example definitions in the [repository](../repo), which *Downloads* offers,
and the definitions built into Doppel [here](../app/src/main/assets).

<a name="sharing"></a>
Sharing
-------

With *Downloads* on the *Hooks* tab you can install hook definitions shared by others, which are part of the app (folder *repo*).
Downloads offers definitions about privacy which Doppel does not have built in.
To share a definition, export it in the hook editor and offer it as a pull request,
as *repo/hook_N.json* with an entry with the id N, and the time of the update (seconds since 1970) in *repo/list.json*.
A changed definition needs a higher *version* and a new time of the update, so Downloads offers the update.

If you have questions, you can ask them in an [issue](https://github.com/akano12/Doppel/issues).
