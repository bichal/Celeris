/* Built and run by CTest in CI: pieces of a zstd stream come back as they were, the later ones smaller for having seen the
 * earlier, through destinations that are too small too; and what is not a stream is refused. The "JVM" here is a function
 * table whose GetDirectBufferAddress takes a pointer for the buffer. */
#include <stdio.h>
#include <string.h>
#include "celeris_zstd_stream_jni.h"

#define CALL(name) CELERIS_ZSTD_STREAM_JNI(name)
#define READ(progress) ((int32_t) ((progress) >> 32))
#define WRITTEN(progress) ((int32_t) (progress))

static void *CELERIS_JNICALL same(void *env, void *buffer) {
    (void) env;
    return buffer;
}

int main(void) {
    static char src[40000], packed[45000], out[40000];
    void *table[231] = { 0 };
    table[230] = (void *) same;
    void **jvm = table;
    void *env = &jvm;
    unsigned random = 1;
    for (int i = 0; i < (int) sizeof src; i++) {
        random = random * 1103515245u + 12345u;
        src[i] = (char) (random >> 24);
    }
    int64_t cctx = CALL(nativeCreateCompressor)(env, NULL, 3, 17), dctx = CALL(nativeCreateDecompressor)(env, NULL, 17);
    if (cctx == 0 || dctx == 0) return 1;
    for (int pass = 0; pass < 3; pass++) {
        int read = 0, written = 0, room = pass == 1 ? 777 : (int) sizeof packed;
        for (int wrote = room; wrote == room;) { /* full: there may be more */
            if (written + room > (int) sizeof packed) return 2;
            int64_t c = CALL(nativeCompress)(env, NULL, cctx, src, read, (int32_t) sizeof src - read, packed, written, room);
            if (c < 0) return 3;
            read += READ(c);
            wrote = WRITTEN(c);
            written += wrote;
        }
        if (read != (int) sizeof src || (pass > 0 && written > 200)) return 4;
        memset(out, 0, sizeof out);
        int taken = 0, made = 0;
        for (room = pass == 2 ? 999 : (int) sizeof out; made < (int) sizeof out;) {
            int some = (int) sizeof out - made < room ? (int) sizeof out - made : room;
            int64_t d = CALL(nativeDecompress)(env, NULL, dctx, packed, taken, written - taken, out, made, some);
            if (d < 0 || d == 0) return 5;
            taken += READ(d);
            made += WRITTEN(d);
        }
        if (memcmp(src, out, sizeof src) != 0) return 6;
    }
    if (CALL(nativeCompressorSize)(env, NULL, cctx) <= 0 || CALL(nativeDecompressorSize)(env, NULL, dctx) <= 0) return 7;
    int64_t wide = CALL(nativeCreateCompressor)(env, NULL, 3, 20), narrow = CALL(nativeCreateDecompressor)(env, NULL, 17);
    int64_t c = CALL(nativeCompress)(env, NULL, wide, src, 0, (int32_t) sizeof src, packed, 0, (int32_t) sizeof packed);
    if (CALL(nativeDecompress)(env, NULL, narrow, packed, 0, WRITTEN(c), out, 0, (int32_t) sizeof out) >= 0) return 8; /* its window */
    if (CALL(nativeDecompress)(env, NULL, dctx, src, 0, 1000, out, 0, (int32_t) sizeof out) >= 0) return 9;
    if (CALL(nativeCreateCompressor)(env, NULL, 3, 99) != 0) return 10;
    CELERIS_JNI(nativeFreeCCtx)(env, NULL, cctx);
    CELERIS_JNI(nativeFreeCCtx)(env, NULL, wide);
    CELERIS_JNI(nativeFreeDCtx)(env, NULL, dctx);
    CELERIS_JNI(nativeFreeDCtx)(env, NULL, narrow);
    printf("zstd streams ok\n");
    return 0;
}
