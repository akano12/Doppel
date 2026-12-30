# The batch library

LSPosed and Vector hook one method after the other, which took most of the start of an app with thousands of hooks.
`libbatch.so` hooks all methods of an app at once (`BatchLibrary.java`, `ModernBackend.java`). What it cannot hook, and
where it does not start, the framework hooks as before.

LSPlant usually also hooks functions of Android's runtime. Those of the framework already do, and both together crash, so
the library hooks none of them, and leaves the methods which need that to the framework.

| Folder | Source | License | Changes |
| --- | --- | --- | --- |
| `lsplant` | [LSPlant](https://github.com/LSPosed/LSPlant) 40cb194 | LGPL-3.0 | `HookAll` in `hook_all.inc`, which `lsplant.cc` includes, its declaration in `include`, `IsNonCompilable` in `art_method.cxx`, and `GetGenericJniEntryPoint` in `class_linker.cxx` |
| `dex_builder` | [DexBuilder](https://github.com/LSPosed/DexBuilder) ac7fb22 | LGPL-3.0, `slicer` Apache-2.0 | None, without the parts LSPlant does not use |
| `parallel_hashmap` | [parallel-hashmap](https://github.com/greg7mdp/parallel-hashmap) 0cd57d2 | Apache-2.0 | None, without the parts LSPlant does not use |
| `xdl` | [xDL](https://github.com/hexhacking/xDL) 1e0b625 | MIT | `xdl_prefix`, from the test of LSPlant |

The C++ library of the NDK with its modules (Apache-2.0 with LLVM exceptions) comes from Maven, see
`gradle/libs.versions.toml`. Its version belongs to the one of the NDK.
