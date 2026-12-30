/* zstd streams for Java (see celeris_zstd_stream_jni.h). Contexts are freed with ZstdJniBinding's calls. */
#define ZSTD_STATIC_LINKING_ONLY
#include <stddef.h>
#include "zstd.h"
#include "celeris_zstd_stream_jni.h"

#define AS_PTR(type, v) ((type) (intptr_t) (v))

/* Indices in the JNIEnv function table, from the JNI specification. */
enum { GET_DIRECT_BUFFER_ADDRESS = 230, GET_DIRECT_BUFFER_CAPACITY = 231 };
/* zstd error codes (zstd_errors.h) returned for invalid JNI arguments. */
enum { GENERIC_ERROR = -1, SRC_SIZE_WRONG = -72, NO_BUFFER = -74 };

typedef void *(CELERIS_JNICALL *GetAddress)(void *env, void *buffer);
typedef int64_t (CELERIS_JNICALL *GetCapacity)(void *env, void *buffer);

static uint8_t *address(void *env, void *buffer) {
    return buffer == NULL ? NULL : ((GetAddress) (*(void ***) env)[GET_DIRECT_BUFFER_ADDRESS])(env, buffer);
}

static int64_t capacity(void *env, void *buffer) {
    return buffer == NULL ? -1 : ((GetCapacity) (*(void ***) env)[GET_DIRECT_BUFFER_CAPACITY])(env, buffer);
}

static int check_range(void *env, void *buffer, int32_t offset, int32_t size, uint8_t **ptr) {
    static uint8_t empty;
    if (offset < 0 || size < 0) {
        return SRC_SIZE_WRONG;
    }
    int64_t cap = capacity(env, buffer);
    if (cap < 0) {
        return NO_BUFFER;
    }
    if ((int64_t) offset + (int64_t) size > cap) {
        return SRC_SIZE_WRONG;
    }
    if (size == 0) {
        *ptr = &empty;
        return 0;
    }
    uint8_t *base = address(env, buffer);
    if (base == NULL) {
        return NO_BUFFER;
    }
    *ptr = base + offset;
    return 0;
}

static int64_t progress(size_t result, size_t read, size_t written) {
    return ZSTD_isError(result) ? (int64_t) result : (int64_t) ((uint64_t) read << 32 | (uint64_t) written);
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeCreateCompressor)(
        void *env, void *cls, int32_t level, int32_t windowLog) {
    (void) env;
    (void) cls;
    if (windowLog < ZSTD_WINDOWLOG_MIN || windowLog > ZSTD_WINDOWLOG_MAX) {
        return 0;
    }
    ZSTD_CCtx *cctx = ZSTD_createCCtx();
    if (cctx == NULL) {
        return 0;
    }
    int bad = ZSTD_isError(ZSTD_CCtx_setParameter(cctx, ZSTD_c_compressionLevel, level))
            || ZSTD_isError(ZSTD_CCtx_setParameter(cctx, ZSTD_c_windowLog, windowLog))
            || ZSTD_isError(ZSTD_CCtx_setParameter(cctx, ZSTD_c_checksumFlag, 0))
            || ZSTD_isError(ZSTD_CCtx_setParameter(cctx, ZSTD_c_contentSizeFlag, 0));
    if (!bad && level > 0) {
        /* Cap match tables to the window so small windows do not reserve megabytes of unused hash or chain slots. */
        ZSTD_compressionParameters cp = ZSTD_getCParams(level, 0, 0);
        if ((int) cp.hashLog > windowLog) {
            bad |= ZSTD_isError(ZSTD_CCtx_setParameter(cctx, ZSTD_c_hashLog, windowLog));
        }
        if ((int) cp.chainLog > windowLog) {
            bad |= ZSTD_isError(ZSTD_CCtx_setParameter(cctx, ZSTD_c_chainLog, windowLog));
        }
    }
    if (bad) {
        ZSTD_freeCCtx(cctx);
        return 0;
    }
    return (int64_t) (intptr_t) cctx;
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_ZSTD_STREAM_JNI(nativeCreateDecompressor)(
        void *env, void *cls, int32_t maxWindowLog) {
    (void) env;
    (void) cls;
    if (maxWindowLog < ZSTD_WINDOWLOG_MIN || maxWindowLog > ZSTD_WINDOWLOG_MAX) {
        return 0;
    }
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
    if (cctx == 0) {
        return GENERIC_ERROR;
    }
    uint8_t *from, *to;
    int err = check_range(env, src, srcOffset, srcSize, &from);
    if (err != 0) {
        return err;
    }
    err = check_range(env, dst, dstOffset, dstCapacity, &to);
    if (err != 0) {
        return err;
    }
    if (dstCapacity == 0) {
        return 0;
    }
    ZSTD_inBuffer in = { from, (size_t) srcSize, 0 };
    ZSTD_outBuffer out = { to, (size_t) dstCapacity, 0 };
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
    if (dctx == 0) {
        return GENERIC_ERROR;
    }
    uint8_t *from, *to;
    int err = check_range(env, src, srcOffset, srcSize, &from);
    if (err != 0) {
        return err;
    }
    err = check_range(env, dst, dstOffset, dstCapacity, &to);
    if (err != 0) {
        return err;
    }
    if (dstCapacity == 0) {
        return 0;
    }
    ZSTD_inBuffer in = { from, (size_t) srcSize, 0 };
    ZSTD_outBuffer out = { to, (size_t) dstCapacity, 0 };
    size_t result = 0, read, written;
    do {
        read = in.pos;
        written = out.pos;
        result = ZSTD_decompressStream(AS_PTR(ZSTD_DCtx *, dctx), &out, &in);
    } while (!ZSTD_isError(result) && in.pos < in.size && out.pos < out.size && (in.pos != read || out.pos != written));
    return progress(result, in.pos, out.pos);
}
