/* A range coder for the sections of a chunk: 16 by 16 by 16 blocks, and their light. Each block is guessed from those to its
 * west, its north and below it, by what came the last times that these were the same. The model is Fast Packets's, which has
 * it in Java too (chunk/Blocks, Light and BitCoder there): both have to give the same bytes, or players could not read what
 * the other kind of server sends. ChunkCodecTest over there compares them.
 *
 * Same rules as celeris_zstd_jni.h: no jni.h. Arrays are copied through the JNIEnv function table, by the indices that the
 * JNI specification fixes, and are never pinned, so the garbage collector does not wait for this.
 *
 * Bound by net.bichal.mods.celeris.core.memory.SectionCoderJniBinding.
 */
#ifndef CELERIS_SECTION_CODER_H
#define CELERIS_SECTION_CODER_H

#include "celeris_zstd_jni.h"

#define CELERIS_SECTION_JNI(name) Java_net_bichal_mods_celeris_core_memory_SectionCoderJniBinding_##name

#ifdef __cplusplus
extern "C" {
#endif

/* 0 when out of memory. seed: for the hashes, so that nobody can make two sections that have the same. */
CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeCreate)(void *env, void *cls, int64_t seed);
CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_SECTION_JNI(nativeFree)(void *env, void *cls, int64_t coder);

/* Begins to write. */
CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_SECTION_JNI(nativeStart)(void *env, void *cls, int64_t coder);
/* Begins to read what is in a byte[] there. Not 0 if it cannot. */
CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeOpen)(
        void *env, void *cls, int64_t coder, void *in, int32_t from, int32_t size);
/* Ends writing: how many bytes there are, or -1 if there was no memory for them. */
CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeFinish)(void *env, void *cls, int64_t coder);
CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_SECTION_JNI(nativeTake)(void *env, void *cls, int64_t coder, void *out, int32_t at);

/* A yes or no of the caller, 0 or 1, in one of 16 contexts, which it is learnt in how likely that is; and a number as it is.
 * Both return it. Reading, what is given is ignored. */
CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeFlag)(
        void *env, void *cls, int64_t coder, int32_t writes, int32_t context, int32_t value);
CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeNumber)(
        void *env, void *cls, int64_t coder, int32_t writes, int32_t bits, int32_t value);

/* A section as the game packs it, from `at` of a byte[], to the places in the palette, from `from` of a char[]. Not 0 if one of
 * them is not below size, or if there is something between them that the game would not write. */
CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeUnpack)(
        void *env, void *cls, void *in, int32_t at, int32_t bits, int32_t size, void *world, int32_t from);

/* The section at `from` of a char[] with its layer below before it. Taken to be written, it holds places in the palette, and has
 * the blocks themselves afterwards; that returns a hash of these, or 0 if a place is not in the palette. Then it can be written.
 * Reading, it gets the blocks, and `out` their places, packed as the game does. counts: how many of each place. Not 0 if a
 * block is not in the palette. */
CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeTakeBlocks)(
        void *env, void *cls, int64_t coder, void *world, int32_t from, void *palette, int32_t size, void *counts);
CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeWriteBlocks)(
        void *env, void *cls, int64_t coder, void *palette, int32_t size);
CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeReadBlocks)(
        void *env, void *cls, int64_t coder, void *world, int32_t from, void *palette, int32_t size, void *counts,
        int32_t bits, void *out, int32_t at);

/* Below the next section of light it is dark. */
CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_SECTION_JNI(nativeGround)(void *env, void *cls, int64_t coder);
/* 2048 bytes of light, two values in each, at `at` of a byte[], are taken, which returns a hash of them, or 0 if they are all
 * the same or cannot be read. Then they are written, or passed over as light that the other end has from elsewhere.
 * from: where its blocks are in the char[], or -1. */
CELERIS_JNIEXPORT int64_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeTakeLight)(
        void *env, void *cls, int64_t coder, void *light, int32_t at);
CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeWriteLight)(
        void *env, void *cls, int64_t coder, int32_t sky, void *world, int32_t from);
CELERIS_JNIEXPORT void CELERIS_JNICALL CELERIS_SECTION_JNI(nativePassLight)(void *env, void *cls, int64_t coder);
CELERIS_JNIEXPORT int32_t CELERIS_JNICALL CELERIS_SECTION_JNI(nativeReadLight)(
        void *env, void *cls, int64_t coder, int32_t sky, void *world, int32_t from, void *light, int32_t at);

#ifdef __cplusplus
}
#endif

#endif /* CELERIS_SECTION_CODER_H */
