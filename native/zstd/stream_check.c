/* Built and run by CTest in CI: pieces of a zstd stream come back as they were, the later ones smaller for having seen the
 * earlier, through destinations that are too small too; and what is not a stream, or breaks bounds, is refused. The "JVM"
 * here is a function table whose GetDirectBufferAddress and GetDirectBufferCapacity read a tiny fake buffer header. */
#include <stdio.h>
#include <string.h>
#include "celeris_zstd_stream_jni.h"

#define CALL(name) CELERIS_ZSTD_STREAM_JNI(name)
#define READ(progress) ((int32_t) ((progress) >> 32))
#define WRITTEN(progress) ((int32_t) (progress))

typedef struct {
    void *data;
    int64_t capacity;
} FakeBuffer;

static void *CELERIS_JNICALL buf_address(void *env, void *buffer) {
    (void) env;
    return ((FakeBuffer *) buffer)->data;
}

static int64_t CELERIS_JNICALL buf_capacity(void *env, void *buffer) {
    (void) env;
    return ((FakeBuffer *) buffer)->capacity;
}

int main(void) {
    static char src[40000], packed[45000], out[40000];
    FakeBuffer src_buf = { src, (int64_t) sizeof src };
    FakeBuffer packed_buf = { packed, (int64_t) sizeof packed };
    FakeBuffer out_buf = { out, (int64_t) sizeof out };
    FakeBuffer zero_buf = { NULL, 0 };
    FakeBuffer non_direct = { NULL, -1 };

    void *table[232] = { 0 };
    table[230] = (void *) buf_address;
    table[231] = (void *) buf_capacity;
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
            int64_t c = CALL(nativeCompress)(env, NULL, cctx, &src_buf, read, (int32_t) sizeof src - read, &packed_buf, written, room);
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
            int64_t d = CALL(nativeDecompress)(env, NULL, dctx, &packed_buf, taken, written - taken, &out_buf, made, some);
            if (d < 0 || d == 0) return 5;
            taken += READ(d);
            made += WRITTEN(d);
        }
        if (memcmp(src, out, sizeof src) != 0) return 6;
    }
    if (CALL(nativeCompressorSize)(env, NULL, cctx) <= 0 || CALL(nativeDecompressorSize)(env, NULL, dctx) <= 0) return 7;

    /* Window limit is refused before memory is reserved for it. */
    int64_t wide = CALL(nativeCreateCompressor)(env, NULL, 3, 20), narrow = CALL(nativeCreateDecompressor)(env, NULL, 17);
    int64_t narrow_before = CALL(nativeDecompressorSize)(env, NULL, narrow);
    int64_t c = CALL(nativeCompress)(env, NULL, wide, &src_buf, 0, (int32_t) sizeof src, &packed_buf, 0, (int32_t) sizeof packed);
    if (CALL(nativeDecompress)(env, NULL, narrow, &packed_buf, 0, WRITTEN(c), &out_buf, 0, (int32_t) sizeof out) >= 0) return 8;
    if (CALL(nativeDecompressorSize)(env, NULL, narrow) != narrow_before) return 9;

    /* Damaged input and bad creation parameters (including 0, which zstd would map to a default). */
    if (CALL(nativeDecompress)(env, NULL, dctx, &src_buf, 0, 1000, &out_buf, 0, (int32_t) sizeof out) >= 0) return 10;
    if (CALL(nativeCreateCompressor)(env, NULL, 3, 99) != 0) return 11;
    if (CALL(nativeCreateCompressor)(env, NULL, 3, 0) != 0) return 12;
    if (CALL(nativeCreateDecompressor)(env, NULL, 0) != 0) return 13;

    /* Null contexts, non-direct buffers, negative or out-of-range slices are refused safely. */
    if (CALL(nativeCompress)(env, NULL, 0, &src_buf, 0, 10, &packed_buf, 0, 100) >= 0) return 14;
    if (CALL(nativeDecompress)(env, NULL, 0, &packed_buf, 0, 10, &out_buf, 0, 100) >= 0) return 15;
    if (CALL(nativeCompress)(env, NULL, cctx, &non_direct, 0, 10, &packed_buf, 0, 100) >= 0) return 16;
    if (CALL(nativeCompress)(env, NULL, cctx, &src_buf, -1, 10, &packed_buf, 0, 100) >= 0) return 17;
    if (CALL(nativeCompress)(env, NULL, cctx, &src_buf, 0, (int32_t) sizeof src + 1, &packed_buf, 0, 100) >= 0) return 18;
    if (CALL(nativeCompress)(env, NULL, cctx, &src_buf, (int32_t) sizeof src, 1, &packed_buf, 0, 100) >= 0) return 19;
    if (CALL(nativeDecompress)(env, NULL, narrow, &packed_buf, 0, 10, &out_buf, 0, -5) >= 0) return 20;

    /* Zero-length direct buffers (even with NULL address) and repeated zero-capacity dst calls do not error. */
    for (int i = 0; i < 20; i++) {
        if (CALL(nativeCompress)(env, NULL, cctx, &zero_buf, 0, 0, &zero_buf, 0, 0) != 0) return 21;
        if (CALL(nativeDecompress)(env, NULL, narrow, &packed_buf, 0, 10, &zero_buf, 0, 0) != 0) return 22;
    }

    /* Small-window compressor caps hash/chain tables to the window instead of reserving megabytes. */
    int64_t small = CALL(nativeCreateCompressor)(env, NULL, 6, 15);
    if (small == 0) return 23;
    if (CALL(nativeCompress)(env, NULL, small, &src_buf, 0, 1000, &packed_buf, 0, (int32_t) sizeof packed) < 0) return 24;
    if (CALL(nativeCompressorSize)(env, NULL, small) > 512 * 1024) return 25;

    CELERIS_JNI(nativeFreeCCtx)(env, NULL, cctx);
    CELERIS_JNI(nativeFreeCCtx)(env, NULL, wide);
    CELERIS_JNI(nativeFreeCCtx)(env, NULL, small);
    CELERIS_JNI(nativeFreeDCtx)(env, NULL, dctx);
    CELERIS_JNI(nativeFreeDCtx)(env, NULL, narrow);
    printf("zstd streams ok\n");
    return 0;
}
