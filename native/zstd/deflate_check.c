/* Built and run by CTest in CI: the deflate entry points round-trip a buffer at
 * every level, by address and through (fake) Java arrays, and refuse what they
 * should. No JVM: the arrays go through a stand-in JNIEnv function table. */
#include <stdio.h>
#include <string.h>
#include "celeris_deflate_jni.h"

#define JNI(name) CELERIS_DEFLATE_JNI(name)
#define ADDR(p) ((int64_t) (intptr_t) (p))

static int locked;

/* An "array" is its elements here. */
static void *CELERIS_JNICALL get_critical(void *env, void *array, uint8_t *is_copy) {
    (void) env;
    if (is_copy != NULL) *is_copy = 0;
    locked++;
    return array;
}

static void CELERIS_JNICALL release_critical(void *env, void *array, void *elements, int32_t mode) {
    (void) env;
    (void) mode;
    if (array == elements) locked--;
}

static void CELERIS_JNICALL get_region(void *env, void *array, int32_t start, int32_t size, void *elements) {
    (void) env;
    memcpy(elements, (char *) array + start, (size_t) size);
}

static void CELERIS_JNICALL set_region(void *env, void *array, int32_t start, int32_t size, void *elements) {
    (void) env;
    memcpy((char *) array + start, elements, (size_t) size);
}

int main(void) {
    static char src[600000], packed[640000], out[600000]; /* more than is locked, and than is copied in one piece */
    void *table[232] = {0};
    void **env = table;
    table[200] = (void *) get_region;
    table[208] = (void *) set_region;
    table[222] = (void *) get_critical;
    table[223] = (void *) release_critical;
    for (int i = 0; i < (int) sizeof src; i++) src[i] = (char) ((i * 7 % 61) ^ (i / 900));

    int64_t d = JNI(nativeCreateDecompressor)(&env, NULL);
    if (d == 0) return 1;
    for (int level = 1; level <= 9; level++) {
        int64_t c = JNI(nativeCreateCompressor)(&env, NULL, level);
        if (c == 0) return 2;
        for (int size = 1; size <= (int) sizeof src; size = size * 5 + 1) {
            int64_t n = JNI(nativeCompress)(&env, NULL, c, ADDR(src), size, ADDR(packed), sizeof packed);
            if (n <= 0) return 3;
            memset(out, 0, sizeof out);
            if (JNI(nativeDecompress)(&env, NULL, d, ADDR(packed), n, ADDR(out), size) != size) return 4;
            if (memcmp(src, out, (size_t) size) != 0) return 5;

            int32_t m = JNI(nativeCompressArray)(&env, NULL, c, src, 0, size, packed, 100, (int32_t) sizeof packed - 100);
            if (m != n) return 6;
            memset(out, 0, sizeof out);
            if (JNI(nativeDecompressArray)(&env, NULL, d, packed, 100, m, out, 0, size) != size) return 7;
            if (memcmp(src, out, (size_t) size) != 0) return 8;

            memset(out, 0, sizeof out);
            if (JNI(nativeDecompressToAddress)(&env, NULL, d, packed, 100, m, ADDR(out), size) != size) return 13;
            if (memcmp(src, out, (size_t) size) != 0) return 14;

            if (JNI(nativeCompress)(&env, NULL, c, ADDR(src), size, ADDR(packed), 4) != 0) return 9;
            if (size > 1 && JNI(nativeDecompressArray)(&env, NULL, d, packed, 100, m, out, 0, size - 1) != CELERIS_DEFLATE_NO_SPACE) return 10;
            if (JNI(nativeDecompressArray)(&env, NULL, d, packed, 100, m - 1, out, 0, size) >= 0) return 11; /* cut short */
            packed[100 + m - 1] ^= 1; /* the checksum */
            if (JNI(nativeDecompressArray)(&env, NULL, d, packed, 100, m, out, 0, size) != CELERIS_DEFLATE_BAD_DATA) return 12;
        }
        JNI(nativeFreeCompressor)(&env, NULL, c);
    }
    JNI(nativeFreeDecompressor)(&env, NULL, d);
    if (locked != 0) return 13;
    printf("libdeflate %d ok\n", JNI(nativeVersion)(&env, NULL));
    return 0;
}
