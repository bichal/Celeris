/* Sections come back as they were, through a table of functions in place of a JVM's; and data that is damaged or made up, which
 * a server could send to a player, neither reads nor writes where it should not. Worth running with -fsanitize=address,undefined.
 * An argument says how many rounds of that. */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "celeris_section_coder.h"

enum { LAYER = 256, SECTION = 4096, SECTIONS = 4, LIGHT = 2048 };

typedef struct {
    int32_t length;
    uint8_t *data;
} Array;

static int thrown;
static void *table[256];
static void **env_table = table;
#define ENV ((void *) &env_table)

static int within(const Array *array, int32_t start, int32_t size) {
    if (start < 0 || size < 0 || start > array->length - size) {
        thrown = 1;
        return 0;
    }
    return 1;
}

#define REGIONS(name, type) \
    static void CELERIS_JNICALL get_##name(void *env, void *array, int32_t start, int32_t size, void *out) { \
        (void) env; \
        if (within((Array *) array, start, size)) memcpy(out, ((type *) (void *) ((Array *) array)->data) + start, (size_t) size * sizeof(type)); \
    } \
    static void CELERIS_JNICALL set_##name(void *env, void *array, int32_t start, int32_t size, const void *in) { \
        (void) env; \
        if (within((Array *) array, start, size)) memcpy(((type *) (void *) ((Array *) array)->data) + start, in, (size_t) size * sizeof(type)); \
    }
REGIONS(bytes, uint8_t)
REGIONS(chars, uint16_t)
REGIONS(ints, int32_t)

static uint8_t CELERIS_JNICALL exception_check(void *env) {
    (void) env;
    return (uint8_t) thrown;
}

static uint32_t seed = 1;

static uint32_t next(uint32_t bound) {
    seed ^= seed << 13;
    seed ^= seed >> 17;
    seed ^= seed << 5;
    return seed % bound;
}

static Array array(int32_t length, size_t each) {
    Array made = {length, (uint8_t *) calloc((size_t) length + 1, each)};
    if (made.data == NULL) {
        exit(2);
    }
    return made;
}

#define CHECK(condition) \
    do { \
        if (!(condition)) { \
            fprintf(stderr, "section_check.c:%d: %s (round %d)\n", __LINE__, #condition, round); \
            return 1; \
        } \
    } while (0)
#define CALL(name) CELERIS_SECTION_JNI(name)

int main(int count, char **arguments) {
    int rounds = count > 1 ? atoi(arguments[1]) : 300, round = 0;
    table[200] = (void *) get_bytes;
    table[201] = (void *) get_chars;
    table[208] = (void *) set_bytes;
    table[209] = (void *) set_chars;
    table[211] = (void *) set_ints;
    table[228] = (void *) exception_check;
    (void) get_ints;

    Array world = array(LAYER + SECTIONS * SECTION, 2), original = array(LAYER + SECTIONS * SECTION, 2), back = array(LAYER + SECTIONS * SECTION, 2);
    Array palette = array(256, 2), counts = array(256, 4), again = array(256, 4), light = array(LIGHT, 1), lit = array(LIGHT, 1), other = array(LIGHT, 1);
    Array packed = array(SECTION, 1);
    int64_t there = CALL(nativeCreate)(NULL, NULL, 12345), here = CALL(nativeCreate)(NULL, NULL, 12345);
    CHECK(there != 0 && here != 0);
    /* A zero initial range used to loop forever before nativeStart. */
    CHECK(CALL(nativeNumber)(ENV, NULL, there, 1, 8, 42) == 42);
    for (round = 0; round < rounds; round++) {
        uint16_t *kinds = (uint16_t *) (void *) palette.data, *blocks = (uint16_t *) (void *) world.data;
        int32_t size = 1 + (int32_t) next(round % 3 == 0 ? 256 : 12);
        int32_t bits = 4;
        while (1 << bits < size) {
            bits++;
        }
        for (int i = 0; i < size; i++) {
            kinds[i] = (uint16_t) ((i * 211 + round * 7) % 60000);
        }
        uint32_t noise = 1 + next(40);
        int32_t said[SECTIONS];
        memset(blocks, 0, LAYER * 2);
        for (int i = 0; i < SECTIONS * SECTION; i++) {
            blocks[LAYER + i] = (uint16_t) (next(noise) == 0 ? next((uint32_t) size) : (uint32_t) (i >> 9) % (uint32_t) size);
            ((uint16_t *) (void *) original.data)[LAYER + i] = kinds[blocks[LAYER + i]];
        }
        for (int i = 0; i < LIGHT; i++) {
            light.data[i] = (uint8_t) (next(noise) == 0 ? next(256) : (uint32_t) (i >> 7) * 17);
        }
        CALL(nativeStart)(ENV, NULL, there);
        for (int s = 0; s < SECTIONS; s++) {
            int32_t number = (int32_t) next(1 << 14);
            CHECK(CALL(nativeFlag)(ENV, NULL, there, 1, s, s == 2) == (s == 2));
            CHECK(CALL(nativeNumber)(ENV, NULL, there, 1, 14, number) == number);
            said[s] = number;
            int64_t hash = CALL(nativeTakeBlocks)(ENV, NULL, there, &world, LAYER + s * SECTION, &palette, size, &counts);
            CHECK(hash != 0);
            CHECK(CALL(nativeWriteBlocks)(ENV, NULL, there, &palette, size) == 0);
        }
        CALL(nativeGround)(ENV, NULL, there);
        int64_t hash = CALL(nativeTakeLight)(ENV, NULL, there, &light, 0);
        CHECK(CALL(nativeWriteLight)(ENV, NULL, there, 1, &world, LAYER) == 0);
        CHECK(CALL(nativeTakeLight)(ENV, NULL, there, &light, 0) == hash);
        CHECK(CALL(nativeWriteLight)(ENV, NULL, there, 0, &world, -1) == 0);
        /* Other light, which the other end has from elsewhere, and then the first again, which stands on it. */
        memcpy(other.data, light.data, LIGHT);
        other.data[next(LIGHT)] ^= 1;
        CHECK(CALL(nativeTakeLight)(ENV, NULL, there, &other, 0) != hash);
        CALL(nativePassLight)(ENV, NULL, there);
        CHECK(CALL(nativeTakeLight)(ENV, NULL, there, &light, 0) == hash);
        CHECK(CALL(nativeWriteLight)(ENV, NULL, there, 0, &world, -1) == 0);
        CHECK(memcmp(world.data, original.data, (size_t) world.length * 2) == 0);
        int32_t written = CALL(nativeFinish)(ENV, NULL, there);
        CHECK(written > 0);
        Array coded = array(written, 1);
        CALL(nativeTake)(ENV, NULL, there, &coded, 0);

        CHECK(CALL(nativeOpen)(ENV, NULL, here, &coded, 0, written) == 0);
        memset(back.data, 0, LAYER * 2);
        for (int s = 0; s < SECTIONS; s++) {
            CHECK(CALL(nativeFlag)(ENV, NULL, here, 0, s, 0) == (s == 2));
            CHECK(CALL(nativeNumber)(ENV, NULL, here, 0, 14, 0) == said[s]);
            CHECK(CALL(nativeReadBlocks)(ENV, NULL, here, &back, LAYER + s * SECTION, &palette, size, &again, bits, &packed, 0) == 0);
            CHECK(CALL(nativeUnpack)(ENV, NULL, &packed, 0, bits, size, &world, LAYER + s * SECTION) == 0);
            for (int i = LAYER + s * SECTION; i < LAYER + (s + 1) * SECTION; i++) {
                CHECK(kinds[blocks[i]] == ((uint16_t *) (void *) original.data)[i]);
            }
        }
        CHECK(memcmp(back.data, original.data, (size_t) back.length * 2) == 0);
        CHECK(memcmp(counts.data, again.data, (size_t) size * 4) == 0);
        CALL(nativeGround)(ENV, NULL, here);
        CHECK(CALL(nativeReadLight)(ENV, NULL, here, 1, &back, LAYER, &lit, 0) == 0);
        CHECK(memcmp(lit.data, light.data, LIGHT) == 0);
        CHECK(CALL(nativeReadLight)(ENV, NULL, here, 0, &back, -1, &lit, 0) == 0);
        CHECK(memcmp(lit.data, light.data, LIGHT) == 0);
        (void) CALL(nativeTakeLight)(ENV, NULL, here, &other, 0);
        CALL(nativePassLight)(ENV, NULL, here);
        CHECK(CALL(nativeReadLight)(ENV, NULL, here, 0, &back, -1, &lit, 0) == 0);
        CHECK(memcmp(lit.data, light.data, LIGHT) == 0);

        /* Damaged, cut short, or never written by us, for a coder that has learnt from the same. */
        int64_t victim = CALL(nativeCreate)(NULL, NULL, 12345);
        CHECK(victim != 0);
        for (int attempt = 0; attempt < 4; attempt++) {
            for (int i = 0; i < written && attempt > 0; i++) {
                if (attempt == 3 || next(50) == 0) {
                    coded.data[i] = (uint8_t) next(256);
                }
            }
            CHECK(CALL(nativeOpen)(ENV, NULL, victim, &coded, 0, attempt == 2 ? (int32_t) next((uint32_t) written) : written) == 0);
            for (int s = 0; s < SECTIONS; s++) {
                int32_t fewer = 1 + (int32_t) next((uint32_t) size);
                CALL(nativeReadBlocks)(ENV, NULL, victim, &back, LAYER + s * SECTION, &palette, fewer, &again, 4 + (int32_t) next(5), &packed, 0);
                CALL(nativeReadLight)(ENV, NULL, victim, (int32_t) next(2), &back, next(2) ? LAYER : -1, &lit, 0);
            }
            CHECK(!thrown);
        }
        /* Arguments that are out of range are refused, and the JVM's exception is on its way. */
        CHECK(CALL(nativeOpen)(ENV, NULL, victim, &coded, 1, written) != 0 && thrown);
        thrown = 0;
        CHECK(CALL(nativeReadBlocks)(ENV, NULL, victim, &back, LAYER + SECTIONS * SECTION, &palette, size, &again, bits, &packed, 0) != 0);
        thrown = 0;
        CHECK(CALL(nativeReadBlocks)(ENV, NULL, victim, &back, LAYER, &palette, 257, &again, bits, &packed, 0) != 0);
        CHECK(CALL(nativeReadBlocks)(ENV, NULL, victim, &back, LAYER, &palette, size, &again, 9, &packed, 0) != 0);
        CHECK(CALL(nativeReadLight)(ENV, NULL, victim, 2, &back, LAYER, &lit, 0) != 0);
        CALL(nativeFree)(ENV, NULL, victim);
        free(coded.data);
    }
    CALL(nativeFree)(ENV, NULL, there);
    CALL(nativeFree)(ENV, NULL, here);
    Array *all[] = {&world, &original, &back, &palette, &counts, &again, &light, &lit, &other, &packed};
    for (size_t i = 0; i < sizeof all / sizeof *all; i++) {
        free(all[i]->data);
    }
    printf("%d rounds of sections\n", rounds);
    return 0;
}
