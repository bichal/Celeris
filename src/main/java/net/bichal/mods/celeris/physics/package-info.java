/**
 * Batch physics engine: simulates large numbers of simple entity bodies
 * (items, XP orbs, debris) in parallel, following vanilla's movement rules,
 * and hands back to vanilla whatever it does not model.
 *
 * <ul>
 *   <li>{@link net.bichal.mods.celeris.physics.BodyBatch}: dense SoA bodies
 *       ({@link net.bichal.mods.celeris.physics.BodyLayout}).</li>
 *   <li>{@link net.bichal.mods.celeris.physics.TerrainView}: paged voxel
 *       snapshot; only air and full cubes are simulated, everything else
 *       defers the body to vanilla for that tick.</li>
 *   <li>Engines, no JVM flags required: the pure-Java reference kernel on
 *       Java arrays, or, for a mod that
 *       {@linkplain net.bichal.mods.celeris.physics.CelerisPhysics#allowNative asks for it},
 *       the native C++ kernel on one 64-byte-aligned off-heap slab. Both give
 *       the same results.</li>
 *   <li>{@link net.bichal.mods.celeris.physics.EntityBodyBridge}: dirty-bit
 *       sync between entities and bodies, no per-tick allocation.</li>
 * </ul>
 *
 * Entry point: {@link net.bichal.mods.celeris.physics.CelerisPhysics}.
 */
package net.bichal.mods.celeris.physics;
