/* Built and run by CTest in CI: the freshly built library loads, reports the
 * pinned release, round-trips a buffer, and its JNI entry points (called here
 * directly, with no JVM: they never touch JNIEnv) do the same through reused
 * contexts. */
#include <stdio.h>
#include <string.h>
#include "zstd.h"
#include "celeris_zstd_jni.h"

static int jni_round_trips(const char *src, size_t n) {
    char packed[8192], out[4096];
    int64_t cctx = CELERIS_JNI(nativeCreateCCtx)(NULL, NULL);
    int64_t dctx = CELERIS_JNI(nativeCreateDCtx)(NULL, NULL);
    if (cctx == 0 || dctx == 0) return 4;
    /* Twice per context: the second pass proves a context is reusable. */
    for (int pass = 0; pass < 2; pass++) {
        int64_t c = CELERIS_JNI(nativeCompressCCtx)(NULL, NULL, cctx,
                (int64_t) (intptr_t) packed, (int64_t) sizeof packed,
                (int64_t) (intptr_t) src, (int64_t) n, 3);
        if (c <= 0) return 5;
        memset(out, 0, sizeof out);
        int64_t d = CELERIS_JNI(nativeDecompressDCtx)(NULL, NULL, dctx,
                (int64_t) (intptr_t) out, (int64_t) sizeof out,
                (int64_t) (intptr_t) packed, c);
        if (d != (int64_t) n || memcmp(src, out, n) != 0) return 6;
    }
    /* Errors cross as (size_t)-code, i.e. a negative jlong. */
    int64_t bad = CELERIS_JNI(nativeDecompressDCtx)(NULL, NULL, dctx,
            (int64_t) (intptr_t) out, (int64_t) sizeof out, (int64_t) (intptr_t) src, (int64_t) 16);
    if (bad >= 0) return 7;
    CELERIS_JNI(nativeFreeCCtx)(NULL, NULL, cctx);
    CELERIS_JNI(nativeFreeDCtx)(NULL, NULL, dctx);
    if ((unsigned) CELERIS_JNI(nativeVersionNumber)(NULL, NULL) != ZSTD_versionNumber()) return 8;
    return 0;
}

/* The calls Java looks up by name in the library (ZstdFfmBinding), which exports no others. */
static int ffm_round_trips(const char *src, size_t n) {
    char packed[8192], out[4096];
    ZSTD_CCtx *cctx = ZSTD_createCCtx();
    ZSTD_DCtx *dctx = ZSTD_createDCtx();
    if (cctx == NULL || dctx == NULL) return 9;
    for (int level = 1; level <= 22; level++) {
        size_t c = ZSTD_compressCCtx(cctx, packed, sizeof packed, src, n, level);
        if (c == 0 || c > sizeof packed) return 2;
        size_t d = ZSTD_decompressDCtx(dctx, out, sizeof out, packed, c);
        if (d != n || memcmp(src, out, n) != 0) return 3;
    }
    ZSTD_freeCCtx(cctx);
    ZSTD_freeDCtx(dctx);
    return 0;
}

int main(int argc, char **argv) {
    unsigned major = 0, minor = 0, patch = 0, version = ZSTD_versionNumber();
    const char *expected = argc > 1 ? argv[1] : ZSTD_VERSION_STRING;
    if (sscanf(expected, "%u.%u.%u", &major, &minor, &patch) != 3 || version != major * 10000 + minor * 100 + patch) {
        fprintf(stderr, "libzstd %u, expected %s\n", version, expected);
        return 1;
    }
    char src[4096];
    for (int i = 0; i < (int) sizeof src; i++) src[i] = (char) (i * 7 % 61);
    int step = ffm_round_trips(src, sizeof src);
    if (step == 0) step = jni_round_trips(src, sizeof src);
    if (step != 0) {
        fprintf(stderr, "libzstd %s failed (step %d)\n", expected, step);
        return step;
    }
    printf("libzstd %s ok, by name and through JNI\n", expected);
    return 0;
}
