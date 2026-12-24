package net.bichal.mods.celeris.physics;

/**
 * Creates batches and terrain for the engine selected at startup.
 * {@link CelerisPhysics} chooses it: {@link HeapPhysicsFactory} for the Java
 * kernel, or one of the two bindings of the native one, which it reaches by
 * reflection.
 */
public interface PhysicsFactory {

    String engineName();

    BodyBatch newBatch(int capacity, PhysicsMode mode, int pairCapacity);

    TerrainView newTerrain(int sizeX, int sizeY, int sizeZ);
}
