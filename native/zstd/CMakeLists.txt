# zstd: Zstandard's official 1.5.7 release, built from source as one shared
# library per platform (libzstd.so / zstd.dll / libzstd.dylib), loaded by
# Celeris's native compression codec. CI builds every platform on its own
# runner from the release tarball below, pinned by its SHA-256 (the same one
# Meta publishes next to it), so the binaries in the jar come from known source.
#
#   cmake -S native/zstd -B build-native/zstd -DCMAKE_BUILD_TYPE=Release
#   cmake --build build-native/zstd --config Release
cmake_minimum_required(VERSION 3.24)
project(celeris_zstd LANGUAGES C CXX)

set(ZSTD_VERSION 1.5.7)
set(ZSTD_URL https://github.com/facebook/zstd/releases/download/v${ZSTD_VERSION}/zstd-${ZSTD_VERSION}.tar.gz)
set(ZSTD_SHA256 eb33e51f49a15e023950cd7825ca74a4a2b43db8354825ac24fc1b7ee09e6fa3)

if(NOT CMAKE_BUILD_TYPE)
    set(CMAKE_BUILD_TYPE Release)
endif()

# The library and the CTest check land side by side (out/, or out/<config> with
# multi-config generators), so Windows finds the DLL next to the test.
set(CMAKE_RUNTIME_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}/out)
set(CMAKE_LIBRARY_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}/out)

include(FetchContent)
FetchContent_Declare(zstd
        URL ${ZSTD_URL}
        URL_HASH SHA256=${ZSTD_SHA256}
        SOURCE_SUBDIR build/cmake
        DOWNLOAD_EXTRACT_TIMESTAMP TRUE)
# Only what the library below is made of: no CLI, no tests, no dictionary builder, no formats and calls of old versions.
set(ZSTD_BUILD_PROGRAMS OFF CACHE BOOL "" FORCE)
set(ZSTD_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(ZSTD_BUILD_STATIC ON CACHE BOOL "" FORCE)
set(ZSTD_BUILD_SHARED OFF CACHE BOOL "" FORCE)
set(ZSTD_BUILD_DICTBUILDER OFF CACHE BOOL "" FORCE)
set(ZSTD_BUILD_DEPRECATED OFF CACHE BOOL "" FORCE)
set(ZSTD_LEGACY_SUPPORT OFF CACHE BOOL "" FORCE)
# Single-threaded: Celeris compresses on its own threads, and without pthread the
# Linux library needs nothing newer than glibc 2.14 (built on any runner).
set(ZSTD_MULTITHREAD_SUPPORT OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF)
# zstd enables ASM; CMake 4.1+ asks whether MSVC (cl) counts as its assembler.
# Keep the behaviour every release was built with, without the policy warning.
set(CMAKE_POLICY_DEFAULT_CMP0194 OLD)
FetchContent_MakeAvailable(zstd)

# libdeflate: a faster implementation of the deflate format than the JDK's zlib,
# for network payloads. Linked into the same library, from its official release.
set(LIBDEFLATE_VERSION 1.25)
set(LIBDEFLATE_SHA256 fed5cd22f00f30cc4c2e5329f94e2b8a901df9fa45ee255cb70e2b0b42344477)
FetchContent_Declare(libdeflate
        URL https://github.com/ebiggers/libdeflate/releases/download/v${LIBDEFLATE_VERSION}/libdeflate-${LIBDEFLATE_VERSION}.tar.gz
        URL_HASH SHA256=${LIBDEFLATE_SHA256}
        DOWNLOAD_EXTRACT_TIMESTAMP TRUE)
set(LIBDEFLATE_BUILD_SHARED_LIB OFF CACHE BOOL "" FORCE)
set(LIBDEFLATE_BUILD_STATIC_LIB ON CACHE BOOL "" FORCE)
set(LIBDEFLATE_BUILD_GZIP OFF CACHE BOOL "" FORCE)
set(LIBDEFLATE_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LIBDEFLATE_GZIP_SUPPORT OFF CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(libdeflate)
set_target_properties(libzstd_static libdeflate_static PROPERTIES POSITION_INDEPENDENT_CODE ON)
if(NOT MSVC)
    # A section for each function, so that the linker drops those nothing calls.
    foreach(part libzstd_static libdeflate_static)
        target_compile_options(${part} PRIVATE -ffunction-sections -fdata-sections -fno-asynchronous-unwind-tables)
    endforeach()
    # CMake's -O3 makes the compressors a fifth larger, and hardly faster at the levels Celeris uses (1 to 9).
    file(GLOB compressors ${zstd_SOURCE_DIR}/lib/compress/*.c)
    set_source_files_properties(${compressors} TARGET_DIRECTORY libzstd_static PROPERTIES COMPILE_OPTIONS -O2)
endif()

# The library itself: Celeris's JNI entry points (Java 21 without --enable-preview has no FFM, so this is how it reaches
# zstd there; plain integer arguments only, so no jni.h and no JDK is needed), and the calls ZstdFfmBinding looks up by
# name. Nothing else is exported, so nothing else is kept. Without pthread, it needs nothing newer than glibc 2.14.
set(ZSTD_EXPORTS ZSTD_versionNumber ZSTD_createCCtx ZSTD_freeCCtx ZSTD_createDCtx ZSTD_freeDCtx ZSTD_compressCCtx
        ZSTD_decompressDCtx)
add_library(celeris_zstd SHARED celeris_zstd_jni.c celeris_zstd_stream_jni.c celeris_deflate_jni.c celeris_section_coder.cpp)
target_link_libraries(celeris_zstd PRIVATE libzstd_static libdeflate_static)
target_include_directories(celeris_zstd PRIVATE ${zstd_SOURCE_DIR}/lib ${CMAKE_CURRENT_SOURCE_DIR})
# The section coder is C++ for its templates only: linked as C, the library needs no C++ runtime.
set_target_properties(celeris_zstd PROPERTIES LINKER_LANGUAGE C CXX_STANDARD 17 CXX_STANDARD_REQUIRED ON CXX_EXTENSIONS OFF)
if(NOT MSVC)
    target_compile_options(celeris_zstd PRIVATE $<$<COMPILE_LANGUAGE:CXX>:-O3 -fno-exceptions -fno-rtti -fno-threadsafe-statics>)
endif()
# The names the CI collects: libzstd.so, zstd.dll, libzstd.dylib.
set_target_properties(celeris_zstd PROPERTIES OUTPUT_NAME zstd PREFIX "${CMAKE_SHARED_LIBRARY_PREFIX}")
if(MSVC)
    # The JNI entry points say dllexport themselves. /OPT:REF: only what they reach.
    list(TRANSFORM ZSTD_EXPORTS PREPEND "/EXPORT:" OUTPUT_VARIABLE export_options)
    target_link_options(celeris_zstd PRIVATE ${export_options} $<$<CONFIG:Release>:/OPT:REF /OPT:ICF>)
elseif(APPLE)
    # The jar's loader opens it by absolute path; @rpath lets the CTest check find it too.
    set_target_properties(celeris_zstd PROPERTIES INSTALL_NAME_DIR "@rpath" BUILD_WITH_INSTALL_NAME_DIR ON)
    list(TRANSFORM ZSTD_EXPORTS PREPEND "-Wl,-exported_symbol,_" OUTPUT_VARIABLE export_options)
    target_link_options(celeris_zstd PRIVATE ${export_options} "-Wl,-exported_symbol,_Java_*"
            "-Wl,-exported_symbol,_JNI_OnLoad" -Wl,-dead_strip $<$<CONFIG:Release>:-Wl,-x>)
else()
    list(JOIN ZSTD_EXPORTS "; " exports)
    file(WRITE ${CMAKE_BINARY_DIR}/exports.map "{ global: Java_*; JNI_OnLoad; ${exports}; local: *; };\n")
    set_target_properties(celeris_zstd PROPERTIES NO_SONAME ON LINK_DEPENDS ${CMAKE_BINARY_DIR}/exports.map)
    # -static-libgcc: no dependency on the player's.
    target_link_options(celeris_zstd PRIVATE -static-libgcc -Wl,--version-script=${CMAKE_BINARY_DIR}/exports.map
            -Wl,--gc-sections -Wl,-O1 $<$<CONFIG:Release>:-s>)
endif()

# Smoke test: the library loads, reports the pinned version, and its JNI entry
# points round-trip through reused contexts.
enable_testing()
add_executable(zstd_version_check version_check.c)
target_link_libraries(zstd_version_check PRIVATE celeris_zstd)
target_include_directories(zstd_version_check PRIVATE ${zstd_SOURCE_DIR}/lib ${CMAKE_CURRENT_SOURCE_DIR})
add_test(NAME zstd_version COMMAND zstd_version_check ${ZSTD_VERSION})
add_executable(deflate_check deflate_check.c)
target_link_libraries(deflate_check PRIVATE celeris_zstd)
target_include_directories(deflate_check PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
add_test(NAME deflate COMMAND deflate_check)
add_executable(stream_check stream_check.c)
target_link_libraries(stream_check PRIVATE celeris_zstd)
target_include_directories(stream_check PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
add_test(NAME stream COMMAND stream_check)
add_executable(section_check section_check.c)
target_link_libraries(section_check PRIVATE celeris_zstd)
target_include_directories(section_check PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
add_test(NAME section COMMAND section_check)
