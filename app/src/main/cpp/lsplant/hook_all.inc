// Added by Doppel, included by lsplant.cc.

// The memory of the code which the JIT made in this process, and discards when no method has it as its entry point. The one
// of the zygote (jit-zygote-cache) it keeps. Only Android 10 names it with a slash.
std::vector<std::pair<uintptr_t, uintptr_t>> JitCode() {
    std::vector<std::pair<uintptr_t, uintptr_t>> ranges;
    FILE *maps = fopen("/proc/self/maps", "re");
    if (!maps) return ranges;
    char line[512];
    while (fgets(line, sizeof(line), maps)) {
        uintptr_t start, end;
        char flags[5];
        if ((strstr(line, "/memfd:jit-cache") || strstr(line, "/memfd:/jit-cache") ||
             strstr(line, "dalvik-jit-code-cache")) &&
            sscanf(line, "%" SCNxPTR "-%" SCNxPTR " %4s", &start, &end, flags) == 3 && flags[2] == 'x')
            ranges.emplace_back(start, end);
    }
    fclose(maps);
    return ranges;
}

// The steps of Hook for many methods. Hook makes a dex file and a class loader and
// pauses all threads for each method, which took most of the start of an app with thousands of hooks; here all methods
// share them.
[[maybe_unused]] int HookAll(JNIEnv *env, jobjectArray target_methods, jobjectArray hooker_objects,
                             jobject callback_method, jobject backup_field) {
    using namespace startop::dex;
    // Few per class, as ART goes through all methods of a class to find one
    constexpr size_t kPerClass = 64;

    struct Stub {
        jsize index;
        ArtMethod *target;
        size_t cls;
        std::string method, backup, field, signature;
        ArtMethod *hook = nullptr, *saved = nullptr;
        jobject reflected_backup = nullptr;
        void *entrypoint = nullptr;
    };

    auto callback_class =
        JNI_Cast<jclass>(JNI_CallObjectMethod(env, callback_method, method_get_declaring_class));
    auto callback_class_loader = JNI_CallObjectMethod(env, callback_class, class_get_class_loader);
    auto callback_class_name =
        JNI_Cast<jstring>(JNI_CallObjectMethod(env, callback_class, class_get_name));
    auto callback_name = JNI_Cast<jstring>(JNI_CallObjectMethod(env, callback_method, method_get_name));
    std::string hooker_class = JUTFString(callback_class_name).get();
    std::string callback = JUTFString(callback_name).get();

    // For each method a stub, which gives its arguments to the callback of its hooker, and a backup, which becomes the
    // original method, both static as in Hook
    DexBuilder dex_file;
    const auto hooker_type = TypeDescriptor::FromClassname(hooker_class);
    const auto handle_callback = dex_file.GetOrDeclareMethod(
        hooker_type, callback, Prototype{TypeDescriptor::Object, TypeDescriptor::Object.ToArray()});
    std::vector<ClassBuilder> classes;
    std::vector<size_t> sizes;
    std::vector<std::set<std::string>> names;
    size_t open = 0;  // The first class with room
    // The dex file only points to the code of a method, which its builder owns, so they stay until it is written
    std::list<MethodBuilder> builders;
    std::vector<Stub> stubs;
    const jsize count = env->GetArrayLength(target_methods);
    stubs.reserve(count);

    for (jsize i = 0; i < count; i++) {
        if (env->PushLocalFrame(8) != JNI_OK) return 0;
        jobject target_method = env->GetObjectArrayElement(target_methods, i);
        auto *target = ArtMethod::FromReflectedMethod(env, target_method);
        // Also not a method which the framework hooked for another module: its LSPlant, whose list this one does not have, marks
        // it so. LSPosed can have its jumps in the memory of the JIT (seen from Android 13), so the hook of the other module
        // would be taken for code of the JIT below and lost, and the framework would take this hook away together with its own.
        if (IsHooked(target, true) || target->IsNonCompilable() || target->IsAbstract()) {
            env->PopLocalFrame(nullptr);
            continue;
        }
        Stub stub{.index = i, .target = target};
        const bool is_static = target->IsStatic();
        const std::string shorty{ArtMethod::GetMethodShorty(env, target_method)};
        auto name = static_cast<jstring>(env->CallObjectMethod(target_method, method_get_name));
        const char *chars = env->GetStringUTFChars(name, nullptr);
        // Like Hook names it: the engine finds the frames of the stubs by it
        stub.method = target->IsConstructor() ? "constructor" : chars;
        env->ReleaseStringUTFChars(name, chars);
        env->PopLocalFrame(nullptr);

        auto to_type = [](char c) {
            return c == 'L' ? TypeDescriptor::Object : TypeDescriptor::FromDescriptor(c);
        };
        std::vector<TypeDescriptor> params;
        if (!is_static) params.push_back(TypeDescriptor::Object);
        for (char c : shorty.substr(1)) params.push_back(to_type(c));
        const auto return_type = to_type(shorty[0]);

        // A class cannot have two methods with the same name and signature
        const std::string unique =
            stub.method + "/" + shorty[0] + (is_static ? "" : "L") + shorty.substr(1);
        while (open < classes.size() && sizes[open] >= kPerClass) open++;
        size_t c = open;
        while (c < classes.size() && (sizes[c] >= kPerClass || names[c].contains(unique))) c++;
        if (c == classes.size()) {
            classes.push_back(dex_file.MakeClass(generated_class_name + std::to_string(c)));
            if (!generated_source_name.empty()) classes.back().set_source_file(generated_source_name);
            sizes.push_back(0);
            names.emplace_back();
        }
        names[c].insert(unique);
        stub.cls = c;
        stub.field = "h" + std::to_string(sizes[c]);
        stub.backup = "b" + std::to_string(sizes[c]++) + "$";

        auto *field =
            classes[c].CreateField(stub.field, hooker_type).access_flags(dex::kAccStatic).Encode();
        auto &hook = builders.emplace_back(
            classes[c].CreateMethod(stub.method, Prototype{return_type, params}));
        auto tmp = hook.AllocRegister();
        hook.BuildConst(tmp, static_cast<int>(params.size()));
        auto args = hook.AllocRegister();
        hook.BuildNewArray(args, TypeDescriptor::Object, tmp);
        for (size_t p = 0, r = 0; p < params.size(); ++p, ++r) {
            hook.BuildBoxIfPrimitive(Value::Parameter(r), params[p], Value::Parameter(r));
            hook.BuildConst(tmp, static_cast<int>(p));
            hook.BuildAput(Instruction::Op::kAputObject, args, Value::Parameter(r), tmp);
            if (params[p].is_wide()) ++r;
        }
        hook.AddInstruction(Instruction::GetStaticObjectField(field->decl->orig_index, tmp));
        hook.AddInstruction(Instruction::InvokeVirtualObject(handle_callback.id, tmp, tmp, args));
        if (return_type == TypeDescriptor::Void) {
            hook.BuildReturn();
        } else if (return_type.is_primitive()) {
            auto box = return_type.ToBoxType();
            hook.AddInstruction(
                Instruction::Cast(tmp, Value::Type(dex_file.GetOrAddType(box)->orig_index)));
            hook.BuildUnBoxIfPrimitive(tmp, box, tmp);
            hook.BuildReturn(tmp, false, return_type.is_wide());
        } else {
            hook.AddInstruction(
                Instruction::Cast(tmp, Value::Type(dex_file.GetOrAddType(return_type)->orig_index)));
            hook.BuildReturn(tmp, true);
        }
        auto *encoded = hook.Encode();

        auto &saved = builders.emplace_back(
            classes[c].CreateMethod(stub.backup, Prototype{return_type, params}));
        if (return_type == TypeDescriptor::Void) {
            saved.BuildReturn();
        } else if (return_type.is_wide()) {
            LiveRegister zero = saved.AllocRegister();
            LiveRegister zero_wide = saved.AllocRegister();
            saved.BuildConstWide(zero, 0);
            saved.BuildReturn(zero, false, true);
        } else {
            LiveRegister zero = saved.AllocRegister();
            saved.BuildConst(zero, 0);
            saved.BuildReturn(zero, !return_type.is_primitive(), false);
        }
        saved.Encode();
        stub.signature = encoded->decl->prototype->Signature();
        stubs.push_back(std::move(stub));
    }
    if (stubs.empty()) return 0;
    slicer::MemView image{dex_file.CreateImage()};

    ScopedLocalRef<jobject> java_dex_file{nullptr};
    auto dex_file_class = JNI_FindClass(env, "dalvik/system/DexFile");
    auto dex_buffer = JNI_NewDirectByteBuffer(env, const_cast<void *>(image.ptr()), image.size());
    if (dex_file_init_with_cl) {
        java_dex_file = JNI_NewObject(
            env, dex_file_class, dex_file_init_with_cl,
            JNI_NewObjectArray(env, 1, JNI_FindClass(env, "java/nio/ByteBuffer"), dex_buffer), nullptr,
            nullptr);
    } else if (dex_file_init) {
        java_dex_file = JNI_NewObject(env, dex_file_class, dex_file_init, dex_buffer);
    }
    if (!java_dex_file) {
        LOGE("Failed to open the dex file of %zu stubs", stubs.size());
        return 0;
    }
    auto path_class_loader = JNI_FindClass(env, "dalvik/system/PathClassLoader");
    auto my_cl = JNI_NewObject(env, path_class_loader, path_class_loader_init, JNI_NewStringUTF(env, "."),
                               callback_class_loader);
    std::vector<ScopedLocalRef<jclass>> loaded;
    for (size_t c = 0; c < classes.size(); c++) {
        const auto name = generated_class_name + std::to_string(c);
        loaded.push_back(JNI_Cast<jclass>(JNI_CallObjectMethod(
            env, java_dex_file, load_class, JNI_NewStringUTF(env, name.data()), my_cl)));
        if (!loaded.back()) {
            LOGE("Failed to load the stubs of class %zu", c);
            return 0;
        }
    }

    std::string field_type = "L" + hooker_class + ";";
    std::replace(field_type.begin(), field_type.end(), '.', '/');
    const jfieldID backup_id = env->FromReflectedField(backup_field);
    for (auto &stub : stubs) {
        if (env->PushLocalFrame(8) != JNI_OK) return 0;
        jclass cls = loaded[stub.cls].get();
        jfieldID field = env->GetStaticFieldID(cls, stub.field.data(), field_type.data());
        jmethodID hook = field ? env->GetStaticMethodID(cls, stub.method.data(), stub.signature.data()) : nullptr;
        jmethodID saved = hook ? env->GetStaticMethodID(cls, stub.backup.data(), stub.signature.data()) : nullptr;
        if (saved) {
            jobject reflected_hook = env->ToReflectedMethod(cls, hook, JNI_TRUE);
            jobject reflected_backup = env->ToReflectedMethod(cls, saved, JNI_TRUE);
            env->CallVoidMethod(reflected_backup, set_accessible, JNI_TRUE);
            stub.hook = ArtMethod::FromReflectedMethod(env, reflected_hook);
            stub.saved = ArtMethod::FromReflectedMethod(env, reflected_backup);
            stub.entrypoint = GenerateTrampolineFor(stub.hook);
            if (stub.entrypoint) {
                // Before the method is hooked, as it can be called from then on
                stub.reflected_backup = env->NewGlobalRef(reflected_backup);
                jobject hooker = env->GetObjectArrayElement(hooker_objects, stub.index);
                env->SetStaticObjectField(cls, field, hooker);
                env->SetObjectField(hooker, backup_id, reflected_backup);
            }
        }
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->PopLocalFrame(nullptr);
    }

    // As DoHook for each
    const auto jit_code = JitCode();
    void *const generic_jni = ClassLinker::GetGenericJniEntryPoint();
    {
        ScopedGCCriticalSection section(art::Thread::Current(), art::gc::kGcCauseDebugger,
                                        art::gc::kCollectorTypeDebugger);
        ScopedSuspendAll suspend("LSPlant Hook", false);
        for (auto &stub : stubs) {
            if (!stub.entrypoint) continue;
            const auto code = reinterpret_cast<uintptr_t>(stub.target->GetEntryPoint());
            const bool jitted = std::ranges::any_of(
                jit_code, [code](const auto &range) { return code >= range.first && code < range.second; });
            const bool native = stub.target->IsNative();
            // Without another entry point for the backup, the method is not hooked
            if (jitted && native && !generic_jni) {
                stub.entrypoint = nullptr;
                continue;
            }
            stub.target->SetNonIntrinsic();
            stub.target->BackupTo(stub.saved);
            // The JIT discards the code when the method no longer has it, though the backup does. That of a native method it
            // also does not find for the backup, for which Android 14 and later can stop debug builds of apps
            // (StackVisitor::WalkStack). ArtMethod::CopyFrom does the same.
            if (jitted && native) stub.saved->SetEntryPoint(generic_jni);
            else if (jitted) ClassLinker::SetEntryPointsToInterpreter(stub.saved);
            // Up to Android 11 this is the profile of the method for the JIT, which frees it when the method no longer has
            // code of it, though the backup uses it; from Android 12 it is the code of the method
            if (GetAndroidApiLevel() <= kSdkR && !native) stub.saved->SetData(nullptr);
            stub.target->SetNonCompilable();
            stub.target->SetEntryPoint(stub.entrypoint);
        }
    }

    int hooked = 0;
    for (auto &stub : stubs) {
        if (!stub.entrypoint) {
            if (stub.reflected_backup) {
                jobject hooker = env->GetObjectArrayElement(hooker_objects, stub.index);
                env->SetObjectField(hooker, backup_id, nullptr);
                env->DeleteLocalRef(hooker);
                env->DeleteGlobalRef(stub.reflected_backup);
            }
            continue;
        }
        std::apply(
            [&stub](auto... v) {
                ((*v == reinterpret_cast<jmethodID>(stub.target) &&
                  (*v = reinterpret_cast<jmethodID>(stub.saved))) ||
                 ...);
            },
            kInternalMethods);
        RecordHooked(stub.target, stub.target->GetDeclaringClass()->GetClassDef(), stub.reflected_backup,
                     stub.saved);
        hooked++;
    }
    return hooked;
}
