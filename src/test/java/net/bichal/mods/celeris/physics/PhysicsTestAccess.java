package net.bichal.mods.celeris.physics;

/**
 * Lets the tests (default package, see src/test/java) pick a specific engine
 * instead of the auto-selected one. Not API.
 */
@SuppressWarnings({"Since15", "preview", "RedundantSuppression"})
public final class PhysicsTestAccess {

    private PhysicsTestAccess() {
    }

    /** The pure-Java reference engine (heap arrays). */
    public static PhysicsFactory javaFactory() {
        return new HeapPhysicsFactory();
    }

    /** Whether this Minecraft version's jar has the FFM engine: up to 1.20.4 it runs on Java 17, and has JNI's only. */
    public static final boolean HAS_FFM =
            //? if >=1.20.5 {
            true;
            //?} else
            //false;

    /** The native engine on FFM; throws if there is none, or the library for this platform is not on the classpath. */
    //? if >=1.20.5 {
    public static PhysicsFactory nativeFactory() {
        return new SegmentPhysicsFactory();
    }

    /** ISAs the native kernel can run on this CPU, by name. Restores the default afterwards. */
    public static String[] nativeIsas(PhysicsFactory nativeFactory) {
        return NativeKernel.supported(kernel(nativeFactory));
    }

    /** Pins the native ISA by name; returns the active ISA name. */
    public static String forceNativeIsa(PhysicsFactory nativeFactory, String isa) {
        return NativeKernel.force(kernel(nativeFactory), isa, false);
    }

    private static NativePhysicsKernel kernel(PhysicsFactory nativeFactory) {
        return (NativePhysicsKernel) ((SegmentPhysicsFactory) nativeFactory).kernel();
    }
    //?} else {
    /*public static PhysicsFactory nativeFactory() {
        throw new UnsupportedOperationException("no FFM engine for this Minecraft version");
    }

    public static String[] nativeIsas(PhysicsFactory nativeFactory) {
        throw new UnsupportedOperationException();
    }

    public static String forceNativeIsa(PhysicsFactory nativeFactory, String isa) {
        throw new UnsupportedOperationException();
    }
    *///?}
}
