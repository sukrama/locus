cmake_minimum_required(VERSION 3.20)
project(locus_asm_trial CXX)

# Smallest viable LLVM MC assembler: no tools, no tests, three targets.
set(LLVM_TARGETS_TO_BUILD "AArch64;ARM;X86" CACHE STRING "")
set(LLVM_BUILD_TOOLS OFF CACHE BOOL "")
set(LLVM_BUILD_UTILS OFF CACHE BOOL "")
set(LLVM_INCLUDE_TOOLS OFF CACHE BOOL "")
set(LLVM_INCLUDE_TESTS OFF CACHE BOOL "")
set(LLVM_INCLUDE_BENCHMARKS OFF CACHE BOOL "")
set(LLVM_INCLUDE_EXAMPLES OFF CACHE BOOL "")
set(LLVM_INCLUDE_DOCS OFF CACHE BOOL "")
set(LLVM_ENABLE_RTTI OFF CACHE BOOL "")
set(LLVM_ENABLE_EH OFF CACHE BOOL "")
set(LLVM_ENABLE_ASSERTIONS OFF CACHE BOOL "")
set(LLVM_ENABLE_ZLIB OFF CACHE BOOL "")
set(LLVM_ENABLE_ZSTD OFF CACHE BOOL "")
set(LLVM_ENABLE_TERMINFO OFF CACHE BOOL "")
set(LLVM_ENABLE_LIBXML2 OFF CACHE BOOL "")
set(LLVM_ENABLE_LIBEDIT OFF CACHE BOOL "")
set(LLVM_ENABLE_CURL OFF CACHE BOOL "")
set(LLVM_ENABLE_HTTPLIB OFF CACHE BOOL "")
set(LLVM_BUILD_LLVM_DYLIB OFF CACHE BOOL "")
set(LLVM_LINK_LLVM_DYLIB OFF CACHE BOOL "")
set(LLVM_ENABLE_PIC ON CACHE BOOL "")
set(BUILD_SHARED_LIBS OFF CACHE BOOL "")

add_compile_options(-ffunction-sections -fdata-sections)
add_subdirectory(llvm-project-21.1.8.src/llvm llvm-build EXCLUDE_FROM_ALL)

add_library(locusasm SHARED shim/locus_asm.cpp)
target_include_directories(locusasm PRIVATE
  llvm-project-21.1.8.src/llvm/include
  ${CMAKE_BINARY_DIR}/llvm-build/include)
target_compile_options(locusasm PRIVATE -Os -fno-rtti -fno-exceptions
  -fvisibility=hidden -ffunction-sections -fdata-sections)
target_link_options(locusasm PRIVATE -Wl,--gc-sections -Wl,--as-needed)
target_link_libraries(locusasm PRIVATE
  LLVMAArch64AsmParser LLVMARMAsmParser LLVMX86AsmParser
  LLVMAArch64Desc LLVMARMDesc LLVMX86Desc
  LLVMAArch64Info LLVMARMInfo LLVMX86Info
  LLVMMCParser LLVMMC LLVMBinaryFormat
  LLVMTargetParser LLVMSupport LLVMDemangle)

if(NOT ANDROID)
  add_executable(locus_asm_test shim/test_main.cpp)
  target_link_libraries(locus_asm_test PRIVATE locusasm)
endif()
