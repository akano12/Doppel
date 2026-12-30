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

// The library of BatchLibrary.java: LSPlant, with xDL, which finds the functions of ART it calls

#include <android/api-level.h>
#include <inttypes.h>
#include <jni.h>
#include <link.h>
#include <stdio.h>
#include <string.h>
#include <sys/mman.h>

#include "xdl_prefix.h"

import std;
import lsplant;

namespace {

// LSPlant hooks functions of ART for what happens to a method after it is hooked. The LSPlant of the framework has hooked
// them in this process already, and a second hook of the same function crashes, so here they stay as they are: LSPlant gets
// the function itself as the original of its hook. BatchLibrary.canHook leaves the methods which need these hooks to the
// framework, and HookAll takes care of the code the JIT discards.
void *Unhooked(void *target, void *) { return target; }

// The library is loaded from the APK of Doppel, whose path tells an app of it: in the map of its memory, and in the names
// of its libraries (dl_iterate_phdr). So the library moves to memory without a file, at the same place, and its name goes.
struct Library {
    uintptr_t start = 0, end = 0;
    char *name = nullptr;
};

struct Mapping {
    uintptr_t start, end;
    int protection;
};

int FindLibrary(dl_phdr_info *info, size_t, void *data) {
    const auto here = reinterpret_cast<uintptr_t>(&FindLibrary);
    uintptr_t start = UINTPTR_MAX, end = 0;
    for (int i = 0; i < info->dlpi_phnum; i++)
        if (const auto &header = info->dlpi_phdr[i]; header.p_type == PT_LOAD) {
            start = std::min<uintptr_t>(start, info->dlpi_addr + header.p_vaddr);
            end = std::max<uintptr_t>(end, info->dlpi_addr + header.p_vaddr + header.p_memsz);
        }
    if (here < start || here >= end) return 0;
    *static_cast<Library *>(data) = {start, end, const_cast<char *>(info->dlpi_name)};
    return 1;
}

bool HideFile() {
    Library library;
    if (!dl_iterate_phdr(FindLibrary, &library) || !library.name) return false;
    const auto name = reinterpret_cast<uintptr_t>(library.name);
    bool writable = false;
    std::vector<Mapping> files;
    FILE *maps = fopen("/proc/self/maps", "re");
    if (!maps) return false;
    char line[1024];
    while (fgets(line, sizeof(line), maps)) {
        uintptr_t start, end;
        unsigned long inode;
        char flags[5];
        if (sscanf(line, "%" SCNxPTR "-%" SCNxPTR " %4s %*s %*s %lu", &start, &end, flags, &inode) != 4) continue;
        if (name >= start && name < end) writable = flags[1] == 'w';
        // The first page of the library begins before its first segment when that is not aligned
        if (inode != 0 && end > library.start && start < library.end)
            files.push_back({start, end, (flags[0] == 'r' ? PROT_READ : 0) | (flags[1] == 'w' ? PROT_WRITE : 0) |
                                             (flags[2] == 'x' ? PROT_EXEC : 0)});
    }
    fclose(maps);
    if (!writable || files.empty()) return false;

    for (const auto &[start, end, protection] : files) {
        if (!(protection & PROT_READ)) return false;
        const size_t size = end - start;
        void *copy = mmap(nullptr, size, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
        if (copy == MAP_FAILED) return false;
        memcpy(copy, reinterpret_cast<void *>(start), size);
        if (protection & PROT_EXEC) __builtin___clear_cache(static_cast<char *>(copy), static_cast<char *>(copy) + size);
        if (mprotect(copy, size, protection) != 0 ||
            mremap(copy, size, size, MREMAP_MAYMOVE | MREMAP_FIXED, reinterpret_cast<void *>(start)) == MAP_FAILED) {
            munmap(copy, size);
            return false;
        }
        if (protection & PROT_EXEC) __builtin___clear_cache(reinterpret_cast<char *>(start), reinterpret_cast<char *>(end));
    }
    // Like the name of a library which was loaded by it, without a path
    const char *plain = strrchr(library.name, '/');
    if (plain) memmove(library.name, plain + 1, strlen(plain + 1) + 1);
    return true;
}

// The jumps to the stubs, which LSPlant else keeps in a memfd: a mapping with a name an app without hooks does not have.
// They are written before their methods are hooked and not changed, so the memory is writable only while a batch is made.
constexpr size_t kChunk = 64 * 1024;
std::mutex code_lock;
std::vector<char *> chunks;
size_t used = kChunk;

void *AllocateCode(std::span<const uint8_t> code) {
    std::unique_lock lock(code_lock);
    const size_t size = (code.size() + 15) & ~size_t{15};
    if (used + size > kChunk) {
        void *chunk = mmap(nullptr, kChunk, PROT_READ | PROT_WRITE | PROT_EXEC, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
        if (chunk == MAP_FAILED) return nullptr;
        chunks.push_back(static_cast<char *>(chunk));
        used = 0;
    }
    void *at = chunks.back() + used;
    memcpy(at, code.data(), code.size());
    used += size;
    return at;
}

// The next batch gets memory of its own
void SealCode() {
    std::unique_lock lock(code_lock);
    for (char *chunk : chunks) mprotect(chunk, kChunk, PROT_READ | PROT_EXEC);
    chunks.clear();
    used = kChunk;
}

jfieldID class_status = nullptr;
jint initialized = 0;

// ClassStatus of ART, in the upper bits of the field, with the bits of the subtype check below it
jint Status(JNIEnv *env, jclass cls) { return static_cast<jint>(static_cast<uint32_t>(env->GetIntField(cls, class_status)) >> 28); }

jint Hook(JNIEnv *env, jclass, jobjectArray methods, jobjectArray interceptors, jobject callback, jobject backup) {
    const int hooked = lsplant::HookAll(env, methods, interceptors, callback, backup);
    SealCode();
    return hooked;
}

jboolean Deoptimize(JNIEnv *env, jclass, jobject method) { return lsplant::Deoptimize(env, method); }

// Whether nothing of the initialization of a class is left, which sets the entry points of its static methods again
jboolean IsInitialized(JNIEnv *env, jclass, jclass cls) { return Status(env, cls) == initialized; }

// The library belongs to the class loader of Android, see BatchLibrary.java, which so does not find the native methods
bool Register(JNIEnv *env) {
    const jclass thread = env->FindClass("java/lang/Thread");
    const jobject current =
        env->CallStaticObjectMethod(thread, env->GetStaticMethodID(thread, "currentThread", "()Ljava/lang/Thread;"));
    const jobject loader =
        env->CallObjectMethod(current, env->GetMethodID(thread, "getContextClassLoader", "()Ljava/lang/ClassLoader;"));
    if (env->ExceptionCheck() || !loader) return false;
    const jmethodID load =
        env->GetMethodID(env->FindClass("java/lang/ClassLoader"), "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
    const auto library = static_cast<jclass>(
        env->CallObjectMethod(loader, load, env->NewStringUTF("eu.faircode.xlua.BatchLibrary")));
    if (env->ExceptionCheck()) return false;
    const JNINativeMethod methods[] = {
        {"nativeHook",
         "([Ljava/lang/reflect/Executable;[Ljava/lang/Object;Ljava/lang/reflect/Method;Ljava/lang/reflect/Field;)I",
         reinterpret_cast<void *>(Hook)},
        {"nativeDeoptimize", "(Ljava/lang/reflect/Executable;)Z", reinterpret_cast<void *>(Deoptimize)},
        {"nativeInitialized", "(Ljava/lang/Class;)Z", reinterpret_cast<void *>(IsInitialized)},
    };
    return env->RegisterNatives(library, methods, std::size(methods)) == JNI_OK;
}

}  // namespace

// LSPlant is prepared here and not by a method of its own: the caller is the Runtime of Android, which may look up the
// hidden methods LSPlant needs, so the restrictions of the app stay as they are
extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *) {
    JNIEnv *env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK || !HideFile()) return JNI_ERR;
    const auto art = std::unique_ptr<void, decltype(&xdl_close)>{xdl_open("libart.so", XDL_DEFAULT), xdl_close};
    if (!art) return JNI_ERR;
    const lsplant::InitInfo info{
        .inline_hooker = Unhooked,
        .inline_unhooker = [](void *) { return true; },
        .art_symbol_resolver =
            [&](std::string_view symbol) {
                void *found = xdl_sym(art.get(), symbol.data(), nullptr);
                return found ? found : xdl_dsym(art.get(), symbol.data(), nullptr);
            },
        .art_symbol_prefix_resolver =
            [&](std::string_view symbol) {
                void *found = xdl_sym(art.get(), symbol.data(), nullptr);
                return found ? found : xdl_dsym_prefix(art.get(), symbol.data(), nullptr);
            },
        // Apps can find the stubs on their stack, where the proxies of Android have these names, without a source file
        .generated_class_name = "$Proxy",
        .generated_source_name = "",
        .executable_memory_allocator = AllocateCode,
        .executable_memory_recycler = [](void *) {},
    };
    // kVisiblyInitialized, before Android 11 kInitialized, which a class like Object has where the field is as expected
    initialized = android_get_device_api_level() >= 30 ? 15 : 14;
    class_status = env->GetFieldID(env->FindClass("java/lang/Class"), "status", "I");
    if (!class_status || Status(env, env->FindClass("java/lang/Object")) != initialized) return JNI_ERR;
    return lsplant::Init(env, info) && Register(env) ? JNI_VERSION_1_6 : JNI_ERR;
}
