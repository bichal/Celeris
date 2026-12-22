/* Deflate for Java through libdeflate (see celeris_deflate_jni.h). Compressors
 * and decompressors are created once and pooled by Java. */
#include <stddef.h>
#include "libdeflate.h"
#include "celeris_deflate_jni.h"

#define AS_PTR(type, v) ((type) (intptr_t) (v))

/* Indices in the JNIEnv function table, from the JNI specification. */
enum { GET_PRIMITIVE_ARRAY_CRITICAL = 222, RELEASE_PRIMITIVE_ARRAY_CRITICAL = 223 };
/* Release modes: copy back if the VM handed out a copy, or do not. */
enum { COPY_BACK = 0, ABORT = 2 };

typedef void *(CELERIS_JNICALL *GetCritical)(void *env, void *array, uint8_t *is_copy);
typedef void (CELERIS_JNICALL *ReleaseCritical)(void *env, void *array, void *elements, int32_t mode);

static void *lock_array(void *env, void *array) {
    return ((GetCritical) (*(void ***) env)[GET_PRIMITIVE_ARRAY_CRITICAL])(env, array, NULL);
}

static void unlock_array(void *env, void *array, void *elements, int32_t mode) {
    ((ReleaseCritical) (*(void ***) env)[RELEASE_PRIMITIVE_ARRAY_CRITICAL])(env, array, elements, mode);
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeVersion)(void *env, void *cls) {
    (void) env;
    (void) cls;
    return LIBDEFLATE_VERSION_MAJOR * 1000 + LIBDEFLATE_VERSION_MINOR;
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeCreateCompressor)(void *env, void *cls, int32_t level) {
    (void) env;
    (void) cls;
    return (int64_t) (intptr_t) libdeflate_alloc_compressor(level);
}

CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeFreeCompressor)(void *env, void *cls, int64_t compressor) {
    (void) env;
    (void) cls;
    libdeflate_free_compressor(AS_PTR(struct libdeflate_compressor *, compressor));
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeCreateDecompressor)(void *env, void *cls) {
    (void) env;
    (void) cls;
    return (int64_t) (intptr_t) libdeflate_alloc_decompressor();
}

CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeFreeDecompressor)(void *env, void *cls, int64_t decompressor) {
    (void) env;
    (void) cls;
    libdeflate_free_decompressor(AS_PTR(struct libdeflate_decompressor *, decompressor));
}

static int64_t decompress(int64_t decompressor, const void *src, size_t src_size, void *dst, size_t dst_capacity) {
    size_t written = 0;
    switch (libdeflate_zlib_decompress(AS_PTR(struct libdeflate_decompressor *, decompressor),
            src, src_size, dst, dst_capacity, &written)) {
        case LIBDEFLATE_SUCCESS:
            return (int64_t) written;
        case LIBDEFLATE_INSUFFICIENT_SPACE:
            return CELERIS_DEFLATE_NO_SPACE;
        default:
            return CELERIS_DEFLATE_BAD_DATA;
    }
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeCompress)(
        void *env, void *cls, int64_t compressor, int64_t src, int64_t srcSize, int64_t dst, int64_t dstCapacity) {
    (void) env;
    (void) cls;
    return (int64_t) libdeflate_zlib_compress(AS_PTR(struct libdeflate_compressor *, compressor),
            AS_PTR(const void *, src), (size_t) srcSize, AS_PTR(void *, dst), (size_t) dstCapacity);
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeDecompress)(
        void *env, void *cls, int64_t decompressor, int64_t src, int64_t srcSize, int64_t dst, int64_t dstCapacity) {
    (void) env;
    (void) cls;
    return decompress(decompressor, AS_PTR(const void *, src), (size_t) srcSize, AS_PTR(void *, dst), (size_t) dstCapacity);
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeCompressArray)(
        void *env, void *cls, int64_t compressor, void *src, int32_t srcOffset, int32_t srcSize,
        void *dst, int32_t dstOffset, int32_t dstCapacity) {
    (void) cls;
    size_t written = 0;
    uint8_t *in = lock_array(env, src);
    if (in == NULL) {
        return 0;
    }
    uint8_t *out = lock_array(env, dst);
    if (out != NULL) {
        written = libdeflate_zlib_compress(AS_PTR(struct libdeflate_compressor *, compressor),
                in + srcOffset, (size_t) srcSize, out + dstOffset, (size_t) dstCapacity);
        unlock_array(env, dst, out, COPY_BACK);
    }
    unlock_array(env, src, in, ABORT);
    return (int32_t) written;
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeDecompressArray)(
        void *env, void *cls, int64_t decompressor, void *src, int32_t srcOffset, int32_t srcSize,
        void *dst, int32_t dstOffset, int32_t dstCapacity) {
    (void) cls;
    int64_t written = CELERIS_DEFLATE_NO_ARRAY;
    uint8_t *in = lock_array(env, src);
    if (in == NULL) {
        return CELERIS_DEFLATE_NO_ARRAY;
    }
    uint8_t *out = lock_array(env, dst);
    if (out != NULL) {
        written = decompress(decompressor, in + srcOffset, (size_t) srcSize, out + dstOffset, (size_t) dstCapacity);
        unlock_array(env, dst, out, COPY_BACK);
    }
    unlock_array(env, src, in, ABORT);
    return (int32_t) written;
}
