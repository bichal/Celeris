/**
 * Compression for the payloads of other mods, on top of the loader's own
 * payload API: Celeris registers no network channel.
 *
 * <p>{@link net.bichal.mods.celeris.network.PayloadCompression} turns a
 * {@code byte[]} into a {@link net.bichal.mods.celeris.network.CompressedPayload}
 * and back; its codec goes in the mod's own payload type. {@link
 * net.bichal.mods.celeris.network.TransitDeltaPackets} does the same for {@code
 * TransitDelta} messages.
 *
 * <p>Worth it for large payloads (bulk world data, inventory syncs), sent
 * once to many players or kept around: the game compresses every packet again
 * on its way out.
 *
 * @since 0.1.0
 */
package net.bichal.mods.celeris.network;
