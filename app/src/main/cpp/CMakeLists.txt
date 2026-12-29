cmake_minimum_required(VERSION 3.28)
project(batch C CXX)

# The library which hooks all methods of an app at once, see batch.cpp and README.md
set(CMAKE_CXX_STANDARD 23)

# The library is loaded into every restricted app: small, without names it does not need, and with segments for pages of
# 16 KB. The app could read what it logs, so only a debug build logs.
add_compile_options(-Os -fvisibility=hidden -ffunction-sections -fdata-sections
        $<$<COMPILE_LANGUAGE:CXX>:-fno-exceptions> $<$<COMPILE_LANGUAGE:CXX>:-fno-rtti>
        -ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.)
add_link_options(-Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384 -Wl,--build-id=none)
if (NOT BATCH_LOG)
    add_compile_definitions(LOG_DISABLED)
endif ()

# LSPlant consists of C++ modules, for which the C++ library of the NDK has none: org.lsposed.libcxx is the same library with
# them. After the options, with which its modules are compiled too.
find_package(cxx REQUIRED CONFIG)

file(GLOB SLICER CONFIGURE_DEPENDS dex_builder/slicer/*.cc dex_builder/slicer/*.cpp)
add_library(dex_builder STATIC dex_builder/dex_builder.cc ${SLICER})
target_sources(dex_builder PUBLIC FILE_SET CXX_MODULES FILES dex_builder/include/dex_builder.ixx)
target_include_directories(dex_builder PUBLIC dex_builder/include)
target_include_directories(dex_builder SYSTEM PUBLIC parallel_hashmap)
target_link_libraries(dex_builder PUBLIC cxx::cxx z log)

file(GLOB_RECURSE LSPLANT_PARTS CONFIGURE_DEPENDS lsplant/*.cxx)
file(GLOB_RECURSE LSPLANT_INTERFACES CONFIGURE_DEPENDS lsplant/*.ixx)
add_library(lsplant STATIC lsplant/lsplant.cc)
target_sources(lsplant PRIVATE FILE_SET parts TYPE CXX_MODULES FILES ${LSPLANT_PARTS})
target_sources(lsplant PUBLIC FILE_SET CXX_MODULES FILES ${LSPLANT_INTERFACES})
target_include_directories(lsplant PUBLIC lsplant/include PRIVATE lsplant)
target_link_libraries(lsplant PRIVATE dex_builder PUBLIC cxx::cxx log)

add_library(batch SHARED batch.cpp xdl/xdl_prefix.c xdl/xdl_iterate.c xdl/xdl_linker.c xdl/xdl_lzma.c xdl/xdl_util.c)
set_target_properties(dex_builder lsplant batch PROPERTIES CXX_SCAN_FOR_MODULES ON)
target_include_directories(batch PRIVATE xdl)
target_link_libraries(batch PRIVATE lsplant log)
