/* JNI entry points for deflate (zlib format) through libdeflate, compiled into
 * the same library as zstd so the jar carries no second native file. Same
 * rules as celeris_zstd_jni.h: plain integers, no jni.h.
 *
 * The *Array functions work on small Java byte arrays in place, and on a copy
 * of large ones. They need four JNIEnv functions, taken from the function table
 * by the indices the JNI specification fixes for them (GetByteArrayRegion 200,
 * SetByteArrayRegion 208, GetPrimitiveArrayCritical 222,
 * ReleasePrimitiveArrayCritical 223).
 *
 * Bound by net.bichal.mods.celeris.core.memory.DeflateJniBinding.
 */
#ifndef CELERIS_DEFLATE_JNI_H
#define CELERIS_DEFLATE_JNI_H

#include "celeris_zstd_jni.h"

#define CELERIS_DEFLATE_JNI(name) Java_net_bichal_mods_celeris_core_memory_DeflateJniBinding_##name

/* What nativeDecompress* returns when it fails; otherwise the decompressed size. */
#define CELERIS_DEFLATE_BAD_DATA (-1)
#define CELERIS_DEFLATE_NO_SPACE (-2)
#define CELERIS_DEFLATE_NO_ARRAY (-3)

#ifdef __cplusplus
extern "C" {
#endif

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeVersion)(void *env, void *cls);

/* level: 1 (fastest) to 9, as in zlib. 0 when out of memory. */
CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeCreateCompressor)(void *env, void *cls, int32_t level);

CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeFreeCompressor)(void *env, void *cls, int64_t compressor);

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeCreateDecompressor)(void *env, void *cls);

CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeFreeDecompressor)(void *env, void *cls, int64_t decompressor);

/* Bytes written, or 0 when the result does not fit. */
CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeCompress)(
        void *env, void *cls, int64_t compressor, int64_t src, int64_t srcSize, int64_t dst, int64_t dstCapacity);

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeDecompress)(
        void *env, void *cls, int64_t decompressor, int64_t src, int64_t srcSize, int64_t dst, int64_t dstCapacity);

/* The caller checks the ranges. */
CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeCompressArray)(
        void *env, void *cls, int64_t compressor, void *src, int32_t srcOffset, int32_t srcSize,
        void *dst, int32_t dstOffset, int32_t dstCapacity);

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeDecompressArray)(
        void *env, void *cls, int64_t decompressor, void *src, int32_t srcOffset, int32_t srcSize,
        void *dst, int32_t dstOffset, int32_t dstCapacity);

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeDecompressToAddress)(
        void *env, void *cls, int64_t decompressor, void *src, int32_t srcOffset, int32_t srcSize,
        int64_t dst, int32_t dstCapacity);

#ifdef __cplusplus
}
#endif

#endif /* CELERIS_DEFLATE_JNI_H */
