# Changelog

Notes for each release are in [`docs/changelogs/`](./docs/changelogs/). This file lists changes as they land,
grouped as Added, Changed, Deprecated, Removed, Fixed and Security. Versions follow SemVer.

## [Unreleased]

## [0.4.6]

### Added

- `core.memory.StreamCompression`: compression that remembers the pieces before, for connections and anything else that is read in the
  order it was written. Native zstd streams, or the JDK's deflate where there is no library; the reader says how large a window it allows. Its tables are no larger
  than the window has use for, and it can be closed from any thread at any time.
- `core.memory.SectionCoder`: codes the blocks and the light of chunk sections by what each block is next to, in native code. It also gives
  a hash of each section, so that one that was sent before need not be sent again.
- `NativeDeflate.decompress` from a Java array to an address, `NetworkTopology.connectionBitsAt` and `neighborInDirection`, and
  `MemoryBackend.copyView`. The last three have a default.

### Changed

- Freeing memory of the FFM backend no longer stops every thread of the game for a moment: the last blocks are kept for the next
  allocations. With 60 threads it went from 45 µs to less than one, and `BufferCodec` takes a seventh of the time for 4 KB.
- Signals spread in a quarter of the time: `NetworkTopologyImpl` keeps the neighbors of each node instead of looking them up at every
  step, and `DiscreteNodeStore` is an array. A lever turned on and off in a field of 4096 wires took 93 µs, and takes 22.
- `SegmentedGraph` with a `PayloadMigrator` or a listener no longer compares every run it makes with all that it dropped: changing 900
  of 6400 nodes at once took 2 ms, and takes 0.7.
- `MpscRingBuffer` keeps its slots in an array instead of the memory of a backend: an item takes 10 ns, and not 17 (19 with FFM).
  `LongRingDirtyQueue` and `AsyncResultQueue` gain from it.
- `SegmentedGraph` keeps its segments by the topology's index instead of in maps. Building a network takes half the time and half the
  memory, and cutting a run of 40,000 and joining it again 1.4 ms instead of 8.7.
- `TransitSolver`: 200,000 items in short runs move in 2.8 ms a tick instead of 10.5, and wait in 7.5 instead of 40. Taking the first of
  a long queue no longer moves all the others, `TransitMigrator` puts 12,000 items elsewhere in 2.2 ms instead of 64, and saved
  networks load in half the time.
- `AsyncResultQueue`: a sixth of the time between two threads that both work at it.
- Physics: finding pairs takes from two fifths to half of the time, and a tenth in Java for 20 bodies. A step takes a fifth less in
  Java, and 8% less in the native kernel's own benchmark. The results are the same to the last bit.
- `StreamCompression` keeps its own direct memory for buffers on the heap: 0.8 µs less for each packet that is read.
- `PacketDeflate` reads and writes packets on the heap in place.
- zstd is used through JNI first and through FFM where that does not load, so that starting does not wait for FFM to link it.

### Fixed

- The FFM binding of the physics kernel no longer keeps the garbage collector waiting until a call ends.
- Up to Java 21, compressing or decompressing a large array with libdeflate kept the garbage collector out until it was done, and with it
  every thread that needed memory: up to 160 ms for 8 MB. Arrays of more than 32 KB are now worked on as a copy, which takes as long.
- `LongRingDirtyQueue`: on ARM, marking a node that was marked already could leave the last change to it unseen until the next one.
- `Failsafe`: a part that fails while it is turned on again stays off, and causes that name each other no longer hang the game.
- One crash report that cannot be read no longer turns the parts on again that others had turned off, and reports of an earlier version
  of the mod do not count for a new one. Those of Java itself are understood in both ways that it writes names.
- `NativeLibraries` took Darwin for Windows, and gave two mods the same library if they called it the same.
- `AtomicFiles` keeps a link whose file is not there yet. `RawMemory.free` can be called twice.
- `EarlySettings`: a switch that is neither true nor false counts as its default.
- `GlState` puts back what was turned on inside of it, and `GlProgram` says so if it is used after it was deleted.
- A terrain or a batch that runs out of memory half way gives back what it had.

## [0.4.5] - 2026-12-29

Mods compiled against 0.4.0 run on it unless they use something listed under Removed.

### Added

- What mods write again and again, taken from Tessera, on every version and both loaders:
  - `settings`: a settings file declared once for both loaders (`SettingsFile`), and switches that a mixin plugin can read before the
    loader has (`EarlySettings`).
  - `platform.Mods`: installed mods with their names and versions, the game's version, its folders, and which classes it has.
  - `health.Failsafe`: turns off the part of a mod that fails instead of the game, also after a crash.
  - `util.Parallel`: a loop split over the threads that all mods share.
  - `core.memory.BufferCodec`: whole buffers through the local codec, for files that only this computer reads.
  - `client.ClientGame`, and `client.gl` with `GlState`, `GlProgram`, `GlFence` and `SquarePool`. Servers never load them.
- `docs/ARCHITECTURE.md` and `docs/MODULES.md`: how it is built, and every class of it.
- The authors of zstd and libdeflate are in the credits of the mod's page in the game, and Celeris has its icon in NeoForge's list.
- Minecraft 1.20 to 1.20.6, on NeoForge and Fabric. The file for 1.20 and 1.20.1 is for Forge as well. Up to 1.20.4 the game
  runs on Java 17, which has no FFM memory and no SIMD module for Celeris to use: the native libraries and `Unsafe` take
  their place, and `CompressedPayload` has `read` and `write` instead of `STREAM_CODEC`.
- Minecraft 26.4 and 26.4.1, in a build of their own.
- `CompressedPayload.STREAM_CODEC`: puts a compressed payload in a payload type of the mod's own.
- `NativeLibraries.extract(Class, String)`: a mod that depends on Celeris can unpack its own native libraries with it.
- Android is recognised, and gets the Java paths at once: a library built for desktop Linux does not load there.
- `TransitSolver.recountItems()`: for a solver that is already bound when the state of its network is restored.
- `DiscreteGraph.clearSource` and `isSource`: a source can become an ordinary node again.
- `AtomicFiles.write(Path, Content)`: writes a file in pieces, for content that is not in one array.
- The Maven repository says the size and SHA-256 of the file for each system (classifier `files`), for the mods that offer to
  download Celeris.

### Changed

- Signals (`DiscreteGraph`) spread as the game's light does: `SignalSolver` takes the place of `TopologicalDAGSolver` and looks only at
  what changes. Turning a lever on and off in a net of 4096 wires took 26 ms, and takes 0.1. Listeners hear of a node once a pass, with
  the level it had and the one it has, and not of the steps in between.
- `SegmentedGraph` traces again only the runs that the changed block is on: five times faster, and the payloads of the others stay even
  without a `PayloadMigrator`. Telling a node the connections that it has does nothing, also in `addNodes`, which emptied its pipes.
- Physics: steps take from a quarter to a third less time in Java. Finding pairs costs what the bodies cost that there are, not the
  capacity: for 20 bodies in a batch for 65,536 it went from 57 µs to 2.4.
- `JunctionRouter.networkChanged` tells a router when to forget nodes that are gone; `RoundRobinRouter` never did. `FilterRouter` passes it on.
- A physics batch or terrain in Java that is closed throws when it is used, as a native one does. `BodyParams` refuses numbers that are
  not finite.
- `TransitSolver.insert` refuses a negative speed, as `setItemSpeed` does: such an item never arrived and let none in behind it.
- `CompressedPayload.MAX_COMPRESSED_PAYLOAD_SIZE` is 1 KB less: a payload of the full megabyte did not fit in the game's packet with its header.
- `SignalSolver.propagate` does nothing from within a listener, and what a listener changes is told after the pass it hears of.
- Saving a chunk with `fastGameCompression` no longer allocates a buffer of its size.
- The files are about a third smaller. The native library has only the parts of zstd that Celeris calls (596 KB instead of 955 on
  Linux), with the same output, and the icon is the size it is shown at.
- The build for 1.21.10 also loads on Minecraft 1.21.5 and 1.21.6, for the mods whose own build starts there. The file for
  those versions is still the one for 1.21.1.
- `PayloadCompression.compress` refuses more than 8 MiB of data, however small it gets: no receiver accepts it.
- `PacketPipeline.decodeInbound` throws `IllegalStateException` for a frame that does not decompress to exactly the size
  given.
- The FFM, Unsafe and heap backends share their handle table, so they answer a stale handle, a double free and a closed
  backend alike. A handle is always positive.
- Why a backend, codec or engine was skipped is logged the same way everywhere, with the real cause and not the
  reflection error around it.

### Removed

- Celeris's own network channel (`NetworkRegistry`, `PayloadReceiver`, and `CompressedPayload` as a payload type): it
  gave what it received to nobody. Mods register a payload type of their own, as `example/` does.
- `TopologicalDAGSolver`: `DiscreteGraphImpl.solver()` and the constructor of `EventDrivenPipelineSolverImpl` have a `SignalSolver` in its place, with the
  same `propagate()`. A mod that uses signals has to be compiled again.
- `CelerisRuntime.forceCompatMode()`: use `-Dceleris.compatMode=true`.
- `MpscRingBuffer.tryConsume()`, deprecated, which boxed every value: use `tryConsume(long)`.
- `RoundRobinRouter.forget`, `HeapDeflate.compressIfSmaller`, `CelerisFabricConfig`, `config.EarlySettings`, `SignalEdge`, `FrameHeader`,
  `NeighborCursor` with `NetworkTopology.neighborsOf` and `neighborsOfDense` (`neighborDenseIndices` does the same without an object).
- What nothing used: `SegmentAccess` and its mixin into `FriendlyByteBuf` (without `fastGameCompression` Celeris now
  changes nothing of the game's), `NetworkTopology.addTopologyListener`, `DiscreteNode`, the deferred and locked flags of
  `DiscreteNodeStore`, and in `BranchlessTables` everything but the directions, `alignUp` and `isPowerOfTwo`. Its `min` and
  `max` overflowed: `Math` has them without a branch too.

### Fixed

- `SegmentedGraph`: a straight pipe that closed the gap between two others made no segment, in `addNode` as in `updateConnections`, and
  adding one again lost the segment it was on. `addNodes` was right.
- `TransitSolver`: counting the items again while some waited for their pipe took them off twice, and in the end the network stopped
  with items in it. Without a migrator, items on a pipe that was removed counted for ever.
- Physics: two bodies that touch could be missing from the pairs when their places rounded to cells two apart; an entity that
  left and came back in the same tick, or that was in a bridge that was closed, was never simulated again; one that stopped
  touching a wall was not told; and the worker threads kept the terrain they last stepped on.
- `LongRingDirtyQueue`: a node marked from another thread at the very moment it was being taken could be read with its old data, and not again.
- `DiscreteGraph.addNode` on a node that was there reset its level without telling listeners.
- A listener of `DiscreteGraph` that changed the graph could leave a node lit for good, or hear of levels that were never there.
- `ConnectionMask` accepted bits that are no direction, which ended in an unrelated error later.
- A Java 17 game logged that the SIMD backend had failed its self-test. There is none for it.
- `MpscRingBuffer`: an exception in the middle of `tryConsumeBatch` or `tryConsumeBatchIndexed` (an array too small, a
  callback that throws) stopped the queue for good.
- Memory leaks when an allocation fails half way: `PacketPipeline` kept a handle it had freed, and physics batches and
  terrains lost the blocks they already had. Each is one allocation now.
- `MemoryBus.openChannel` at the same time as `close` could leave the channel allocated.
- An uncompressed payload that lies about its size was taken as good, and a terrain whose size overflows a `long` too.
- `VectorOperations.saturatingSubtractBytes` with a negative amount gave another result without SIMD.
- `TransitDelta` accepted base ticks its readers refuse, or whose operations overflow.
- Fabric: a malformed `\u` escape in `celeris.properties` stopped the game from starting, and a crash while saving it could leave
  half a file.
- `NativeDeflate` accepted negative sizes for memory addresses, and a level it does not have ended in an unrelated error.
- `SegmentedGraph.addNodes`: a run whose gap is filled in the same call as nodes that point at it from the side, without
  being connected to it, could be left without its segment.
- `TransitSolver`: items that were on the network before `bind`, as restored ones are, did not move until another one was
  inserted.
- `DiscreteGraph.setSourceLevel` did not tell listeners about the change of the source itself.
- `SIMDPipelineSolver` gave results to the wrong segments when `gather` did not add exactly one entry. It throws now.
- `HeapMemoryBackend.fill` past the end of an allocation wrote up to it before it threw.
- `AtomicFiles.write` failed on Windows when another thread or a virus scanner had the file open at that moment. It tries again for
  about a second now.
- The physics library accepted more than 2^29 bodies in `cp_broadphase`, whose bucket count then overflowed. Java never
  asks for that many.
- `RawMemory` relied on `malloc` aligning blocks of a few bytes as well as larger ones.
- The example mod: its compressor never started and its screen crashed, the ring buffer demo broke in the second world of
  a session, wires did not show that they are a source, and large pipe networks did not reach the client.

## [0.4.0] - 2026-12-22

### Added

- Deflate through native libdeflate 1.25 (MIT), built into the same library as zstd: `PayloadCompression` and the deflate
  codec use it for 1 KiB and up. The format is the same, so peers without it, or on an older Celeris, read it and are
  read. Without the library, or with `-Dceleris.deflate=java`, the JDK's zlib does it as before.
- `fastGameCompression` (off by default, experimental, needs a restart): the game's own network packets and saved chunks
  go through it too. On the 700 chunks around a new world's spawn, saving one takes 115 µs instead of 287 and 2 % less
  space, and loading one 31 µs instead of 54. Its mixins are only applied with the setting on. What Krypton (packets)
  or C2ME (chunks) already do is left to them. Another mod that replaces the same code may stop working.
- Native test `deflate_check`, and `NativeDeflateTest` and `GameCompressionTest`: libdeflate against the JDK, and what the
  setting does against the game's own classes.

### Fixed

- Fabric, from Minecraft 26.2 on: closing the settings screen crashed the game, which shows screens in another way there.

## [0.3.2] - 2026-11-25

### Added

- The Gradle task `verifyJniSymbols` (part of `check`): every `native` method must have an exported `Java_*` symbol,
  and every exported `Java_*` symbol must come from a `native` method. It runs `scripts/verify-jni-symbols.sh`, which
  is tracked (the rest of `scripts/`, and `docs/audit/`, are not) and cannot be skipped.
- `.github/workflows/release.yml`: release gate for `v*` tags (no tracked binaries, native self-test, JNI symbols,
  JNI, parity and hostile-input tests with the native library required).
- `VectorBackendParityTest`, and dirty-queue, entity-bridge regression tests.
- The JNI symbol check was dropped from the repository together with the rest of `scripts/` and so skipped wherever the
  script was not in the checkout, the release gate's copy of it included. That is how 0.3.1.1 was published with
  natives exporting `Java_com_bichal_*` for classes in `net.bichal.*`. The script is tracked again, `check` fails
  without it, and the release gate runs the two Gradle tasks with `-PrequireNative=true` instead of testing whether
  the script exists. Run against the library inside the 0.3.1.1 jar it reports six missing and six stale symbols.
- `PayloadCompression.validate`, `TransitDeltaRecorder.droppedOperations`, `LongRingDirtyQueue.close`.
- `CelerisPhysics.allowNative(modId)`: a mod asks for the native physics kernel from its initialiser, before the first
  batch (see Changed).

### Fixed

- `LongRingDirtyQueue` no longer loses or duplicates marks while its presence bitset grows, spills to an overflow list
  instead of dropping updates when the ring is full, and is `AutoCloseable` (its off-heap ring was never freed).
- Received payloads are no longer inflated on the network thread and discarded: only the header is checked. Sending a
  payload above the 1 MiB wire cap fails at the call site.
- `SimdVectorBackend.dotProduct` uses `Math.fma` in its tail, like the scalar backend. Dot product and sum may still
  differ in the last bits between backends; the documentation no longer says otherwise.
- Heap memory backend: stale handles are rejected (generation tags), offsets beyond `int` throw, `byteBuffer` views are
  little-endian. The MPSC ring validates its source before reserving a slot, so a failing publish cannot wedge it.
- JNI terrain checks `close()` in `solidClass`/`friction`; the FFM body batch bounds-checks slots; the JNI kernel
  probes every native entry point when it loads, so a library missing a symbol falls back instead of failing at the
  first tick.
- Entity bridge: no vanilla tick for an entity unregistered earlier in the tick, and a write made during the deferred
  pass is no longer overwritten by the sync-out.
- Transit: `insert` rejects NaN and infinite speeds; the delta recorder starts a new message instead of dropping an
  operation too far from the base tick. `flushDirty` survives a listener that marks again; `TopologicalDAGSolver`
  resets its table when a listener throws; `ScreenTracker` counts atomically.
- Native tests fail instead of skipping when `REQUIRE_LIBRARIES=1`; the hostile-input test now covers JNI.
- CI: the sanitizer workflow triggers on `main` (and weekly), the release gate pins the same build-logic commit as
  `ci.yml`.
- Removed the unused `compression_algo` setting.
- The default pair capacity of a batch is capped at 2^28, so a huge batch no longer overflows it; an unknown
  `-Dceleris.physics.engine` value is logged and treated as `auto`; the zstd self-test frees only what it allocated.
- The JNI entry points of the physics kernel and of the zstd shim were exported as `Java_com_bichal_*`, but the Java
  classes are `net.bichal.mods.celeris.*`. `System.load` succeeded and the native methods could not link, so
  Celeris silently used FFM or the Java path. The fix renames the entry points to `Java_net_bichal_*`; 0.3.2 is the
  first release built with it.

### Changed

- The native physics kernel is opt-in: without a request the engine is the pure-Java kernel. Measured side by side,
  the native kernel steps items about twice as fast, but the step is a few percent of a server tick and on a real
  server the three engines tie. A mod calls `CelerisPhysics.allowNative("modid")` before its first batch to get it
  (JNI, then FFM, then Java); `-Dceleris.physics.engine` still has the last word (`java`, `auto`, `jni`, `ffm`, `off`).
- Native kernel: the per-body input check works on the IEEE bit pattern (FACGE on AArch64), and the clamp before
  floor/ceil is skipped where that check already bounds the value. Results are bit-identical; the step is 3 to 10 %
  faster in batches of 1,024 on x86.
- `ChunkWorkers` runs up to four batches from different threads at once (`MAX_CONCURRENT_RUNS`), each in a slot of
  its own; the workers drain whichever slots have chunks left, each starting from its own slot, and every caller still
  works on its batch. Before, a second batch was refused and its caller did every chunk alone, which is what happened
  to the render thread whenever a background thread held the pool. A run from inside a chunk task is still refused.
- The compression codec is chosen the first time a mod uses it instead of at startup, so libzstd is not loaded and
  self-tested when no mod compresses anything. `CelerisFeatures.isNativeCompressionActive()` and
  `compressionCodecName()` still choose it when called.
- Gradle must run on JDK 25 (Fabric Loom 1.18.3 needs it), even for the 1.21.x nodes. Documentation to follow.
