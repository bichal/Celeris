/* JNI entry points for zstd streams: one frame that goes on for as long as a
 * connection does, so that each piece is compressed against those before it.
 * Same rules as celeris_zstd_jni.h: no jni.h. Buffers are direct ByteBuffers,
 * whose address and capacity come from the JNIEnv function table by the indices
 * that the JNI specification fixes for them (GetDirectBufferAddress 230,
 * GetDirectBufferCapacity 231).
 *
 * Bound by net.bichal.mods.celeris.core.memory.ZstdStreamJniBinding.
 */
#ifndef CELERIS_ZSTD_STREAM_JNI_H
#define CELERIS_ZSTD_STREAM_JNI_H

#include "celeris_zstd_jni.h"

#define CELERIS_ZSTD_STREAM_JNI(name) Java_net_bichal_mods_celeris_core_memory_ZstdStreamJniBinding_##name

#ifdef __cplusplus
extern "C" {
#endif

/* 0 when out of memory, or if zstd refuses a parameter. */
CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeCreateCompressor)(
        void *env, void *cls, int32_t level, int32_t windowLog);

/* maxWindowLog: data that needs a larger window is refused, before memory is reserved for it. */
CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeCreateDecompressor)(
        void *env, void *cls, int32_t maxWindowLog);

/* Bytes of native memory a context holds. */
CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeCompressorSize)(void *env, void *cls, int64_t cctx);
CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeDecompressorSize)(void *env, void *cls, int64_t dctx);

/* Both return the bytes read times 2^32 plus the bytes written, or zstd's error as a negative number. The caller checks the
 * ranges, and calls again with the rest while the destination comes back full. */
CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeCompress)(
        void *env, void *cls, int64_t cctx, void *src, int32_t srcOffset, int32_t srcSize,
        void *dst, int32_t dstOffset, int32_t dstCapacity);

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeDecompress)(
        void *env, void *cls, int64_t dctx, void *src, int32_t srcOffset, int32_t srcSize,
        void *dst, int32_t dstOffset, int32_t dstCapacity);

#ifdef __cplusplus
}
#endif

#endif /* CELERIS_ZSTD_STREAM_JNI_H */
