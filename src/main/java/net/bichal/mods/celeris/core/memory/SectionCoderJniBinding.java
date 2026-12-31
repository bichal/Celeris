package net.bichal.mods.celeris.core.memory;

/**
 * The native half of {@link SectionCoder}, compiled into Celeris's libzstd ({@code native/zstd/celeris_section_coder.cpp},
 * whose header says what each function does). Loading the class loads the library and fails with an
 * {@link UnsatisfiedLinkError} where there is none. Nothing here checks its arguments.
 */
final class SectionCoderJniBinding {

    static {
        System.load(ZstdLibrary.path().toAbsolutePath().toString());
    }

    private SectionCoderJniBinding() {
    }

    static native long nativeCreate(long seed);

    static native void nativeFree(long coder);

    static native void nativeStart(long coder);

    static native int nativeOpen(long coder, byte[] in, int from, int size);

    static native int nativeFinish(long coder);

    static native void nativeTake(long coder, byte[] out, int at);

    static native int nativeFlag(long coder, int writes, int context, int value);

    static native int nativeNumber(long coder, int writes, int bits, int value);

    static native int nativeUnpack(byte[] in, int at, int bits, int size, char[] world, int from);

    static native long nativeTakeBlocks(long coder, char[] world, int from, char[] palette, int size, int[] counts);

    static native int nativeWriteBlocks(long coder, char[] palette, int size);

    static native int nativeReadBlocks(long coder, char[] world, int from, char[] palette, int size, int[] counts, int bits, byte[] out, int at);

    static native void nativeGround(long coder);

    static native long nativeTakeLight(long coder, byte[] light, int at);

    static native int nativeWriteLight(long coder, int sky, char[] world, int from);

    static native void nativePassLight(long coder);

    static native int nativeReadLight(long coder, int sky, char[] world, int from, byte[] light, int at);
}
