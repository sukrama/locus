cmake_minimum_required(VERSION 3.22)
project(locusnative C CXX)

# Capstone and Keystone sources, fetched pinned by tools/fetch-native-sources.sh into
# core/native/.native-src (never vendored). See core/native/NOTICE for versions and licences.
if(NOT DEFINED LOCUS_NATIVE_SRC)
    set(LOCUS_NATIVE_SRC "${CMAKE_CURRENT_SOURCE_DIR}/../../../.native-src")
endif()
foreach(tree capstone keystone)
    if(NOT EXISTS "${LOCUS_NATIVE_SRC}/${tree}/CMakeLists.txt")
        message(FATAL_ERROR
            "${LOCUS_NATIVE_SRC}/${tree} is missing. Run tools/fetch-native-sources.sh first "
            "(it downloads the pinned Capstone/Keystone sources and checks their sha256).")
    endif()
endforeach()

set(CMAKE_BUILD_TYPE MinSizeRel)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

# Capstone: disassembly for ARM, ARM64 and x86 only, static, no tools or tests.
set(CAPSTONE_ARCHITECTURE_DEFAULT OFF CACHE BOOL "" FORCE)
set(CAPSTONE_ARM_SUPPORT ON CACHE BOOL "" FORCE)
set(CAPSTONE_ARM64_SUPPORT ON CACHE BOOL "" FORCE)
set(CAPSTONE_X86_SUPPORT ON CACHE BOOL "" FORCE)
set(CAPSTONE_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(CAPSTONE_BUILD_CSTOOL OFF CACHE BOOL "" FORCE)
set(CAPSTONE_INSTALL OFF CACHE BOOL "" FORCE)
add_subdirectory("${LOCUS_NATIVE_SRC}/capstone" capstone-build)

# Keystone: assembly for AArch64, ARM and X86 only, static, library only.
set(BUILD_LIBS_ONLY 1 CACHE BOOL "" FORCE)
set(LLVM_TARGETS_TO_BUILD "AArch64;ARM;X86" CACHE STRING "" FORCE)
set(LLVM_ENABLE_TERMINFO OFF CACHE BOOL "" FORCE)
set(LLVM_ENABLE_ZLIB OFF CACHE BOOL "" FORCE)
set(LLVM_ENABLE_THREADS OFF CACHE BOOL "" FORCE)
add_subdirectory("${LOCUS_NATIVE_SRC}/keystone" keystone-build)

add_library(locusnative SHARED locus_native.cpp)
target_include_directories(locusnative PRIVATE
    "${LOCUS_NATIVE_SRC}/capstone/include"
    "${LOCUS_NATIVE_SRC}/keystone/include")
target_compile_options(locusnative PRIVATE -Os -g0 -Wall -Wextra -Werror -fvisibility=hidden)
# AGP does not strip native libraries in this project (see core/terminal), and
# Capstone/Keystone link with full symbol tables: strip everything but the
# dynamic symbols the JNI bridge needs, or the .so ships at several times its
# real size.
add_custom_command(TARGET locusnative POST_BUILD
    COMMAND ${CMAKE_STRIP} --strip-all $<TARGET_FILE:locusnative>)
target_link_libraries(locusnative PRIVATE capstone keystone)
# 16 KB page alignment for Android 15+ devices, as core:terminal does.
target_link_options(locusnative PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--gc-sections")
