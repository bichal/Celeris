/* See celeris_section_coder.h. One template codes for both ends, so that they cannot part. No exceptions, no RTTI and nothing of
 * the C++ library: the shared library must not depend on the player's. */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "celeris_section_coder.h"

#if defined(_MSC_VER)
#include <intrin.h>
#define CELERIS_NOINLINE __declspec(noinline)
#define CELERIS_INLINE __forceinline
#else
#define CELERIS_NOINLINE __attribute__((noinline))
#define CELERIS_INLINE inline __attribute__((always_inline))
#endif

namespace {

enum : int { ROW = 16, LAYER = 256, SECTION = 4096, WITH_BELOW = LAYER + SECTION, LIGHT_BYTES = 2048 };
enum : int { SEEN_LOG = 15, PICKS_LOG = 15, LIGHT_LOG = 14, NAMED = 30, MOST_KINDS = 1 << 16, MOST_IN = 8 << 20, FLAGS = 16 };

const uint8_t BIT_RATE[16] = {1, 2, 2, 3, 3, 3, 4, 4, 4, 4, 4, 5, 5, 5, 5, 5};
const uint8_t RATE[16] = {1, 2, 2, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 5, 5, 5};

struct Coder {
    /* Both ends: what comes next lies in `range` numbers from `low` on (writing), or is `value` (reading). */
    uint32_t range, value;
    uint64_t low;
    /* Writing. */
    uint8_t *out;
    size_t capacity, size, holding;
    uint8_t held;
    bool failed;
    /* Reading. */
    uint8_t *in;
    size_t in_capacity, at, end;

    uint64_t seen[1 << SEEN_LOG];
    uint16_t picks[1 << PICKS_LOG];
    uint16_t rows[128];
    uint32_t light_seen[1 << LIGHT_LOG];
    uint16_t light_sections[4], light_rows[512], light_values[1 << 12];
    uint16_t flags[FLAGS];
    uint64_t seed;

    /* The section in hand, over its layer below. */
    uint16_t blocks[WITH_BELOW];
    uint8_t light[WITH_BELOW];
    /* By the number of a block, so that any fits. The system only gives memory for the pages that are used. */
    uint32_t picked[MOST_KINDS];
    uint8_t place_of[MOST_KINDS];
};

void fill(uint16_t *table, int size, int likely) {
    for (int i = 0; i < size; i++) {
        table[i] = (uint16_t) (likely << 4);
    }
}

CELERIS_INLINE uint32_t clamp(uint32_t value, uint32_t least, uint32_t most) {
    return value < least ? least : value > most ? most : value;
}

CELERIS_INLINE uint32_t hash(uint32_t a, uint32_t b) {
    uint32_t mixed = (a * 0x9E3779B1u + b) * 0x85EBCA6Bu;
    return mixed ^ mixed >> 15;
}

CELERIS_INLINE int highest_bit(uint32_t value) {
#if defined(_MSC_VER)
    unsigned long index;
    _BitScanReverse(&index, value);
    return (int) index;
#else
    return 31 - __builtin_clz(value);
#endif
}

CELERIS_INLINE uint64_t rotate(uint64_t value, int by) {
    return value << by | value >> (64 - by);
}

/* Never 0. Four lanes, as many as a processor multiplies at once. size: a multiple of 32. */
uint64_t hash_of(const void *data, size_t size, uint64_t seed) {
    const uint64_t P1 = 0x9E3779B185EBCA87u, P2 = 0xC2B2AE3D27D4EB4Fu;
    uint64_t lane[4] = {seed + P1, seed ^ P2, seed - P1, rotate(seed, 32) + P2};
    const uint8_t *at = (const uint8_t *) data;
    for (size_t i = 0; i < size; i += 32) {
        for (int j = 0; j < 4; j++) {
            uint64_t word;
            memcpy(&word, at + i + 8 * (size_t) j, 8);
            lane[j] = rotate(lane[j] + word * P2, 31) * P1;
        }
    }
    uint64_t all = seed;
    for (int j = 0; j < 4; j++) {
        all = (all ^ (lane[j] ^ lane[j] >> 32) * P2) * P1;
        all ^= all >> 29;
    }
    all *= P2;
    all ^= all >> 32;
    return all == 0 ? 1 : all;
}

/* A byte is held back until it is known whether a carry still reaches it. */
CELERIS_NOINLINE uint64_t shift(Coder *c, uint64_t low) {
    if (low < 0xFF000000u || low > 0xFFFFFFFFu) {
        uint8_t carry = (uint8_t) (low >> 32), next = c->held;
        if (c->size + c->holding > c->capacity && !c->failed) {
            size_t more = c->capacity ? c->capacity * 2 : 4096;
            if (more < c->size + c->holding) {
                more = c->size + c->holding;
            }
            uint8_t *larger = (uint8_t *) realloc(c->out, more);
            if (larger == NULL) {
                c->failed = true;
            } else {
                c->out = larger;
                c->capacity = more;
            }
        }
        for (; c->holding != 0; c->holding--) {
            if (!c->failed) {
                c->out[c->size++] = (uint8_t) (next + carry);
            }
            next = 0xFF;
        }
        c->held = (uint8_t) (low >> 24);
    }
    c->holding++;
    return (low & 0x00FFFFFFu) << 8;
}

/* One end, with what changes at every step in registers. */
template<bool WRITES>
struct End {
    Coder *const c;
    uint32_t range, value;
    uint64_t low;

    explicit CELERIS_INLINE End(Coder *coder) : c(coder), range(coder->range), value(coder->value), low(coder->low) {
    }

    CELERIS_INLINE void done() {
        c->range = range;
        c->value = value;
        c->low = low;
    }

    CELERIS_INLINE uint32_t next() {
        return c->at < c->end ? c->in[c->at++] : 0u;
    }

    /* likely: of 65536, that it is yes. */
    CELERIS_INLINE bool code(uint32_t likely, bool bit) {
        uint32_t bound = (range >> 16) * likely;
        if (!WRITES) {
            bit = value < bound;
        }
        uint32_t skip = bit ? 0 : bound;
        range = bit ? bound : range - bound;
        if (WRITES) {
            low += skip;
        } else {
            value -= skip;
        }
        while (range < 1u << 24) {
            range <<= 8;
            if (WRITES) {
                low = shift(c, low);
            } else {
                value = value << 8 | next();
            }
        }
        return bit;
    }

    CELERIS_INLINE bool code(uint16_t *entry, bool bit) {
        uint32_t count = *entry & 15u, likely = *entry >> 4;
        bit = code(clamp(likely, 8, 4088) << 4, bit);
        uint32_t rate = BIT_RATE[count];
        likely = bit ? likely + ((4095u - likely) >> rate) : likely - (likely >> rate);
        *entry = (uint16_t) (likely << 4 | (count < 15 ? count + 1 : count));
        return bit;
    }
};

template<bool WRITES>
int32_t number(Coder *c, int32_t bits, uint32_t value) {
    End<WRITES> end(c);
    uint32_t read = 0;
    for (int bit = (bits < 31 ? bits : 31) - 1; bit >= 0; bit--) {
        read = read << 1 | (end.code(32768u, (value >> bit & 1u) != 0) ? 1u : 0u);
    }
    end.done();
    return (int32_t) read;
}

/* What is known about a row before it is read: how the one below it was, and those around. */
template<typename T>
CELERIS_INLINE int surroundings(const uint8_t *state, const T *v, int start, int row, bool first) {
    int below = start - LAYER;
    return state[row] | (first ? 0 : state[row + ROW - 1]) << 2 | (v[below] == v[below + 15] ? 1 << 4 : 0)
            | (!first && v[start - ROW] == v[below - ROW] ? 1 << 5 : 0) | (!first && v[start - 1] == v[below - 1] ? 1 << 6 : 0);
}

void sort_palette(const Coder *c, uint16_t *order, const uint16_t *palette, int size) {
    /* Those that were picked most come first. */
    for (int i = 0; i < size; i++) {
        uint16_t block = palette[i];
        uint32_t often = c->picked[block];
        int j = i;
        for (; j > 0; j--) {
            uint32_t before = c->picked[order[j - 1]];
            if (before > often || (before == often && order[j - 1] < block)) {
                break;
            }
            order[j] = order[j - 1];
        }
        order[j] = block;
    }
}

template<bool WRITES>
void code_blocks(Coder *c, const uint16_t *palette, int size) {
    uint16_t *const v = c->blocks;
    uint16_t order[256];
    bool sorted = false;
    uint8_t state[ROW + LAYER] = {0};
    End<WRITES> end(c);
    for (int row = 0; row < LAYER; row++) {
        const int start = LAYER + row * ROW, below = start - LAYER;
        const bool first = (row & 15) == 0, last = (row & 15) == 15;
        bool same = WRITES && memcmp(v + start, v + below, ROW * sizeof *v) == 0;
        if (end.code(&c->rows[surroundings(state, v, start, row, first)], same)) {
            if (!WRITES) {
                memcpy(v + start, v + below, ROW * sizeof *v);
            }
            state[row + ROW] = 3;
            continue;
        }
        state[row + ROW] = 1;
        uint32_t west = first ? v[below] : v[start - ROW];
        /* The writer knows every neighbour already. Let the hashes run ahead of the range coder. */
        auto context = [&](int at, uint32_t left, uint32_t north, uint32_t down) {
            bool flat = (at == start + ROW - 1 || v[at - LAYER + 1] == down) & (last || v[at - LAYER + ROW] == down);
            return (uint16_t) (hash(hash(left, north), down * 2 + flat) >> (32 - SEEN_LOG));
        };
        uint16_t contexts[ROW];
        if (WRITES) {
            for (int i = 0; i < ROW; i++) {
                int at = start + i;
                uint32_t left = i == 0 ? west : v[at - 1], north = first ? left : v[at - ROW], down = v[at - LAYER];
                contexts[i] = context(at, left, north, down);
            }
        }
        for (int at = start; at < start + ROW; at++) {
            const uint32_t down = v[at - LAYER], north = first ? west : v[at - ROW];
            uint64_t *slot = &c->seen[WRITES ? contexts[at - start] : context(at, west, north, down)];
            uint64_t entry = *slot;
            uint32_t value = WRITES ? v[at] + 1u : 0u;
            uint32_t one = (uint32_t) entry & 0xFFFFu, likely = (uint32_t) (entry >> 32) & 0xFFFFu, count = (uint32_t) (entry >> 60);
            if (one == 0) {
                one = down + 1;
            }
            if (end.code(clamp(likely, 48, 65488), value == one)) {
                value = one;
                likely += (65535u - likely) >> RATE[count];
                entry = (entry & 0x0FFF0000FFFF0000u) | one;
            } else {
                uint32_t other = (uint32_t) entry >> 16, second = (uint32_t) (entry >> 48) & 0xFFFu;
                if (other == 0 || other == one) {
                    other = west + 1 != one ? west + 1 : north + 1 != one ? north + 1 : down + 1;
                }
                if (end.code(clamp(second, 16, 4080) << 4, value == other)) {
                    value = other;
                    second += (4095u - second) >> 4;
                } else {
                    second -= second >> 4;
                    /* Picks change only after the first miss. Solid sections never need the order. */
                    if (!sorted) {
                        sort_palette(c, order, palette, size);
                        sorted = true;
                    }
                    const uint32_t context = hash(down, west);
                    uint32_t found = 0;
                    for (int i = 0, asked = 0; i < size && asked < NAMED; i++) {
                        uint32_t name = order[i] + 1u;
                        if (name == one || name == other) {
                            continue;
                        }
                        asked++;
                        if (end.code(&c->picks[hash(name, context) >> (32 - PICKS_LOG)], name == value)) {
                            found = name;
                            break;
                        }
                    }
                    if (found == 0) {
                        uint32_t place = WRITES ? c->place_of[(value - 1) & 0xFFFF] : 0u, read = 0;
                        for (int bit = size > 2 ? highest_bit((uint32_t) size - 1) : 0; bit >= 0; bit--) {
                            read = read << 1 | (end.code(32768u, (place >> bit & 1u) != 0) ? 1u : 0u);
                        }
                        found = palette[read < (uint32_t) size ? read : 0] + 1u;
                    }
                    value = found;
                    c->picked[found - 1]++;
                }
                likely -= likely >> RATE[count];
                entry = (uint64_t) second << 48 | (uint64_t) one << 16 | value;
            }
            *slot = entry | (uint64_t) likely << 32 | (uint64_t) (count < 15 ? count + 1 : count) << 60;
            west = (value - 1) & 0xFFFFu;
            if (!WRITES) {
                v[at] = (uint16_t) west;
            }
        }
    }
    end.done();
}

template<bool WRITES>
void code_light(Coder *c, uint32_t sky, bool has_blocks) {
    uint8_t *const v = c->light;
    const uint16_t *const blocks = c->blocks;
    End<WRITES> end(c);
    bool even = WRITES && memcmp(v + LAYER, v, SECTION) == 0;
    if (end.code(&c->light_sections[sky << 1 | (has_blocks ? 0u : 1u)], even)) {
        if (!WRITES) {
            for (int at = LAYER; at < WITH_BELOW; at += LAYER) {
                memcpy(v + at, v, LAYER);
            }
        }
        end.done();
        return;
    }
    uint8_t state[ROW + LAYER] = {0};
    for (int row = 0; row < LAYER; row++) {
        const int start = LAYER + row * ROW, below = start - LAYER;
        const bool first = (row & 15) == 0;
        const bool built = has_blocks && memcmp(blocks + start, blocks + below, ROW * sizeof *blocks) != 0;
        const int context = surroundings(state, v, start, row, first) | (built ? 1 << 7 : 0) | (int) sky << 8;
        bool same = WRITES && memcmp(v + start, v + below, ROW) == 0;
        if (end.code(&c->light_rows[context], same)) {
            if (!WRITES) {
                memcpy(v + start, v + below, ROW);
            }
            state[row + ROW] = 3;
            continue;
        }
        state[row + ROW] = 1;
        uint32_t west = first ? v[below] : v[start - ROW];
        for (int at = start; at < start + ROW; at++) {
            const uint32_t down = v[at - LAYER], north = first ? west : v[at - ROW];
            uint32_t *slot = &c->light_seen[hash(west | north << 4 | down << 8 | sky << 12, has_blocks ? blocks[at] : 0xFFFFu) >> (32 - LIGHT_LOG)];
            uint32_t entry = *slot, value = WRITES ? v[at] + 1u : 0u;
            uint32_t one = entry & 31u, other = entry >> 5 & 31u, likely = entry >> 10 & 0xFFFu, second = entry >> 22;
            if (one == 0) {
                one = down + 1;
            }
            if (end.code(clamp(likely, 8, 4088) << 4, value == one)) {
                value = one;
                likely += (4095u - likely) >> 4;
            } else {
                if (other == 0 || other == one) {
                    other = west + 1 != one ? west + 1 : north + 1 != one ? north + 1 : one == 1 ? 2 : 1;
                }
                likely -= likely >> 3;
                if (end.code(clamp(second, 16, 1008) << 6, value == other)) {
                    value = other;
                    second += (1023u - second) >> 3;
                } else {
                    second -= second >> 3;
                    uint32_t node = 1;
                    for (int bit = 3; bit >= 0; bit--) {
                        node = node << 1 | (end.code(&c->light_values[(down << 4 | west) << 4 | node], ((value - 1) >> bit & 1u) != 0) ? 1u : 0u);
                    }
                    value = (node & 15u) + 1;
                }
                other = one;
            }
            *slot = value | other << 5 | likely << 10 | second << 22;
            west = value - 1;
            if (!WRITES) {
                v[at] = (uint8_t) west;
            }
        }
    }
    end.done();
}

/* The places of a section from how the game packs them. False if one is not below size, or if there is something in between. */
template<int BITS>
bool unpack(const uint8_t *in, uint32_t size, uint16_t *out) {
    enum : int { EACH = 64 / BITS, WORDS = SECTION / EACH, LEFT = SECTION % EACH };
    const uint64_t mask = (1u << BITS) - 1;
    uint64_t between = 0;
    for (int word = 0; word <= WORDS; word++, in += 8, out += EACH) {
        const int here = word < WORDS ? (int) EACH : (int) LEFT;
        if (here == 0) {
            break;
        }
        uint64_t packed = 0;
        for (int i = 0; i < 8; i++) {
            packed = packed << 8 | in[i];
        }
        if (word < WORDS) {
            for (int i = 0; i < EACH; i++) {
                out[i] = (uint16_t) (packed >> (i * BITS) & mask);
            }
        } else {
            for (int i = 0; i < here; i++) {
                out[i] = (uint16_t) (packed >> (i * BITS) & mask);
            }
        }
        between |= here * BITS < 64 ? packed >> (here * BITS) : 0;
    }
    out -= WORDS * EACH + (LEFT != 0 ? (int) EACH : 0);
    uint16_t most = 0;
    for (int i = 0; i < SECTION; i++) {
        most = out[i] > most ? out[i] : most;
    }
    return between == 0 && most < size;
}

/* The places of a section, packed as the game does. False if a block is not in the palette. */
template<int BITS>
bool pack(const Coder *c, const uint16_t *palette, uint32_t size, uint32_t counts[256], uint8_t *out) {
    enum : int { EACH = 64 / BITS };
    uint32_t some[4][256] = {{0}};
    bool good = true;
    for (int at = LAYER; at < WITH_BELOW; at += EACH, out += 8) {
        uint64_t packed = 0;
        const int left = WITH_BELOW - at, here = left < EACH ? left : (int) EACH;
        /* Solid words need only one palette lookup. */
        if ((BITS == 4 || BITS == 8) && memcmp(c->blocks + at, c->blocks + at + 1, (EACH - 1) * sizeof(uint16_t)) == 0) {
            uint16_t block = c->blocks[at];
            uint32_t place = c->place_of[block];
            good &= (place < size) & (palette[place] == block);
            some[0][place] += EACH;
            packed = place * (UINT64_MAX / ((1u << BITS) - 1));
        } else {
            for (int i = 0; i < here; i++) {
                uint16_t block = c->blocks[at + i];
                uint32_t place = c->place_of[block];
                good &= (place < size) & (palette[place] == block);
                some[i & 3][place]++;
                packed |= (uint64_t) place << (i * BITS);
            }
        }
        for (int i = 0; i < 8; i++) {
            out[i] = (uint8_t) (packed >> (56 - 8 * i));
        }
    }
    for (uint32_t i = 0; i < (uint32_t) size; i++) {
        counts[i] = some[0][i] + some[1][i] + some[2][i] + some[3][i];
    }
    return good;
}

/* Indices in the JNIEnv function table, from the JNI specification. */
enum : int { GET_BYTES = 200, GET_CHARS = 201, SET_BYTES = 208, SET_CHARS = 209, SET_INTS = 211, EXCEPTION_CHECK = 228 };

typedef void (CELERIS_JNICALL *Region)(void *env, void *array, int32_t start, int32_t size, void *data);
typedef uint8_t (CELERIS_JNICALL *Check)(void *env);

/* False, with an ArrayIndexOutOfBoundsException on its way, if it is not within the array. */
bool region(void *env, int which, void *array, int32_t start, int32_t size, void *data) {
    void **table = *(void ***) env;
    ((Region) table[which])(env, array, start, size, data);
    return !((Check) table[EXCEPTION_CHECK])(env);
}

bool palette_of(void *env, Coder *c, void *array, int32_t size, uint16_t palette[256]) {
    if (size < 1 || size > 256 || !region(env, GET_CHARS, array, 0, size, palette)) {
        return false;
    }
    memset(palette + size, 0, (256 - (size_t) size) * sizeof *palette);
    for (int i = 0; i < size; i++) {
        c->place_of[palette[i]] = (uint8_t) i;
    }
    return true;
}

template<bool WRITES>
int32_t light_section(void *env, Coder *c, int32_t sky, void *world, int32_t from) {
    if ((sky & ~1) != 0 || (from >= 0 && !region(env, GET_CHARS, world, from - LAYER, WITH_BELOW, c->blocks))) {
        return -1;
    }
    code_light<WRITES>(c, (uint32_t) sky, from >= 0);
    return 0;
}

/* The next section stands on this one. */
void up(Coder *c) {
    memcpy(c->light, c->light + SECTION, LAYER);
}

Coder *of(int64_t coder) {
    return (Coder *) (intptr_t) coder;
}

} // namespace

extern "C" {

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeCreate)(void *, void *, int64_t seed) {
    Coder *c = (Coder *) calloc(1, sizeof(Coder));
    if (c == NULL) {
        return 0;
    }
    for (int i = 0; i < 1 << SEEN_LOG; i++) {
        c->seen[i] = (uint64_t) 1 << 47 | (uint64_t) 2048 << 48;
    }
    for (int i = 0; i < 1 << LIGHT_LOG; i++) {
        c->light_seen[i] = 2048u << 10 | 512u << 22;
    }
    /* Even an out-of-order call must be able to normalize the range. */
    c->range = 0xFFFFFFFFu;
    c->seed = (uint64_t) seed;
    fill(c->flags, FLAGS, 2048);
    fill(c->picks, 1 << PICKS_LOG, 375);
    fill(c->rows, 128, 2048);
    fill(c->light_sections, 4, 2048);
    fill(c->light_rows, 512, 2048);
    fill(c->light_values, 1 << 12, 2048);
    return (int64_t) (intptr_t) c;
}

CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_SECTION_JNI(nativeFree)(void *, void *, int64_t coder) {
    Coder *c = of(coder);
    if (c != NULL) {
        free(c->out);
        free(c->in);
        free(c);
    }
}

CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_SECTION_JNI(nativeStart)(void *, void *, int64_t coder) {
    Coder *c = of(coder);
    c->range = 0xFFFFFFFFu;
    c->low = 0;
    c->size = 0;
    c->held = 0;
    c->holding = 1;
    c->failed = false;
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeOpen)(
        void *env, void *, int64_t coder, void *in, int32_t from, int32_t size) {
    Coder *c = of(coder);
    c->at = c->end = 0;
    if (size < 0 || size > MOST_IN) {
        return -1;
    }
    if ((size_t) size > c->in_capacity) {
        uint8_t *larger = (uint8_t *) realloc(c->in, (size_t) size);
        if (larger == NULL) {
            return -1;
        }
        c->in = larger;
        c->in_capacity = (size_t) size;
    }
    if (size > 0 && !region(env, GET_BYTES, in, from, size, c->in)) {
        return -1;
    }
    c->end = (size_t) size;
    c->at = size > 0 ? 1 : 0; /* the first byte written is always 0 */
    c->range = 0xFFFFFFFFu;
    c->value = 0;
    for (int i = 0; i < 4; i++) {
        c->value = c->value << 8 | (c->at < c->end ? c->in[c->at++] : 0u);
    }
    return 0;
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeFinish)(void *, void *, int64_t coder) {
    Coder *c = of(coder);
    for (int i = 0; i < 5; i++) {
        c->low = shift(c, c->low);
    }
    /* Zeros are read after the end. */
    while (c->size > 0 && c->out[c->size - 1] == 0) {
        c->size--;
    }
    return c->failed || c->size > INT32_MAX ? -1 : (int32_t) c->size;
}

CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_SECTION_JNI(nativeTake)(void *env, void *, int64_t coder, void *out, int32_t at) {
    Coder *c = of(coder);
    if (c->size > 0) {
        region(env, SET_BYTES, out, at, (int32_t) c->size, c->out);
    }
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeFlag)(
        void *, void *, int64_t coder, int32_t writes, int32_t context, int32_t value) {
    Coder *c = of(coder);
    uint16_t *flag = &c->flags[context & (FLAGS - 1)];
    bool is;
    if (writes) {
        End<true> end(c);
        is = end.code(flag, value != 0);
        end.done();
    } else {
        End<false> end(c);
        is = end.code(flag, false);
        end.done();
    }
    return is ? 1 : 0;
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeNumber)(
        void *, void *, int64_t coder, int32_t writes, int32_t bits, int32_t value) {
    return writes ? number<true>(of(coder), bits, (uint32_t) value) : number<false>(of(coder), bits, 0);
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeUnpack)(
        void *env, void *, void *in, int32_t at, int32_t bits, int32_t size, void *world, int32_t from) {
    uint8_t packed[SECTION];
    uint16_t places[SECTION + 16];
    if (bits < 4 || bits > 8 || size < 1) {
        return -1;
    }
    const int each = 64 / bits, bytes = (SECTION + each - 1) / each * 8;
    if (!region(env, GET_BYTES, in, at, bytes, packed)) {
        return -1;
    }
    const uint32_t kinds = (uint32_t) size;
    bool good = bits == 4 ? unpack<4>(packed, kinds, places)
            : bits == 5 ? unpack<5>(packed, kinds, places)
            : bits == 6 ? unpack<6>(packed, kinds, places)
            : bits == 7 ? unpack<7>(packed, kinds, places)
            : unpack<8>(packed, kinds, places);
    return good && region(env, SET_CHARS, world, from, SECTION, places) ? 0 : -1;
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeTakeBlocks)(
        void *env, void *, int64_t coder, void *world, int32_t from, void *palette_array, int32_t size, void *counts_array) {
    Coder *c = of(coder);
    uint16_t palette[256];
    if (!palette_of(env, c, palette_array, size, palette) || !region(env, GET_CHARS, world, from - LAYER, WITH_BELOW, c->blocks)) {
        return 0;
    }
    uint32_t some[4][256] = {{0}}, counts[256], bad = 0;
    /* In solid ground eight places often need just one lookup and one count. */
    const uint64_t repeat = UINT64_C(0x0001000100010001);
    for (int at = LAYER; at < WITH_BELOW; at += 8) {
        uint16_t *row = c->blocks + at;
        uint64_t first, last;
        memcpy(&first, row, 8);
        memcpy(&last, row + 4, 8);
        uint32_t place = row[0];
        if (first == last && first == place * repeat) {
            bad |= place >= (uint32_t) size;
            some[0][place & 255] += 8;
            uint64_t packed = palette[place & 255] * repeat;
            memcpy(row, &packed, 8);
            memcpy(row + 4, &packed, 8);
            continue;
        }
        for (int i = 0; i < 8; i++) {
            place = row[i];
            bad |= place >= (uint32_t) size;
            place &= 255;
            some[i & 3][place]++;
            row[i] = palette[place];
        }
    }
    if (bad) {
        return 0;
    }
    for (uint32_t i = 0; i < (uint32_t) size; i++) {
        counts[i] = some[0][i] + some[1][i] + some[2][i] + some[3][i];
    }
    if (!region(env, SET_CHARS, world, from, SECTION, c->blocks + LAYER) || !region(env, SET_INTS, counts_array, 0, size, counts)) {
        return 0;
    }
    return (int64_t) hash_of(c->blocks + LAYER, SECTION * sizeof *c->blocks, c->seed);
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeWriteBlocks)(
        void *env, void *, int64_t coder, void *palette_array, int32_t size) {
    Coder *c = of(coder);
    uint16_t palette[256];
    if (!palette_of(env, c, palette_array, size, palette)) {
        return -1;
    }
    code_blocks<true>(c, palette, size);
    return 0;
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeReadBlocks)(
        void *env, void *, int64_t coder, void *world, int32_t from, void *palette_array, int32_t size, void *counts_array,
        int32_t bits, void *out, int32_t at) {
    Coder *c = of(coder);
    uint16_t palette[256];
    if (bits < 4 || bits > 8 || size > 1 << bits || !palette_of(env, c, palette_array, size, palette)
            || !region(env, GET_CHARS, world, from - LAYER, LAYER, c->blocks)) {
        return -1;
    }
    code_blocks<false>(c, palette, size);
    uint32_t counts[256];
    uint8_t packed[SECTION + 8];
    const uint32_t kinds = (uint32_t) size;
    bool good = bits == 4 ? pack<4>(c, palette, kinds, counts, packed)
            : bits == 5 ? pack<5>(c, palette, kinds, counts, packed)
            : bits == 6 ? pack<6>(c, palette, kinds, counts, packed)
            : bits == 7 ? pack<7>(c, palette, kinds, counts, packed)
            : pack<8>(c, palette, kinds, counts, packed);
    const int each = 64 / bits, bytes = (SECTION + each - 1) / each * 8;
    return good && region(env, SET_CHARS, world, from, SECTION, c->blocks + LAYER)
            && region(env, SET_INTS, counts_array, 0, size, counts) && region(env, SET_BYTES, out, at, bytes, packed) ? 0 : -1;
}

CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_SECTION_JNI(nativeGround)(void *, void *, int64_t coder) {
    memset(of(coder)->light, 0, LAYER);
}

CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeTakeLight)(void *env, void *, int64_t coder, void *light, int32_t at) {
    Coder *c = of(coder);
    uint8_t two[LIGHT_BYTES];
    if (!region(env, GET_BYTES, light, at, LIGHT_BYTES, two)) {
        return 0;
    }
    for (int i = 0; i < LIGHT_BYTES; i++) {
        c->light[LAYER + 2 * i] = two[i] & 15;
        c->light[LAYER + 2 * i + 1] = two[i] >> 4;
    }
    /* All the same: each byte is as the next. */
    return memcmp(two, two + 1, LIGHT_BYTES - 1) == 0 ? 0 : (int64_t) hash_of(two, LIGHT_BYTES, ~c->seed);
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeWriteLight)(
        void *env, void *, int64_t coder, int32_t sky, void *world, int32_t from) {
    if (light_section<true>(env, of(coder), sky, world, from) != 0) {
        return -1;
    }
    up(of(coder));
    return 0;
}

CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_SECTION_JNI(nativePassLight)(void *, void *, int64_t coder) {
    up(of(coder));
}

CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeReadLight)(
        void *env, void *, int64_t coder, int32_t sky, void *world, int32_t from, void *light, int32_t at) {
    Coder *c = of(coder);
    if (light_section<false>(env, c, sky, world, from) != 0) {
        return -1;
    }
    uint8_t two[LIGHT_BYTES];
    for (int i = 0; i < LIGHT_BYTES; i++) {
        two[i] = (uint8_t) (c->light[LAYER + 2 * i] | c->light[LAYER + 2 * i + 1] << 4);
    }
    up(c);
    return region(env, SET_BYTES, light, at, LIGHT_BYTES, two) ? 0 : -1;
}

} // extern "C"
