/* zstd streams for Java (see celeris_zstd_stream_jni.h). Contexts are freed with ZstdJniBinding's calls. */
#include <stddef.h>
#include "zstd.h"
#include "celeris_zstd_stream_jni.h"

#define AS_PTR(type, v) ((type) (intptr_t) (v))

/* Index in the JNIEnv function table, from the JNI specification. */
enum { GET_DIRECT_BUFFER_ADDRESS = 230 };
/* What zstd answers for a buffer that is not there. */
enum { NO_BUFFER = -74 };

typedef void *(CELERIS_JNICALL *GetAddress)(void *env, void *buffer);

static uint8_t *address(void *env, void *buffer) {
    return ((GetAddress) (*(void ***) env)[GET_DIRECT_BUFFER_ADDRESS])(env, buffer);
}

static int64_t progress(size_t result, size_t read, size_t written) {
    return ZSTD_isError(result) ? (int64_t) result : (int64_t) ((uint64_t) read << 32 | (uint64_t) written);
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeCreateCompressor)(
        void *env, void *cls, int32_t level, int32_t windowLog) {
    (void) env;
    (void) cls;
    ZSTD_CCtx *cctx = ZSTD_createCCtx();
    if (cctx != NULL && (ZSTD_isError(ZSTD_CCtx_setParameter(cctx, ZSTD_c_compressionLevel, level))
            || ZSTD_isError(ZSTD_CCtx_setParameter(cctx, ZSTD_c_windowLog, windowLog)))) {
        ZSTD_freeCCtx(cctx);
        cctx = NULL;
    }
    return (int64_t) (intptr_t) cctx;
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeCreateDecompressor)(
        void *env, void *cls, int32_t maxWindowLog) {
    (void) env;
    (void) cls;
    ZSTD_DCtx *dctx = ZSTD_createDCtx();
    if (dctx != NULL && ZSTD_isError(ZSTD_DCtx_setParameter(dctx, ZSTD_d_windowLogMax, maxWindowLog))) {
        ZSTD_freeDCtx(dctx);
        dctx = NULL;
    }
    return (int64_t) (intptr_t) dctx;
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeCompressorSize)(void *env, void *cls, int64_t cctx) {
    (void) env;
    (void) cls;
    return (int64_t) ZSTD_sizeof_CCtx(AS_PTR(const ZSTD_CCtx *, cctx));
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeDecompressorSize)(void *env, void *cls, int64_t dctx) {
    (void) env;
    (void) cls;
    return (int64_t) ZSTD_sizeof_DCtx(AS_PTR(const ZSTD_DCtx *, dctx));
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeCompress)(
        void *env, void *cls, int64_t cctx, void *src, int32_t srcOffset, int32_t srcSize,
        void *dst, int32_t dstOffset, int32_t dstCapacity) {
    (void) cls;
    uint8_t *from = address(env, src), *to = address(env, dst);
    if (from == NULL || to == NULL) {
        return NO_BUFFER;
    }
    ZSTD_inBuffer in = { from + srcOffset, (size_t) srcSize, 0 };
    ZSTD_outBuffer out = { to + dstOffset, (size_t) dstCapacity, 0 };
    size_t left;
    do {
        left = ZSTD_compressStream2(AS_PTR(ZSTD_CCtx *, cctx), &out, &in, ZSTD_e_flush);
    } while (!ZSTD_isError(left) && left != 0 && out.pos < out.size);
    return progress(left, in.pos, out.pos);
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeDecompress)(
        void *env, void *cls, int64_t dctx, void *src, int32_t srcOffset, int32_t srcSize,
        void *dst, int32_t dstOffset, int32_t dstCapacity) {
    (void) cls;
    uint8_t *from = address(env, src), *to = address(env, dst);
    if (from == NULL || to == NULL) {
        return NO_BUFFER;
    }
    ZSTD_inBuffer in = { from + srcOffset, (size_t) srcSize, 0 };
    ZSTD_outBuffer out = { to + dstOffset, (size_t) dstCapacity, 0 };
    size_t result = 0, read, written;
    do {
        read = in.pos;
        written = out.pos;
        result = ZSTD_decompressStream(AS_PTR(ZSTD_DCtx *, dctx), &out, &in);
    } while (!ZSTD_isError(result) && out.pos < out.size && (in.pos != read || out.pos != written));
    return progress(result, in.pos, out.pos);
}
