/* Deflate for Java through libdeflate (see celeris_deflate_jni.h). Compressors
 * and decompressors are created once and pooled by Java. */
#include <stddef.h>
#include <stdlib.h>
#include "libdeflate.h"
#include "celeris_deflate_jni.h"

/* Indices in the JNIEnv function table, from the JNI specification. */
enum { GET_BYTE_ARRAY_REGION = 200, SET_BYTE_ARRAY_REGION = 208, GET_PRIMITIVE_ARRAY_CRITICAL = 222, RELEASE_PRIMITIVE_ARRAY_CRITICAL = 223 };
/* Release modes: copy back if the VM handed out a copy, or do not. */
enum { COPY_BACK = 0, ABORT = 2 };

/*
 * While an array is locked, no garbage can be collected before Java 22, and every thread that needs memory waits. Work on more
 * than this many bytes is done on a copy instead, and copied in pieces, as no thread can be stopped during one.
 */
enum { MOST_LOCKED = 32 << 10, PIECE = 256 << 10 };

typedef void (CELERIS_JNICALL *CopyRegion)(void *env, void *array, int32_t start, int32_t size, void *elements);
typedef void *(CELERIS_JNICALL *GetCritical)(void *env, void *array, uint8_t *is_copy);
typedef void (CELERIS_JNICALL *ReleaseCritical)(void *env, void *array, void *elements, int32_t mode);

static void *lock_array(void *env, void *array) {
    return ((GetCritical) (*(void ***) env)[GET_PRIMITIVE_ARRAY_CRITICAL])(env, array, NULL);
}

static void unlock_array(void *env, void *array, void *elements, int32_t mode) {
    ((ReleaseCritical) (*(void ***) env)[RELEASE_PRIMITIVE_ARRAY_CRITICAL])(env, array, elements, mode);
}

static void copy_region(void *env, int function, void *array, int32_t start, size_t size, uint8_t *elements) {
    CopyRegion copy = (CopyRegion) (*(void ***) env)[function];
    for (size_t at = 0; at < size; at += PIECE) {
        size_t left = size - at;
        copy(env, array, start + (int32_t) at, (int32_t) (left < PIECE ? left : PIECE), elements + at);
    }
}

/* A copy of the array with room for the result behind it; NULL if there is no memory for that. */
static uint8_t *copy_in(void *env, void *src, int32_t offset, int32_t size, int32_t capacity) {
    uint8_t *in = malloc((size_t) size + (size_t) capacity + 1);
    if (in != NULL) {
        copy_region(env, GET_BYTE_ARRAY_REGION, src, offset, (size_t) size, in);
    }
    return in;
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

static int64_t code(int compress, int64_t ctx, uint8_t *in, size_t size, uint8_t *out, size_t capacity) {
    return compress ? (int64_t) libdeflate_zlib_compress(AS_PTR(struct libdeflate_compressor *, ctx), in, size, out, capacity)
                    : decompress(ctx, in, size, out, capacity);
}

static int32_t array(void *env, int compress, int64_t ctx, void *src, int32_t offset, int32_t size,
        void *dst, int32_t start, int32_t capacity, uint8_t *address) {
    int32_t written = CELERIS_DEFLATE_NO_ARRAY;
    if (size > MOST_LOCKED || (!compress && capacity > 4 * MOST_LOCKED)) {
        uint8_t *in = copy_in(env, src, offset, size, dst ? capacity : 0);
        if (in == NULL) {
            return CELERIS_DEFLATE_NO_ARRAY;
        }
        written = (int32_t) code(compress, ctx, in, (size_t) size, dst ? in + size : address, (size_t) capacity);
        if (dst && written > 0) {
            copy_region(env, SET_BYTE_ARRAY_REGION, dst, start, (size_t) written, in + size);
        }
        free(in);
        return written;
    }
    uint8_t *in = lock_array(env, src);
    if (in == NULL) {
        return CELERIS_DEFLATE_NO_ARRAY;
    }
    uint8_t *out = dst ? lock_array(env, dst) : address;
    if (out != NULL) {
        written = (int32_t) code(compress, ctx, in + offset, (size_t) size, out + start, (size_t) capacity);
        if (dst) {
            unlock_array(env, dst, out, COPY_BACK);
        }
    }
    unlock_array(env, src, in, ABORT);
    return written;
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeCompressArray)(
        void *env, void *cls, int64_t compressor, void *src, int32_t srcOffset, int32_t srcSize,
        void *dst, int32_t dstOffset, int32_t dstCapacity) {
    (void) cls;
    return array(env, 1, compressor, src, srcOffset, srcSize, dst, dstOffset, dstCapacity, NULL);
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeDecompressArray)(
        void *env, void *cls, int64_t decompressor, void *src, int32_t srcOffset, int32_t srcSize,
        void *dst, int32_t dstOffset, int32_t dstCapacity) {
    (void) cls;
    return array(env, 0, decompressor, src, srcOffset, srcSize, dst, dstOffset, dstCapacity, NULL);
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_DEFLATE_JNI(nativeDecompressToAddress)(
        void *env, void *cls, int64_t decompressor, void *src, int32_t srcOffset, int32_t srcSize,
        int64_t dst, int32_t dstCapacity) {
    (void) cls;
    return array(env, 0, decompressor, src, srcOffset, srcSize, NULL, 0, dstCapacity, AS_PTR(uint8_t *, dst));
}
