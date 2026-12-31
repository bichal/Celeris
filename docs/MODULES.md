# Modules

Every class and native file of Celeris, what each is for, and the parts of it that do something. Read
[ARCHITECTURE.md](ARCHITECTURE.md) first: it says how they work together.

This page is here so that nothing is written twice, in Celeris or in the mods that use it:

1. **Before writing a helper,** look for the job in [Where each job is done](#where-each-job-is-done), then search this page for
   what it works on (`deflate`, `segment`, `slot`).
2. **If a class does almost what you need,** give that class what is missing. Do not copy it.
3. **If you add, rename or delete a file,** change its row in the same commit.
4. **If you find two copies,** see [Copies](#copies).

## How to read the tables

- **Its parts** are the methods and nested types worth knowing, not all of them.
- *Thread*: where it may be called. Without a note it is any thread if nothing in it is shared.
- *Keeps*: memory outside the heap, native handles, threads and static state. Whoever keeps something lets go of it.
- *If it fails*: what is used instead.

## Where each job is done

`Class.method`, all under `net.bichal.mods.celeris`.

### For any mod

| Job | Use |
|---|---|
| Settings on both loaders | `SettingsFile.of`, then `integer`, `bool`, `string`, `choice` |
| A switch that a mixin plugin needs | `EarlySettings.isOn`; `SettingsFile.atStartup` for what only counts as the game starts |
| Ask whether a mod is installed, its name or version | `Mods.isLoaded`, `first`, `nameOf`, `versionOf` |
| The game's version, folders, loader | `Mods.gameVersion`, `gameDir`, `configDir`, `loader`; `compareVersions` |
| Ask whether a class exists in this version | `Mods.hasClass` |
| Turn off what fails instead of crashing | `Failsafe.guard`, with an enum of the mod's parts |
| Write a file that a crash must not leave half written | `AtomicFiles.write` |
| Split a loop over the cores, and wait for it | `Parallel.forEach`; `CelerisPhysics.workers` for the pool itself |
| Bring results of other threads to the tick | `AsyncResultQueue` |
| Do nothing while nothing happens | `IdleTickFilter` |
| Load a native library that is in the jar | `NativeLibraries` |

### Bytes

| Job | Use |
|---|---|
| Memory outside the heap | `CelerisRuntime.backend`, a `MemoryBackend` |
| Compress what this computer alone reads | `BufferCodec`, or `CelerisCodecs.compressionCodec` for handles |
| Compress what goes over the network | `PayloadCompression.compress`; `CelerisCodecs.wireCodec` for handles. Always deflate |
| Deflate an array | `HeapDeflate.deflateIfSmaller`, `inflateExactly` |
| Compress pieces that are read in order, as in a connection | `StreamCompression.compressor`, `decompressor` |
| Code the blocks and the light of chunk sections | `SectionCoder` |
| Deflate a stream that is written whole | `DeflateStreams` |
| Head saved data with a version | `StateFormat` |
| Add, scale or search many numbers | `VectorOperations` |

### Networks

| Job | Use |
|---|---|
| A position as a key, and the one next to it | `NodeId.stepRaw`, `directionTo` |
| Pipes, where only runs and junctions matter | `SegmentedGraphImpl`; `addNodes` for a chunk at a time |
| Signals, where each block has a level | `DiscreteGraphImpl` with `EventDrivenPipelineSolverImpl` |
| Items that travel | `TransitSolver`, with a `TransitMigrator` so that changes to the network keep them |
| Show those items on a client | `TransitDeltaRecorder` on the server, `TransitMotion` on the client |
| Save a network's contents | `SegmentStateIO` |
| Remember what has to be looked at again | `LongRingDirtyQueue` |

### Bodies

| Job | Use |
|---|---|
| Move many entities a tick | `EntityBodyBridge` over `CelerisPhysics.newBatch` and `newTerrain` |
| Ask the terrain what an entity stands on | `TerrainQuery` |
| Find which bodies touch | `BodyBatch.broadphase` |

### On the client

| Job | Use |
|---|---|
| Show a screen, open a folder, ask whether the game is loading | `ClientGame` |
| Draw without spoiling the game's OpenGL state | `GlState`, in a `try` |
| A shader program of one's own | `GlProgram` |
| Wait for the GPU without stopping | `GlFence` |
| Places of different sizes in one texture | `SquarePool` |

## Contents

| Package | What is in it |
|---|---|
| [`celeris/`](#celeris-entry-points) | Entry points |
| [`api/`](#api-for-other-mods) | For other mods |
| [`api/simd/`](#apisimd-vector-operations) | Vector operations |
| [`api/transit/`](#apitransit-items-as-a-client-shows-them) | Items as a client shows them |
| [`config/`](#config-celeriss-own-settings) | Celeris's own settings |
| [`settings/`](#settings-settings-for-any-mod-on-both-loaders) | Settings for any mod, on both loaders |
| [`platform/`](#platform-what-the-loader-knows) | What the loader knows |
| [`health/`](#health-turning-off-what-fails) | Turning off what fails |
| [`util/`](#util-files-native-libraries-and-threads) | Files, native libraries and threads |
| [`util/math/`](#utilmath-bits-and-tables) | Bits and tables |
| [`core/memory/`](#corememory-codecs) | Codecs |
| [`core/memory/backend/`](#corememorybackend-memory-outside-the-heap) | Memory outside the heap |
| [`core/concurrency/`](#coreconcurrency-the-ring-buffer) | The ring buffer |
| [`core/dirty/`](#coredirty-what-has-to-be-looked-at-again) | What has to be looked at again |
| [`core/format/`](#coreformat-headers-of-saved-data) | Headers of saved data |
| [`core/spatial/`](#corespatial-nearest-items) | Nearest items |
| [`core/topology/`](#coretopology-which-nodes-touch) | Which nodes touch |
| [`graph/segmented/`](#graphsegmented-networks-of-straight-runs-pipes) | Networks of straight runs (pipes) |
| [`graph/discrete/`](#graphdiscrete-networks-of-single-nodes-signals) | Networks of single nodes (signals) |
| [`pipeline/`](#pipeline-what-is-ticked) | What is ticked |
| [`pipeline/transit/`](#pipelinetransit-items-travelling-through-pipes) | Items travelling through pipes |
| [`pipeline/discrete/`](#pipelinediscrete-signals-each-tick) | Signals, each tick |
| [`pipeline/continuous/`](#pipelinecontinuous-rates-over-runs) | Rates over runs |
| [`physics/`](#physics-batches-of-bodies) | Batches of bodies |
| [`network/`](#network-compressed-payloads) | Compressed payloads |
| [`framework/async/`](#frameworkasync-results-of-other-threads) | Results of other threads |
| [`framework/ticking/`](#frameworkticking-skipping-ticks) | Skipping ticks |
| [`framework/query/`](#frameworkquery-queries-kept-for-some-ticks) | Queries kept for some ticks |
| [`framework/capability/`](#frameworkcapability-capabilities) | Capabilities |
| [`framework/network/`](#frameworknetwork-who-has-a-screen-open) | Who has a screen open |
| [`client/`](#client-screens) | Screens |
| [`client/gl/`](#clientgl-opengl) | OpenGL |
| [`mixin/`](#mixin-the-hooks-into-the-game) | The hooks into the game |
| [`mixin/network/`](#mixinnetwork-packets) | Packets |
| [`mixin/storage/`](#mixinstorage-chunks-on-disk) | Chunks on disk |
| [`src/main/resources/`](#srcmainresources-what-is-not-code) | What is not code |
| [`native/`](#native-the-physics-kernel-in-c) | The physics kernel in C++ |
| [`native/zstd/`](#nativezstd-zstd-and-libdeflate) | zstd and libdeflate |
| [`src/test/`](#srctest-unit-tests) | Unit tests |

### [`celeris/`](../src/main/java/net/bichal/mods/celeris/): Entry points

| Class | What for | Its parts |
|---|---|---|
| `Celeris` | NeoForge entry point (Forge on 1.20.1) and the startup shared by both loaders. | `Celeris(...)`: registers the config and calls `start`<br>`start`: selects the memory backend and logs it; the codec is chosen on first use<br>`MOD_ID`: `"celeris"` |
| `CelerisClient` | Client-only NeoForge part: puts the Config button in the mod list.<br>*Thread:* client mod loading. | `CelerisClient(ModContainer)`: 1.21+: NeoForge's generated config screen<br>`register`: before 1.21: opens `CelerisConfigScreen` |
| `CelerisFabric` | Fabric entry point. | `onInitialize`: loads `celeris.properties`, then `Celeris.start` |

### [`api/`](../src/main/java/net/bichal/mods/celeris/api/): For other mods

| Class | What for | Its parts |
|---|---|---|
| `CelerisFeatures` | Public report of which fast paths are active.<br>*Thread:* any. | `isFfmActive`: FFM memory in use<br>`isSimdActive`: SIMD vector backend in use<br>`isNativeCompressionActive`: zstd codec, not deflate<br>`memoryBackendName / vectorBackendName / compressionCodecName`: names for logs<br>`isRunningAtFullPerformance`: all three active |

### [`api/simd/`](../src/main/java/net/bichal/mods/celeris/api/simd/): Vector operations

| Class | What for | Its parts |
|---|---|---|
| `VectorOperations` | Static facade for float-array and off-heap lane math, SIMD or scalar.<br>*Thread:* any. | `addInPlace / subtractInPlace`: elementwise on `a`<br>`dotProduct / sum / max`: reductions; dot and sum may differ in last bits between backends<br>`thresholdMask / greaterThanMask / thresholdMaskBits`: comparisons into boolean or bit masks<br>`axpyInPlace / clampInPlace`: BLAS axpy, clamp<br>`saturatingSubtractBytes / maxUnsignedByte / countBytesGreaterThan`: on `MemoryBackend` allocations<br>`loadFloats / storeFloats / addFloatsOffHeap`: off-heap float copies and add |
| `VectorBackend` | Contract of the two implementations; carries the scalar defaults for most operations. | `abstract five`: add, subtract, dot, thresholdMask, greaterThanMask<br>`default methods`: scalar bodies of every later operation<br>`name / preferredLaneCount`: diagnostics |
| `ScalarVectorBackend` | Pure-Java backend. | `add / subtract / dot / threshold / greaterThan`: range loops, also used as SIMD tails<br>`name`: `"scalar"` or `"scalar (compat mode)"` |
| `CelerisVectorRuntime` | Picks the vector backend once per JVM, loading the SIMD one by class name.<br>*Keeps:* static backend.<br>*If it fails:* scalar, with one log line. | `backend`: lazy synchronized selection<br>`probeVector`: instantiates and runs a test add<br>`isSimdActive`: whether the SIMD class was chosen |
| `SimdVectorBackend` | `jdk.incubator.vector` implementation, in `src/vector` (Java 21+ builds only).<br>*If it fails:* off-heap ops use the scalar defaults without a native segment. | `float-array ops`: preferred-species loops with scalar tails<br>`segmentOrNull`: native segment of a handle if segment lanes link<br>`off-heap ops`: delegate to `SimdSegmentLanes` |
| `SimdSegmentLanes` | Vector lanes over `MemorySegment`; the only preview-dependent class of the vector module. | `probe`: checks that segment lane ops link<br>`saturatingSubtractBytes / maxUnsignedByte / countBytesGreaterThan`: unsigned byte lanes<br>`loadFloats / storeFloats / addFloats`: float lanes |

### [`api/transit/`](../src/main/java/net/bichal/mods/celeris/api/transit/): Items as a client shows them

| Class | What for | Its parts |
|---|---|---|
| `ClientItemTable` | Client mirror of items in flat slot arrays.<br>*Thread:* the one applying packets and rendering.<br>*If it fails:* items beyond 2^20 are ignored. | `apply`: validated message<br>`clear`: forget all<br>`slotLimit` / `isLive`: iterate<br>`progressAt`: position now<br>`arrivalAt`: queue order |
| `TransitDelta` | Wire format for enter, leave, move and speed operations.<br>*If it fails:* a malformed message is rejected whole. | `Writer.enter` / `leave` / `move` / `speed`: append, false if refused<br>`Writer.toBytes`: finished message<br>`read`: validates, then delivers to `Listener` |
| `TransitMotion` | Client-side item motion from the last delta, without Minecraft types. | `progress`: closed-form distance<br>`limitBehind`: spacing rule<br>`position`: world coordinates along a segment |

### [`config/`](../src/main/java/net/bichal/mods/celeris/config/): Celeris's own settings

| Class | What for | Its parts |
|---|---|---|
| `CelerisConfig` | Celeris's own settings, declared once for both loaders with `SettingsFile`: `celeris-common.toml` or `celeris.properties`.<br>*Keeps:* the static file. | `install`: makes `CelerisSettings` read the level from the file<br>`set`: saves both values if they changed |
| `CelerisSettings` | Loader-independent settings read by common code.<br>*Thread:* any. | `compressionLevel`: current deflate level 0-9, clamped, read on every use<br>`compressionLevelSource`: plugs in the loader's supplier<br>`resetToDefaults`: for tests<br>`clampCompressionLevel`: clamps to 0-9 |
| `OtherMods` | Installed mods that already do what fastGameCompression does. | `packets`: id of krypton, krypton_fnp or pluto, or null<br>`chunks`: `c2me`, or null |

### [`settings/`](../src/main/java/net/bichal/mods/celeris/settings/): Settings for any mod, on both loaders

| Class | What for | Its parts |
|---|---|---|
| `SettingsFile` | A mod's settings, declared once for both loaders. NeoForge keeps them in its own kind of file, Fabric in `<mod>.properties`, with the same names, limits and comments. A mod has one, for players or for servers too. | `of`: the one of the running loader<br>`integer` / `bool` / `string` / `choice`: declare<br>`complete`: after the last one<br>`get`: the value, or its default until the file is read<br>`atStartup`: what the file says, even before that<br>`spec` / `type`: for NeoForge's `registerConfig` |
| `Setting` | One value of a `SettingsFile`. | `get` / `set` / `getDefault`<br>`min` / `max`: of a number<br>`withoutReload` / `reloads`: whether what the mod has loaded has to be loaded again |
| `PropertiesFile` | `SettingsFile` on Fabric.<br>*If it fails:* a value that makes no sense is the default; a file that cannot be read is kept as `.unreadable`. | `complete`: writes what is missing<br>`save`: the whole file, with its comments |
| `PropertiesText` | Reads and writes the text of a properties file, with backslashes and any letter. | `parse`, `escape` |
| `SpecFile` | `SettingsFile` on NeoForge, over its `ModConfigSpec`. | `describe`: comment and translation key<br>`type`: from `EarlySettings` |
| `EarlySettings` | Switches read straight from the file before the loader has read it, for mixin plugins.<br>*If it fails:* the value given for that. | `isOn`: what the file says<br>`type`: NeoForge's kind of file; COMMON is LOCAL from 26.3 on |

### [`platform/`](../src/main/java/net/bichal/mods/celeris/platform/): What the loader knows

| Class | What for | Its parts |
|---|---|---|
| `Mods` | What the loader knows. Most of it works while mixins are being chosen.<br>*If it fails:* a mod counts as absent, a version as unknown. | `isLoaded` / `first` / `nameOf` / `versionOf`: installed mods<br>`gameVersion` / `loader` / `gameDir` / `configDir`<br>`hasClass`: whether a class exists here<br>`compareVersions`: by their numbers |

### [`health/`](../src/main/java/net/bichal/mods/celeris/health/): Turning off what fails

| Class | What for | Its parts |
|---|---|---|
| `Failsafe` | Turns off the part of a mod that fails, instead of the game: tried before its first use, guarded in every one, blamed by the stack.<br>*Thread:* any. | `guard` / `always`: run what belongs to a part<br>`ok` / `failed`: whether it can be used<br>`fail` / `report`: it threw, or gave up<br>`override`: what a setting counts as while its part is off<br>`start`: turns off what crashed the game the last time<br>`retry`: the player wants it back |
| `CrashReports` | Whose fault the last crash was, by the game's and Java's reports.<br>*Keeps:* `config/&lt;mod&gt;-crashes.properties`. | `read`: the parts that stay off<br>`forgive`: one that is turned on again<br>`blame`: the part a stack is in, among its first eight places |

### [`util/`](../src/main/java/net/bichal/mods/celeris/util/): Files, native libraries and threads

| Class | What for | Its parts |
|---|---|---|
| `AtomicFiles` | Writes a file through a temporary one moved into place.<br>*Thread:* any.<br>*If it fails:* on Windows it tries again for about a second while somebody has the file open; then throws IOException and deletes the temporary file. | `write(Path, byte[])`: replace the file or link target<br>`write(Path, Content)`: same, content written to a FileChannel |
| `NativeLibraries` | Unpacks a jar's native library into a per-user cache named by content hash.<br>*Keeps:* the extracted paths, by the class that asks.<br>*If it fails:* temp directory, else throws. | `platform`: `os-arch` folder name, or null (32-bit, Android)<br>`isWindows / isMac`: OS checks<br>`extract`: path of `natives/&lt;platform>/&lt;file>`, once per JVM |
| `LoadFailures` | Collects why backend candidates failed, for one log line. | `add`: adds a reason or a throwable's cause<br>`cause`: unwraps initializer and reflection wrappers |
| `RawMemory` | Aligned zeroed off-heap blocks on `Unsafe`.<br>*Keeps:* each block until the caller calls `free`.<br>*If it fails:* OutOfMemoryError or IllegalArgumentException. | `allocate`: size and power-of-two alignment<br>`free`: releases; not guarded against double free<br>`probe`: round-trip test of Unsafe<br>`UNSAFE / BYTE_ARRAY_BASE`: shared accessors |
| `Parallel` | Splits a loop over the shared worker threads, with the caller working alongside.<br>*If it fails:* or if they are busy, the caller does all of it. | `forEach`: runs every chunk and returns when all are done |

### [`util/math/`](../src/main/java/net/bichal/mods/celeris/util/math/): Bits and tables

| Class | What for | Its parts |
|---|---|---|
| `BranchlessTables` | Direction tables and power-of-two arithmetic. | `opposite`: opposite direction index<br>`stepX / stepY / stepZ`: unit step of a direction<br>`isPowerOfTwo`: positive powers only<br>`alignUp`: int and long |
| `LocalBlockPos32` | Section-local block position packed in 12 bits. | `pack`: x, y, z in 0-15<br>`unpackX / unpackY / unpackZ`: axes<br>`offset`: step with wrap mod 16 |
| `StateBitmask` | 64-bit block-state descriptor: id plus flags. | `pack`: builds it<br>`stateId / isSolid / hasCapability ...`: accessors<br>`with...`: setters<br>`isStructuralChange`: id or capability bit differs |

### [`core/memory/`](../src/main/java/net/bichal/mods/celeris/core/memory/): Codecs

| Class | What for | Its parts |
|---|---|---|
| `MemoryBus` | Off-heap channels addressed by int id on the selected backend.<br>*Thread:* open/close from any thread; closing a channel in use is a caller bug.<br>*Keeps:* one allocation per channel, freed by `closeChannel` or `close`.<br>*If it fails:* unknown channel or closed bus throws. | `openChannel`: allocate (default 1 MiB)<br>`readLong` / `writeLong`: access<br>`copyFromHeap` / `copyToHeap`: bulk<br>`closeChannel` / `close`: free |
| `CompressionCodec` | Interface for block compression over backend handles. | `compressBound`: destination size<br>`compress` / `decompress`: return bytes written<br>`name`: for logs |
| `CelerisCodecs` | Picks the JVM's local codec (zstd JNI, zstd FFM, else deflate) and the wire codec (always deflate).<br>*Keeps:* static codec singletons.<br>*If it fails:* a binding that fails its round-trip self-test is skipped; reasons logged once. | `compressionCodec`: local codec<br>`wireCodec`: network codec<br>`isNativeActive`: whether zstd is in use |
| `PacketPipeline` | Compresses packet payloads above a threshold into reused scratch memory.<br>*Thread:* not thread-safe.<br>*Keeps:* two growing off-heap buffers, freed by `close()`; returned frames point into them.<br>*If it fails:* incompressible input passes through; size mismatch on decode throws. | `encodeOutbound`: compress if smaller<br>`decodeInbound`: decompress to the declared size<br>`close`: free scratch |
| `ZstdCompressionCodec` | zstd over raw addresses through either binding, with pooled contexts.<br>*Thread:* any.<br>*Keeps:* idle native contexts until `releaseIdleContexts` or JVM exit.<br>*If it fails:* zstd errors and backends without addresses throw `IllegalStateException`. | `compress` / `decompress`: one native call<br>`compressBound`: computed in Java<br>`nativeVersion` / `bindingName`: info<br>`releaseIdleContexts`: empties the pools |
| `ZstdBinding` | Package interface for the libzstd calls with pointers as longs. | `createCCtx` / `freeCCtx`, `createDCtx` / `freeDCtx`: contexts<br>`compress` / `decompress`: raw libzstd results |
| `ZstdJniBinding` | `ZstdBinding` over JNI, no launch flag needed.<br>*Keeps:* the loaded library.<br>*If it fails:* class init throws where there is no library. | `INSTANCE`: singleton<br>native methods mirroring `ZstdBinding` |
| `ZstdFfmBinding` | `ZstdBinding` over FFM downcalls (`ffm` source set), loaded by name.<br>*Keeps:* method handles and a global-arena library lookup.<br>*If it fails:* missing library or symbol throws at class init. | `compress` / `decompress`: `ZSTD_compressCCtx` / `ZSTD_decompressDCtx`<br>context create/free downcalls |
| `StreamCompression` | Streams whose pieces are compressed against those before, in zstd or the JDK's raw deflate.<br>*Thread:* one per stream; `close` from any.<br>*Keeps:* native memory until `close`, or until it is collected.<br>*If it fails:* `isAvailable` is false without the library; damaged data or a window over the limit throws `IllegalStateException`. | `compressor`: level 1-22 and window<br>`decompressor`: largest window accepted<br>`compress` / `decompress`: false while the destination is full<br>`memory`: bytes held |
| `ZstdStreamJniBinding` | JNI declarations for zstd streams on direct buffers; no argument checks.<br>*If it fails:* `UnsatisfiedLinkError` at class load. | create and size of each end<br>`nativeCompress` / `nativeDecompress`: bytes read and written in one long |
| `SectionCoder` | Codes 16³ sections of blocks and their light by their neighbours, with the same bytes as the Java code in Fast Packets.<br>*Thread:* one per stream; `close` from any.<br>*Keeps:* 0.5 MB of native memory until `close`, or until it is collected.<br>*If it fails:* `isAvailable` is false without the library; damaged data gives other blocks or false. | `start` / `finish`: writing<br>`open`: reading<br>`unpack`: a section as the game packs it<br>`takeBlocks`, `writeBlocks` / `readBlocks`: the blocks of a section, and their hash<br>`takeLight`, `writeLight` / `readLight` / `passLight`: its light<br>`flag`, `number`: what the caller has to say in between<br>`ground`: dark below the next light |
| `ZstdLibrary` | Locates the bundled libzstd for both bindings and libdeflate. | `fileName`: per OS<br>`path`: extracts from the jar<br>`Jni.load`: loads it once for all that is JNI<br>`register`: with the cleaner that all of it shares |
| `NativeContextPool` | Lock-free bounded pool of native context pointers.<br>*Keeps:* idle contexts until `clear()` or exit.<br>*If it fails:* factory returning 0 throws `OutOfMemoryError`; a full pool frees the returned context. | `acquire` / `release`: borrow and return<br>`clear`: free idle<br>`defaultCapacity`: 4 to 16 |
| `NativeDeflate` | Whole-buffer zlib-format deflate through libdeflate.<br>*Thread:* any.<br>*Keeps:* static pools of compressors per level and decompressors.<br>*If it fails:* `available()` is false (no library, compat mode, `-Dceleris.deflate=java`); callers use the JDK. | `available`: probe result<br>`bound`: worst-case size<br>`compress`: arrays or addresses, 0 if it does not fit<br>`decompress`: size, `BAD_DATA` or `NO_SPACE` |
| `SectionCoderJniBinding` | JNI declarations of `SectionCoder` inside the bundled libzstd; no argument checks.<br>*If it fails:* `UnsatisfiedLinkError` at class load. | one function for each step of `SectionCoder` |
| `DeflateJniBinding` | JNI declarations for libdeflate inside the bundled libzstd; no argument checks.<br>*If it fails:* `UnsatisfiedLinkError` at class load. | compressor/decompressor create and free<br>compress/decompress on addresses or arrays, and from an array to an address |
| `HeapDeflate` | Deflate between heap arrays, libdeflate or the JDK with per-thread state. Owns both loops over the JDK's.<br>*Thread:* any.<br>*Keeps:* per-thread Deflaters, Inflater and scratch up to 1 MiB, released by their cleaners.<br>*If it fails:* malformed, truncated or oversized input throws `IllegalStateException`. | `deflateIfSmaller`: null if not smaller<br>`inflateExactly`: fills dst exactly<br>`finish` / `inflateAll`: the loops, over any `ByteBuffer`<br>`deflateLevel`: maps zstd 1-22 to 1-9 |
| `DeflateCompressionCodec` | Deflate `CompressionCodec`: network format and local fallback.<br>*Thread:* any.<br>*If it fails:* overflow, truncation or bad data throws `IllegalStateException`. | `compress` / `decompress`: libdeflate by address, else JDK via buffer view or scratch<br>`compressBound`: upper bound |
| `DeflateStreams` | Stream wrappers over whole-buffer libdeflate, used for chunk save/load.<br>*Thread:* one per stream.<br>*If it fails:* damaged or over 64 MiB input goes to the JDK `InflaterInputStream`; a failed compress throws without closing the target. | `deflating`: buffers, compresses on close<br>`inflating`: decompresses everything up front |
| `BufferCodec` | Whole buffers through the local codec, for files that this computer alone reads, such as a cache.<br>*Thread:* any.<br>*If it fails:* null, never an exception. | `compress`: one buffer, or several as if they were one; null if not smaller<br>`decompress`: null if it does not decode |

### [`core/memory/backend/`](../src/main/java/net/bichal/mods/celeris/core/memory/backend/): Memory outside the heap

| Class | What for | Its parts |
|---|---|---|
| `MemoryBackend` | Interface for off-heap storage addressed by long handles.<br>*Thread:* allocate/free from any thread; access rules are the caller's.<br>*If it fails:* freed handle throws `IllegalStateException`. | `allocate` / `free`: lifetime<br>get/set and acquire/release accessors<br>`copy`, `copyFromHeap`, `copyToHeap`, `fill`: bulk<br>`rawAddress` / `supportsRawAddress`: for native code<br>`byteBuffer` / `nativeSegment`: optional views<br>`copyView`: one that is only for copying |
| `CelerisRuntime` | Picks the JVM-wide backend: FFM, then Unsafe, then heap.<br>*Keeps:* the static backend, never closed.<br>*If it fails:* falls back to heap and logs the reasons. | `backend`: the instance<br>`isFfmActive`: whether it is FFM<br>`isCompatModeForced`: `-Dceleris.compatMode` |
| `HandleSlots` | Slot free list and generation-tagged handle encoding shared by the three backends.<br>*Thread:* under the backend's table lock. | `peek` / `take` / `release`: slots<br>`handle` / `slot` / `generation` / `nextGeneration`: encoding |
| `FfmMemoryBackend` | FFM backend (`ffm` source set), one shared arena per allocation.<br>*Keeps:* arenas, and up to 16 freed blocks (8 MB) for the next allocations, as closing an arena stops every thread; `close` closes all.<br>*If it fails:* late access throws `IllegalStateException`. | `segmentOf`: handle to segment<br>`rawAddress`: bounds-checked address<br>`allocate` / `free` / `close`: lifetime |
| `UnsafeMemoryBackend` | `sun.misc.Unsafe` backend for Java 21 without flags.<br>*Keeps:* native blocks freed by `free` or `close`.<br>*If it fails:* bad handle or range throws; a free racing an access can crash the JVM. | `allocate` / `free` / `close`: lifetime<br>`rawAddress`: bounds-checked address |
| `HeapMemoryBackend` | Compat backend on direct `ByteBuffer`s.<br>*Keeps:* direct buffers, reclaimed by GC after `free`.<br>*If it fails:* no raw addresses, so no zstd. | `allocate` / `free` / `close`: lifetime<br>`byteBuffer`: view used by deflate |

### [`core/concurrency/`](../src/main/java/net/bichal/mods/celeris/core/concurrency/): The ring buffer

| Class | What for | Its parts |
|---|---|---|
| `MpscRingBuffer` | Fixed-capacity lock-free multi-producer / single-consumer ring of fixed-width slots, 8-byte values on a fast path.<br>*Thread:* any number of producers; exactly one consumer.<br>*Keeps:* one `long[]` until `close()`.<br>*If it fails:* full ring returns false/-1; a reserved slot that is never published stalls the consumer. | `tryPublish`: publishes a value, false when full<br>`tryConsume`: takes the next value or a sentinel<br>`tryConsumeBatch`: drains many with one cursor release<br>`reserveSlot` / `publishReserved` / `publishReservedNoPayload`: two-step publish for side arrays keyed by slot<br>`peekIndexedNoPayload` / `releaseConsumedNoPayload`: two-step consume<br>`size`: approximate backlog |

### [`core/dirty/`](../src/main/java/net/bichal/mods/celeris/core/dirty/): What has to be looked at again

| Class | What for | Its parts |
|---|---|---|
| `DirtyQueue` | Interface for a deduplicated queue of dense node indices awaiting re-evaluation. | `markDirty`: enqueue, no-op if pending<br>`poll`: next index or -1<br>`isIdle` / `pendingCount`: backlog state |
| `LongRingDirtyQueue` | `DirtyQueue` over `MpscRingBuffer` with a chunked presence bitset.<br>*Thread:* `markDirty` from any thread, `poll` from one.<br>*Keeps:* a ring (default 65536 slots) until `close()`.<br>*If it fails:* a full ring spills to an on-heap overflow list; nothing is dropped. | `markDirty`: sets the bit, publishes or spills<br>`poll`: ring first, then overflow; clears the bit<br>`close`: frees the ring |

### [`core/format/`](../src/main/java/net/bichal/mods/celeris/core/format/): Headers of saved data

| Class | What for | Its parts |
|---|---|---|
| `StateFormat` | Magic + version header for binary blobs that must keep loading older data.<br>*If it fails:* `readHeader` returns a negative code and leaves the position. | `writeHeader`: writes magic and version<br>`readHeader`: returns the version or `BAD_MAGIC` / `TOO_NEW` / `TRUNCATED`<br>`magic`: int from four characters |

### [`core/spatial/`](../src/main/java/net/bichal/mods/celeris/core/spatial/): Nearest items

| Class | What for | Its parts |
|---|---|---|
| `Nearest3` | Three nearest points on flat int arrays with the vanilla aquifer tie order.<br>*If it fails:* not checked: fewer than 3 points gives repeated indices, distances overflow past about 23000. | `search`: packed indices of the three nearest (n &lt;= 255)<br>`first` / `second` / `third`: unpack<br>`distanceSq`: squared distance to point i |

### [`core/topology/`](../src/main/java/net/bichal/mods/celeris/core/topology/): Which nodes touch

| Class | What for | Its parts |
|---|---|---|
| `NodeId` | Opaque 64-bit node identifier with the `BlockPos#asLong` bit layout.<br>*If it fails:* `pack` wraps out-of-range coordinates silently; `packChecked` throws. | `pack` / `packRaw` / `packChecked`: build<br>`xOf` / `yOf` / `zOf`: unpack<br>`stepRaw` / `step`: neighbour in a direction, one addition within its bits<br>`directionTo`: the direction of an adjacent position<br>`inRange`: range test |
| `NodeIdCodec` | Converts between a packed world position and `NodeId`. | `of`: wrap<br>`toPackedPosition`: unwrap |
| `ConnectionMask` | Six-bit record of which directions a node connects to; other bits are dropped. | `has` / `with` / `count`: bit operations |
| `NetworkTopology` | Interface for node adjacency shared by the segmented and discrete graphs. | `addNode` / `removeNode` / `updateConnections`: mutate<br>`denseIndexOf` / `nodeIdAt`: id and dense index<br>`neighborDenseIndices`: reciprocal neighbours into an int array<br>`connectionBitsAt` / `neighborInDirection`: of a node by its index<br>`denseCapacity`: size for parallel arrays |
| `NetworkTopologyImpl` | Array-backed topology with a fastutil id map, the neighbors of each node and reuse of freed indices.<br>*Thread:* not thread-safe.<br>*If it fails:* unknown ids give -1, `NONE` or no neighbours. | `addNode`: insert or update<br>`removeNode`: frees the index for reuse<br>`neighborDenseIndices`: reads what is kept<br>`join`: brings a node and its neighbors up to date |

### [`graph/segmented/`](../src/main/java/net/bichal/mods/celeris/graph/segmented/): Networks of straight runs (pipes)

| Class | What for | Its parts |
|---|---|---|
| `GraphNodeState` | Package-private predicates on a 6-bit connection mask. | `isJunction`: anything but a straight pair<br>`has`: whether it has a direction |
| `GraphSegment` | A fused straight run between two junctions, with its payload. | `id`: stable key for the network<br>`rawPositionAt`: packed position without allocation<br>`BY_START`: the canonical order, whatever history built the graph |
| `GraphSegmentImpl` | Segment stored as packed longs.<br>*Thread:* the graph's. | `positions`: list view that creates `NodeId` on read<br>`compareRun`: same run, reversed or different |
| `PayloadMigrator` | Hook that moves payload state when segments are split, merged or rebuilt.<br>*Thread:* the mutating thread; must not mutate the graph. | `migrate`: removed and created segments, lists reused between calls |
| `SegmentGraphListener` | Notifications of segment changes and dirty payloads.<br>*Thread:* the graph's; must not mutate it. | `segmentCreated` / `segmentRemoved`: net changes<br>`payloadDirty`: from `flushDirty` |
| `SegmentStateCodec` | Turns one segment payload into bytes and back.<br>*If it fails:* `read` throws `IllegalArgumentException` or underflow and the record is skipped. | `formatVersion`: version written<br>`maxSize`: upper bound<br>`write` / `read`: payload only, `reversed` for the opposite orientation |
| `SegmentStateIO` | Saves and restores all payloads, matched by position.<br>*Thread:* the graph's.<br>*If it fails:* corrupt records are counted, a bad header rejects the blob; nothing is thrown for malformed data. | `maxBytes`: buffer size<br>`write`: canonical order<br>`read`: applies records, hands the rest to `Unmatched` |
| `SegmentedGraph` | Contract for a pipe or wire network with straight runs fused.<br>*Thread:* one thread, reads included. | `addNode` / `addNodes` / `removeNode` / `updateConnections`: mutate<br>`segments` / `segmentByIndex`: live view<br>`branchAt` / `forEachBranchAt`: segments at a node<br>`structureVersion`: changes with the segment set<br>`markPayloadDirty` / `flushDirty`: change reporting |
| `SegmentedGraphImpl` | Default graph. A change drops the segments its node is on and traces only those again; no other can change with it.<br>*Thread:* one thread.<br>*Keeps:* what is at each node, by the topology's index: up to six segments at a junction, one in a run.<br>*If it fails:* mutating from a migrator or listener callback throws `IllegalStateException`. | `addNodes`: bulk load with one fusion pass<br>`setNode`: what `addNode` and `updateConnections` both are<br>`traceThrough` / `traceSegment`: the run through a node, or from a junction<br>`segmentAt`: segment at any position<br>`endMutation`: reports the net change |

### [`graph/discrete/`](../src/main/java/net/bichal/mods/celeris/graph/discrete/): Networks of single nodes (signals)

| Class | What for | Its parts |
|---|---|---|
| `DiscreteGraph` | Contract for a network where every node holds its own signal level (0-15).<br>*Thread:* server thread. | `addNode` / `removeNode` / `updateConnections`: change the topology<br>`setSourceLevel`: makes a node a source with a fixed level<br>`clearSource`: back to an ordinary node<br>`signalLevelAt`: reads a level<br>`addListener`: subscribes to level changes |
| `DiscreteGraphImpl` | Default graph over `NetworkTopology`, `DiscreteNodeStore`, `DirtyQueue` and the solver; it never propagates by itself.<br>*Thread:* server thread.<br>*Keeps:* nothing of its own; the caller closes the node store and the queue it passed in. | `solver` / `dirtyQueue`: what the pipeline solver drives<br>`addNode`: registers a node, or registers it again and reports what it lost<br>`updateConnections`: nothing to do if they are the same<br>`setSourceLevel`: writes the level and notifies at once |
| `DiscreteGraphListener` | Callback for a node whose level changed.<br>*Thread:* the propagating or mutating thread. | `onLevelChanged`: id, old level, new level |
| `DiscreteNodeStore` | One byte per dense node index: level and source bit.<br>*Thread:* server thread.<br>*Keeps:* one array until `close`. | `packedState`: both fields in one read<br>`signalLevel` / `setSignalLevel`: level<br>`setSource`: source bit<br>`clear`: zeroes a slot<br>`ensureCapacity`: grows the array |
| `PropagationBudget` | Cap on the nodes one propagation pass takes. | `maxNodesPerPass`: the cap<br>`standard`: 4096 |
| `SignalSolver` | Brings levels up to date as the game's light does: what lost its source goes dark first, then the light that is left comes back in from the strongest. Looks only at what changes and what is next to it.<br>*Thread:* server thread.<br>*Keeps:* scratch arrays sized to the budget and a table by dense index.<br>*If it fails:* nodes beyond the budget stay dirty for the next pass. | `propagate`: one pass, returns how many nodes have another level<br>`darkenIfUnfed` / `light`: the two halves<br>`report`: tells listeners once per node, with the level it had |

### [`pipeline/`](../src/main/java/net/bichal/mods/celeris/pipeline/): What is ticked

| Class | What for | Its parts |
|---|---|---|
| `PipelineSolver` | Common contract of the per-tick solvers. | `tick`: one server tick<br>`isIdle`: no pending work<br>`name`: label |

### [`pipeline/transit/`](../src/main/java/net/bichal/mods/celeris/pipeline/transit/): Items travelling through pipes

| Class | What for | Its parts |
|---|---|---|
| `FilterRouter` | Removes exits whose filter rejects the item, then delegates.<br>*If it fails:* with no accepting exit the item waits. | `route`: filtered choice<br>`ExitFilter.accepts`: per exit and item |
| `JunctionRouter` | Chooses the exit of an item at a node; must be deterministic and allocation-free. | `route`: a candidate direction or -1<br>`committed`: exit that accepted<br>`networkChanged`: time to forget nodes that are gone |
| `PriorityRouter` | Highest priority exit, ties to the lowest direction.<br>*Keeps:* no state. | `route`: the choice<br>`Priorities.priority`: per node and exit |
| `RoundRobinRouter` | Cycles the exits of each node.<br>*Keeps:* one map entry per node that routed, until the node is gone. | `route`: next after the last used<br>`committed`: moves the cursor |
| `TransitConfig` | Item spacing and default speed, validated positive and finite. | `defaults`: 0.25 blocks, 0.1 blocks per tick |
| `TransitDeltaRecorder` | Turns transit events into `TransitDelta` messages.<br>*Thread:* the graph's. | `drain`: flushes to the sink<br>`pending`: operations held<br>`droppedOperations`: operations the writer refused |
| `TransitEndpoints` | Where items leave the network.<br>*If it fails:* a refused item waits. | `terminalMask`: terminal directions<br>`deliver`: hands over an item<br>`NONE`: no terminals |
| `TransitEvents` | Stream of item movements for mirrors.<br>*Thread:* the graph's. | `itemEntered` / `itemLeft`: enter and leave a queue<br>`itemSpeedChanged`: new speed<br>`queueBlocked`: head waiting |
| `TransitMigrator` | Re-places items on new segments after a graph change.<br>*Thread:* the graph's.<br>*Keeps:* orphan arrays until the next tick.<br>*If it fails:* unplaced items go to `LostSink`. | `migrate`: moves queues<br>`flushOrphans`: reports losses<br>`setEvents`: mirrors the moves |
| `TransitPayload` | Segment payload: one queue per direction. | `forward` / `backward`: queues<br>`isEmpty`: both empty |
| `TransitQueue` | Items of one direction as parallel arrays, head first.<br>*Thread:* the graph's. | `progressAt` / `speedAt` / `handleAt`: read<br>`setSpeedAt`: change speed<br>`addTail` / `removeHead`: edit, without moving the rest<br>`sortByProgress`: after several were added<br>`isBlocked`: head waiting |
| `TransitSolver` | Advances, spaces and routes items over a segmented graph, deterministically.<br>*Thread:* one thread; optional workers share the advance pass.<br>*Keeps:* a sorted segment copy and arrival arrays; workers are not owned. | `bind` / `recountItems`: attach and count<br>`insert`: add an item<br>`setItemSpeed`: change one<br>`tick`: advance and route<br>`setWorkers`: parallel pass<br>`liveItems`: items in flight |
| `TransitStateCodec` | 12 bytes per item, both directions.<br>*If it fails:* a malformed record leaves the payload unchanged. | `write`: queues<br>`read`: decodes, then replaces, swapping if reversed |

### [`pipeline/discrete/`](../src/main/java/net/bichal/mods/celeris/pipeline/discrete/): Signals, each tick

| Class | What for | Its parts |
|---|---|---|
| `EventDrivenPipelineSolver` | `PipelineSolver` type for the discrete graph. | - |
| `EventDrivenPipelineSolverImpl` | Runs `SignalSolver` passes until nothing is dirty, at most 64 per tick.<br>*Thread:* server thread. | `tick`: the loop<br>`isIdle`: dirty queue empty |

### [`pipeline/continuous/`](../src/main/java/net/bichal/mods/celeris/pipeline/continuous/): Rates over runs

| Class | What for | Its parts |
|---|---|---|
| `SIMDPipelineSolver` | Batch ticking of per-segment float state. | `bind`: graph and extractor |
| `SIMDPipelineSolverImpl` | Gathers all segments into arrays, adds flow to level through `VectorOperations`, scatters back.<br>*Thread:* the graph's.<br>*If it fails:* throws if `gather` does not add exactly one entry. | `tick`: gather, add, overflow mask (level above 1.0), scatter |
| `SegmentTickBatch` | Growable arrays of flow rate, level and overflow flag.<br>*Thread:* not thread-safe. | `add`: one segment<br>`Extractor.gather` / `scatter`: payload to batch and back |

### [`physics/`](../src/main/java/net/bichal/mods/celeris/physics/): Batches of bodies

| Class | What for | Its parts |
|---|---|---|
| `CelerisPhysics` | Entry point; picks the engine once per JVM and owns the shared worker pool.<br>*Thread:* any; selection and pool creation are synchronized.<br>*Keeps:* static factory, static `ChunkWorkers` (daemon threads, never closed), set of mods that asked for native.<br>*If it fails:* native load failure falls back to the Java kernel; `-Dceleris.physics.engine=off` makes `newBatch`/`newTerrain` throw. | `allowNative`: a mod opts into the C++ kernel, only before selection<br>`newBatch`: creates a body batch<br>`newTerrain`: creates a voxel window<br>`isAvailable` / `engineName`: trigger selection<br>`workers`: lazily started shared pool (`celeris.physics.threads`) |
| `PhysicsFactory` | Creates batches and terrain for one engine. | `newBatch`, `newTerrain`, `engineName` |
| `HeapPhysicsFactory` | Factory of the pure-Java engine. | `newBatch`: `HeapBodyBatch`<br>`newTerrain`: `HeapTerrain` |
| `JniPhysicsFactory` | Factory of the JNI native engine, loaded by reflection.<br>*If it fails:* constructor throws when the library or Unsafe is unavailable; the next engine is tried. | `newBatch`: `JniBodyBatch`<br>`newTerrain`: `JniTerrain` |
| `BodyBatch` | Interface of a dense SoA batch of bodies with swap-remove slots.<br>*Thread:* one owner thread; `step` fans out and joins.<br>*Keeps:* engine storage until `close`. | `add` / `remove`: append, swap-remove (returns moved slot)<br>`step`: one tick, returns deferred count<br>`deferred`: slot to run in vanilla<br>`broadphase`: overlapping pairs, optionally stopped at `pairCapacity` |
| `AbstractBodyBatch` | Shared slot bookkeeping, accessors and chunked parallel step of the three batches. | `add`, `remove`: slot management<br>`step`: splits into units, runs on `ChunkWorkers` or inline, compacts deferred lists<br>`run`: one chunk<br>`initPadding`: factors 1.0 in padding lanes |
| `HeapBodyBatch` | Batch on Java arrays.<br>*If it fails:* once closed, `step` and `broadphase` throw as the native one does. | `stepChunk`: `JavaPhysicsKernel.step`<br>`broadphase`: Java broadphase<br>`pairA` / `pairB`: stored pairs |
| `JniBodyBatch` | Batch over one aligned off-heap block, accessed with Unsafe, stepped through JNI.<br>*Keeps:* `RawMemory` block, freed by `close`.<br>*If it fails:* slot access after `close` throws. | `checkLimit`: bound for every Unsafe access<br>`stepChunk`: JNI step<br>`broadphase`: JNI broadphase<br>`close`: idempotent free |
| `TerrainView` | Interface of the paged voxel window the kernels collide against.<br>*Thread:* must not be modified during a `step` that reads it. | `setOrigin`: moves window, drops pages<br>`setSection`: bulk copy of 4096 cells<br>`setCell`: block update<br>`clearSection`: page back to pool<br>`solidClass`: friction to cell class |
| `AbstractTerrain` | Shared directory, page pool, free list and friction table logic of the three terrains. | `dirIndex`: section to directory slot, -1 outside<br>`pageFor`: finds or allocates a page<br>`growPages`: doubles the pool<br>`local`: cell index in a page |
| `NativeTerrain` | What the two terrains for the native kernel share: where everything is in the `cp_terrain` header, and how it starts. | `initTables`: directory, friction and sizes<br>`originChanged`: mirrors origin |
| `HeapTerrain` | Terrain on Java arrays.<br>*If it fails:* page pool is limited to one `byte[]` (under 524288 pages), else `IllegalStateException`. | `resizePages`: `Arrays.copyOf`<br>`close`: drops pages, directory to -1 |
| `JniTerrain` | Terrain in Unsafe memory with a `cp_terrain` header for the native kernel.<br>*Keeps:* tables block and pages block, freed by `close`.<br>*If it fails:* access after `close` throws. | `header`: address of the struct<br>`resizePages`: copies to a new block, updates header<br>`headerInt`: writes a field of it |
| `CellClass` | Cell byte values: air, complex (deferred), solid 1..254 as friction index. | `isSolid`: not air and not complex |
| `TerrainQuery` | Block questions answered from the snapshot instead of the level.<br>*If it fails:* `UNKNOWN` or false on complex or unloaded cells; the caller asks the level. | `support`: supporting block of a box<br>`modelled`: whether a closed box has no complex cell<br>`nearestSolid`: search shared with the Java kernel |
| `JavaPhysicsKernel` | Reference kernel: item movement against full cubes and a spatial-hash broadphase; the C++ kernel mirrors it bit for bit.<br>*Thread:* workers and caller, on disjoint chunks.<br>*Keeps:* static `ThreadLocal` scratch, which lets go of the terrain after each chunk.<br>*If it fails:* unmodelled, oversized or out-of-range bodies are deferred. | `step`: gravity, collide, drag for a chunk<br>`collideBody`: one body<br>`sweep`: clips motion along an axis<br>`findSupport`: supporting block<br>`broadphase`: hash chains, by the bodies there are<br>`possiblePair`: whether a small batch needs it at all |
| `NativeKernel` | What the JNI and FFM bindings share. | `extractLibrary`: unpacks the library<br>`checkAbi`: version and layout signature<br>`checkStep` / `checkBroadphase`: -1 to exception<br>`applyRequested` / `force`: `celeris.physics.isa`<br>`supported`: ISAs on this CPU (tests) |
| `JniPhysicsKernel` | Static JNI binding of `celeris_physics`.<br>*Keeps:* loaded library for the JVM's life.<br>*If it fails:* class init throws; selection moves on. | `step`: one work unit<br>`broadphase`: pair search<br>`ISA`: active/forced ISA control |
| `SegmentPhysicsFactory` | Factory of the FFM native engine (ffm source set). | `newBatch`: `SegmentBodyBatch`<br>`newTerrain`: `SegmentTerrain`<br>`kernel`: for tests |
| `PhysicsKernel` | Interface of a step/broadphase over a `MemorySegment` slab. | `step`, `broadphase`, `name` |
| `NativePhysicsKernel` | FFM binding with ordinary downcalls, which hold no safepoint up.<br>*Keeps:* library in `Arena.global()`.<br>*If it fails:* constructor throws; Java kernel is used. | `step`: `cp_step`<br>`broadphase`: `cp_broadphase`<br>`activeIsa` / `forceIsa`: ISA control |
| `SegmentBodyBatch` | Batch over one block of a shared arena.<br>*Keeps:* `Arena.ofShared`, closed by `close`. | `stepChunk`: FFM step<br>`broadphase`: FFM broadphase<br>`close`: idempotent |
| `SegmentTerrain` | Terrain in `MemorySegment`s with the `cp_terrain` header.<br>*Keeps:* tables arena and a separate pages arena, closed by `close`. | `resizePages`: new arena, copy, close old<br>`headerInt`: writes a field of the header |
| `BodyLayout` | Column layout, ABI version and work-unit sizing; mirrors the C header. | `unit`: bodies per work unit<br>`f64Offset` / `u32Offset`: column offsets<br>`blockBytes`: off-heap allocation size<br>`signature`: ABI check value<br>`bucketCount`: hash buckets |
| `BodyFlags` | Bits of the per-body flags column, including the 2-bit tick phase. | `ON_GROUND`, `MOVED`, `DEFERRED`, `HELD`<br>`withPhase`: sets the phase |
| `BodyParams` | Per-entity-type constants (record) copied into columns on `add`. | `ITEM`: item entity values<br>`ENTITY_BELOW_OFFSET` |
| `PhysicsMode` | Integration order: vanilla-exact or fused multiply-add. | `VANILLA`, `FUSED`<br>`RULE_SMALL_MOVES`: newer `Entity.move` rule |
| `ChunkWorkers` | Allocation-free fork-join over chunk indices, up to 4 concurrent runs; also used by `TransitSolver`.<br>*Thread:* any; refused from inside a chunk task.<br>*Keeps:* daemon threads until `close`.<br>*If it fails:* a throwing chunk is rethrown to the caller as `IllegalStateException`. | `run`: runs or throws<br>`tryRun`: false when refused<br>`drain`: claims chunks by CAS<br>`workerLoop`: spin then park |
| `EntityBodyBridge` | Keeps game entities and batch bodies in sync per tick.<br>*Thread:* the batch owner thread.<br>*Keeps:* strong references to registered entities until they leave or `close`, which also closes the batch. | `register` / `unregister`: add, deferred removal during a tick<br>`markDirty`: re-read before next step<br>`tick`: sync in, step, vanilla fallback, sync out<br>`Accessor`: entity glue |

### [`network/`](../src/main/java/net/bichal/mods/celeris/network/): Compressed payloads

| Class | What for | Its parts |
|---|---|---|
| `PayloadCompression` | Byte-array deflate compression for mod payloads, with size caps.<br>*Thread:* any.<br>*If it fails:* IllegalArgumentException for bad headers or over 1 MiB on the wire, IllegalStateException for bad data. | `compress`: threshold 256 and the user's level, or explicit threshold and 1-22 level<br>`compressOwned`: same without copying uncompressed input<br>`validate`: cheap header check for the network thread<br>`decompress / decompressOwned`: inflate to the declared size, at most 8 MiB |
| `CompressedPayload` | Record of bytes, compressed flag and original size, with its wire codec. | `STREAM_CODEC`: 1.20.5+ codec<br>`write / read`: same bytes on 1.20.4 and older<br>`MAX_COMPRESSED_PAYLOAD_SIZE`: 1 MiB |
| `PacketDeflate` | The game's packet compression format on native deflate.<br>*Thread:* Netty.<br>*If it fails:* `decode` returns null and reads nothing; `encode` throws. | `takes`: whether this size is compressed natively<br>`encode`: VarInt size plus zlib body, direct memory when available<br>`decode`: into a new direct buffer of the declared size |
| `TransitDeltaPackets` | Compression and safe decoding of `TransitDelta` messages.<br>*If it fails:* returns false, nothing applied. | `encode`: `PayloadCompression.compress`<br>`decode`: size checks, inflate, `TransitDelta.read` |

### [`framework/async/`](../src/main/java/net/bichal/mods/celeris/framework/async/): Results of other threads

| Class | What for | Its parts |
|---|---|---|
| `AsyncResultQueue` | Hands results from worker threads to one consumer thread without per-item allocation.<br>*Thread:* `offer` any; `drainTo` one.<br>*Keeps:* a ring until `close`.<br>*If it fails:* `offer` returns false when full. | `offer`: reserves a slot, stores the object, publishes<br>`drainTo`: consumes up to `maxItems` in order<br>`capacity`: power of two<br>`close`: frees the ring |

### [`framework/ticking/`](../src/main/java/net/bichal/mods/celeris/framework/ticking/): Skipping ticks

| Class | What for | Its parts |
|---|---|---|
| `IdleTickFilter` | Lets a block entity stop ticking after 20 idle ticks. | `shouldTick`: true while active and for 19 idle ticks after<br>`forceWake`: restarts the idle count |

### [`framework/query/`](../src/main/java/net/bichal/mods/celeris/framework/query/): Queries kept for some ticks

| Class | What for | Its parts |
|---|---|---|
| `ThrottledQueryCache` | Caches a per-key query result for N ticks.<br>*Thread:* any; a concurrent miss may run the query twice.<br>*Keeps:* entries until `invalidate`. | `getOrQuery`: cached result while fresh, else runs the query<br>`invalidate / invalidateAll`: drop entries |

### [`framework/capability/`](../src/main/java/net/bichal/mods/celeris/framework/capability/): Capabilities

| Class | What for | Its parts |
|---|---|---|
| `CapabilityInvalidationFilter` | Invalidates capabilities only on structural state changes (one instance per position). | `onStateChange`: calls the consumer on the first call or when id or capability bit changes |
| `SingletonCapabilityRegistry` | One shared capability handler per owner class.<br>*Thread:* any. | `handlerFor`: creates once, returns the same<br>`isRegistered`: whether created |

### [`framework/network/`](../src/main/java/net/bichal/mods/celeris/framework/network/): Who has a screen open

| Class | What for | Its parts |
|---|---|---|
| `ProgressSimulator` | 0-1 progress of fixed-length work computed from game time. | `start`: sets start tick and duration<br>`stop / isRunning`: state<br>`progress`: 0 when stopped, 1 when done |
| `ScreenTracker` | Counts open menus per packed block position.<br>*Thread:* any. | `onScreenOpened / onScreenClosed`: atomic count up and down<br>`hasViewers`: count above zero |

### [`client/`](../src/main/java/net/bichal/mods/celeris/client/): Screens

| Class | What for | Its parts |
|---|---|---|
| `CelerisConfigScreen` | Vanilla-widget settings screen for Fabric (Mod Menu) and NeoForge before 1.21.<br>*Thread:* client. | `init`: level slider, fast-compression toggle (locked if other mods do both), Done<br>`onClose`: saves and returns to the parent screen |
| `CelerisModMenu` | Mod Menu entry point on Fabric; loaded only with Mod Menu. | `getModConfigScreenFactory`: builds `CelerisConfigScreen` |
| `ClientGame` | What a mod asks of the game itself, in the same way on every version: where one jar runs on several, by name.<br>*Thread:* render thread. | `setScreen`: shows a screen, or what is behind it<br>`openFolder`: in the system's file manager<br>`isLoading`: whether the loading screen is on |

### [`client/gl/`](../src/main/java/net/bichal/mods/celeris/client/gl/): OpenGL

| Class | What for | Its parts |
|---|---|---|
| `GlFence` | Tells when the GPU has done everything it was given before.<br>*Thread:* render thread.<br>*Keeps:* a sync object until it is asked and done, or deleted. | `state`: `BUSY`, `DONE` or `FAILED`, waiting at most so long<br>`delete`: safe to call again |
| `GlState` | Everything that drawing something of one's own changes in OpenGL, put back on `close`; the game keeps notes of that state and would not know.<br>*Thread:* render thread.<br>*Keeps:* one empty vertex array for all. | `canDraw`: whether the current program can be put back<br>`clearErrors`: forgets the errors of others<br>`tightPixels`: rows without gaps |
| `GlProgram` | A shader program that is not the game's, compiled in the background where the driver can.<br>*Thread:* render thread.<br>*Keeps:* the program and its shaders until `delete`.<br>*If it fails:* throws with what the driver said. | `ready`: whether it can be used now<br>`use` / `set`: makes it current, sets uniforms<br>`source`: the text of a shader file |
| `SquarePool` | Places in a texture for squares of powers of two (a buddy allocator).<br>*Thread:* one. | `take`: a free square, or -1<br>`give`: back; four free ones become one<br>`x` / `y`: where it is |

### [`mixin/`](../src/main/java/net/bichal/mods/celeris/mixin/): The hooks into the game

| Class | What for | Its parts |
|---|---|---|
| `CelerisMixinPlugin` | Applies the game mixins only with fastGameCompression on and no mod doing the same.<br>*Thread:* mixin bootstrap. | `getMixins`: packet mixins and chunk mixin, or none |

### [`mixin/network/`](../src/main/java/net/bichal/mods/celeris/mixin/network/): Packets

| Class | What for | Its parts |
|---|---|---|
| `CompressionEncoderMixin` | Compresses outgoing packets with native deflate.<br>*Thread:* Netty.<br>*If it fails:* small or oversized packets, or no native library, go to vanilla. | `celeris$encode`: at HEAD of `encode`, delegates to `PacketDeflate` and cancels |
| `CompressionDecoderMixin` | Decompresses incoming packets with native deflate.<br>*Thread:* Netty.<br>*If it fails:* vanilla reads the packet and reports the error. | `celeris$decode`: before the JDK inflater, after vanilla checked the declared size |

### [`mixin/storage/`](../src/main/java/net/bichal/mods/celeris/mixin/storage/): Chunks on disk

| Class | What for | Its parts |
|---|---|---|
| `RegionFileVersionMixin` | Saves and loads deflate chunks through `DeflateStreams`.<br>*Thread:* chunk IO.<br>*If it fails:* no native deflate leaves vanilla streams. | `celeris$deflate`: replaces the output stream for version id 2, level 6<br>`celeris$inflate`: replaces the input stream for version id 2 |

### [`src/main/resources/`](../src/main/resources): What is not code

| File | What for | Its parts |
|---|---|---|
| `celeris.mixins.json` | Mixin config; the lists are empty and the plugin adds the mixins. | `plugin`: `CelerisMixinPlugin`<br>`defaultRequire 0`: a failed injection leaves vanilla |
| `fabric.mod.json` | Fabric metadata, filled in by the build. | `entrypoints`: main and modmenu<br>`icon`: `assets/celeris/icon.png` (128x128)<br>`depends`: loader, Minecraft, Java, Fabric API |
| `META-INF/neoforge.mods.toml` | NeoForge metadata; renamed `mods.toml` before 1.20.5 by the build. | `logoFile`: `assets/celeris/banner.png` (1024x206)<br>`displayTest`: client and server need not match |
| `assets/celeris/lang/en_us.json` | English strings of the settings screens. |  |
| `assets/celeris/lang/es_es.json` | Spanish strings of the settings screens. |  |

### [`native/`](../native): The physics kernel in C++

| File | What for | Its parts |
|---|---|---|
| `celeris_physics.h` | C ABI: columns, flags, cell classes, `cp_terrain`, entry points. | `cp_step`: one tick for a chunk<br>`cp_broadphase`: pair search<br>`cp_force_isa`: process-wide ISA switch<br>`cp_layout_signature`: ABI check |
| `cp_prelude.hpp` | Shared includes and per-ISA function declarations. | `step_fn`, `broadphase_fn` |
| `cp_api.cpp` | Exports, CPU detection, ISA dispatch and argument checks; baseline ISA only.<br>*Keeps:* atomic ISA and function pointers. | `detect_x86`: AVX2/AVX-512 support<br>`best_isa`: AVX2 preferred over AVX-512<br>`cp_step`, `cp_broadphase`: validate (-1) and dispatch |
| `cp_jni.cpp` | JNI wrappers over the C ABI without `jni.h`. | `nativeStep`, `nativeBroadphase`, `JNI_OnLoad` |
| `cp_kernel.inc` | C++ port of the Java kernel, included once per ISA inside an anonymous namespace. | `collide_body`: one body<br>`sweep`, `find_support`<br>`single_page`: fast path within one section<br>`inputs_within`: finite/range check<br>`step_impl`: chunk driver |
| `cp_broadphase.inc` | Spatial-hash broadphase, same order as Java. | `hash_cell`, `possible_pair`, `broadphase_impl` |
| `cp_isa_generic.cpp` | Baseline scalar gravity and drag passes. | `gravity_lanes`, `damp_lanes` |
| `cp_isa_avx2.cpp` | AVX2+FMA passes (4 lanes); default on x86. | `gravity_lanes`, `damp_lanes` |
| `cp_isa_avx512.cpp` | AVX-512 passes (8 lanes); opt-in. | `gravity_lanes`, `damp_lanes` |
| `cp_isa_neon.cpp` | NEON passes (2 lanes, unrolled gravity). | `gravity_lanes`, `damp_lanes` |
| `CMakeLists.txt` | Builds one library per platform with per-file ISA flags and no FP contraction; optional tests. | `cp_selftest`, `cp_fuzz`: ctest<br>`cp_bench`: not on Windows |
| `README.md` | Layout, design rules and build commands of the native kernel. | Design rules, Building |
| `cp_selftest.cpp` | Native test: scenarios, ISA parity with generic, broadphase against brute force. | `scenarios`, `isa_parity`, `broadphase` |
| `cp_fuzz.cpp` | Hostile inputs and malformed calls on every ISA; run under sanitizers in CI. | `hostile_bodies`, `huge_spans`, `malformed_calls` |
| `cp_bench.cpp` | Interleaved step benchmark of several library builds. | `ab`: time ratio<br>`count`: for callgrind |

### [`native/zstd/`](../native/zstd): zstd and libdeflate

| File | What for | Its parts |
|---|---|---|
| `CMakeLists.txt` | Builds one shared library from pinned zstd 1.5.7 and libdeflate 1.25 releases with the JNI shims. | `ZSTD_EXPORTS`: the only zstd symbols exported for FFM<br>`add_test`: runs the two checks<br>`link options`: strips unused code; glibc floor |
| `celeris_zstd_jni.c` | JNI shim over zstd for `ZstdJniBinding`; no JNIEnv calls.<br>*Keeps:* contexts created for Java, freed by its free calls. | `JNI_OnLoad`: JNI 1.8<br>`nativeCreateCCtx / nativeCreateDCtx`: contexts<br>`nativeCompressCCtx / nativeDecompressDCtx`: by address; errors as negative longs |
| `celeris_zstd_jni.h` | Export macros and prototypes of the zstd shim. | `CELERIS_JNI`: mangled name prefix |
| `celeris_deflate_jni.c` | JNI shim over libdeflate for `DeflateJniBinding`, on addresses and on Java arrays: small ones in place, more than 32 KB on a copy, so that the garbage collector is not kept out.<br>*Keeps:* compressors and decompressors, freed from Java. | `nativeCompress / nativeDecompress`: zlib format by address<br>`nativeCompressArray / nativeDecompressArray`: array access via JNIEnv table<br>`nativeDecompressToAddress`: from an array to an address<br>`lock_array / unlock_array`: indices 222 and 223<br>`copy_in / copy_region`: 200 and 208, in pieces |
| `celeris_deflate_jni.h` | Prototypes and error codes of the deflate shim. | `CELERIS_DEFLATE_BAD_DATA / NO_SPACE / NO_ARRAY`: -1, -2, -3 |
| `celeris_zstd_stream_jni.c` | JNI shim for zstd streams, on direct ByteBuffers. | `nativeCreateCompressor / nativeCreateDecompressor`: with their window<br>`nativeCompress`: flushes each piece<br>`address`: JNIEnv index 230 |
| `celeris_zstd_stream_jni.h` | Prototypes of the stream shim. | `CELERIS_ZSTD_STREAM_JNI`: mangled name prefix |
| `stream_check.c` | CTest: pieces come back through small destinations, later ones smaller, and bad data or windows are refused. | `main` |
| `celeris_section_coder.cpp` | The model of `SectionCoder`, in one template for both ends; no C++ runtime. | `code_blocks` / `code_light`: a section<br>`pack`: places as the game packs them |
| `celeris_section_coder.h` | Its JNI entry points. | `CELERIS_SECTION_JNI`: mangled name prefix |
| `section_check.c` | CTest: sections come back, and damaged ones stay within bounds. | `main`: takes a number of rounds |
| `version_check.c` | CTest: pinned zstd version and round trips by name and JNI. | `ffm_round_trips`: levels 1-22<br>`jni_round_trips`: context reuse and error return |
| `deflate_check.c` | CTest: deflate shim round trips with a fake JNIEnv table. | `main`: levels 1-9, by address and by array, bad-input cases |

### [`src/test/`](../src/test/java): Unit tests

| Test | What it proves |
|---|---|
| `AsyncResultQueueSmokeTest` | Proves concurrent offers and drains of AsyncResultQueue lose nothing, duplicate nothing, and reject null. |
| `AtomicFilesTest` | Proves AtomicFiles creates directories and replaces a file, handles a temp name taken by another writer, keeps the old file on failure, and follows a symlink target. |
| `BufferCodecTest` | Buffers in parts, from any position and in any kind of memory, come back as one. |
| `ChunkWorkersTest` | Proves ChunkWorkers runs each chunk once, matches the serial result, refuses reentrant runs, handles slot exhaustion and concurrent runs, and frees its guard after a failing task. |
| `CodecCycleTest` | Proves 2000 random PacketPipeline round trips on heap memory with deflate return the original bytes. |
| `CodecSmokeTest` | Proves zstd on FFM memory round-trips raw data and frames correctly below and above the threshold. |
| `CompressionLevelSettingTest` | Proves level 0 stores raw, levels 1 to 9 match deflate, level 9 is smaller, and out-of-range levels are clamped. |
| `CreditsTest` | Every component whose license goes into the jar is named in the metadata of both loaders, and the logo is there. |
| `DeflateCompressionCodecTestAccess` | Test accessor that creates a deflate codec. |
| `DeflateOnFfmTest` | Proves deflate round-trips data held in FFM memory. |
| `DeflatePathsTest` | Proves deflate works on ByteBuffer views and scratch arrays, its output is readable by the JDK Inflater, and undersized or cut input throws. |
| `DiscreteGraphReferenceTest` | Proves a 20-node line attenuates the signal by 15 per hop, settles in one tick, and an idle queue does no work. |
| `EarlySettingsTest` | Both loaders' files are read before the loader reads them. |
| `EntityBodyBridgeTest` | Proves entity bodies are registered, ticked and removed by swap-remove, deferred bodies and teleports apply, and writes made during the deferred pass are kept. |
| `FailsafeTest` | A part that fails is turned off, the right one is blamed, a crash is remembered until forgiven. |
| `GameCompressionTest` | Proves PacketDeflate and DeflateStreams interoperate with the game's Netty codecs, read a 90 MB expansion, and treat damaged chunks as end of stream. |
| `GlProgramTest` | The file of a shader is closed when it cannot be read. |
| `GraphTestSupport` | Helper for graph tests: grid positions, direction masks, line builders, single-segment asserts, and a timed allocation-free tick assert. |
| `LoadFailuresTest` | Proves the load failure list is formatted as text and that causes are unwrapped. |
| `LongRingDirtyQueueTest` | Proves the dirty queue dedupes pending marks, accepts a re-mark after poll, grows past 64 bits, and loses no mark in a 400k-item producer race. |
| `NetworkTopologyTest` | Proves the kept neighbours are those that both masks say, through 20,000 random edits. |
| `MemoryBackendTest` | Proves each backend reuses handles, grows its table, aligns, refuses size overflow and bad bounds, honours fill and closed state, and survives 4-thread alloc and free. |
| `MemoryBackends` | Helper that lists the memory backends available on this Minecraft version. |
| `MemoryBusTest` | Proves memory channels are isolated, closing a bus frees its channels, and bad sizes are refused. |
| `ModsTest` | Versions compare by number; outside a game nothing is found and nothing fails. |
| `MpscStress` | Helper harness that runs producers and one consumer and checks each pair is seen exactly once, failing when the join times out. |
| `NativeContextPoolTest` | Proves the pool reuses contexts, bounds its idle set, and never gives one context to two holders under 8 threads. |
| `NativeContextPoolTestAccess` | Test accessor that creates, acquires, releases and clears a pool. |
| `NativeDeflateTest` | Proves libdeflate and JDK zlib agree in both directions at all levels, damaged input is refused, and bounds are checked. |
| `NativeLibrariesTest` | Proves natives are extracted once and reused, a tampered copy is replaced, a fallback is used when the cache is unusable, and a missing resource is reported. |
| `NativeLibrariesTestAccess` | Test accessor that extracts natives into a chosen cache root. |
| `Nearest3Test` | Proves the packed nearest-3 search equals the vanilla aquifer loop, including ties, over 200k random sets. |
| `NetworkGraphBasicSegmentTest` | Proves a segment forms only between two connected endpoints and has the right length and positions. |
| `NetworkGraphMigrationTest` | Proves the migrator receives every item on split, merge, shrink and crossing, ids increase, and unchanged segments keep their payload. |
| `NetworkGraphNeighborsTest` | Proves neighbours are reported in the right directions at a 4-way junction and none at a dead end. |
| `NetworkGraphPayloadTest` | Proves the payload supplier is called once per new segment and a split allocates exactly two payloads. |
| `NetworkGraphRemovalTest` | Proves removing ends, arms, separating junctions and unknown nodes leaves segmentAt correct. |
| `NetworkGraphSegmentAtEndpointTest` | Proves segmentAt resolves endpoints, junctions and interior points, and returns null where there is none. |
| `NetworkGraphSplitTest` | Proves a junction splits segments, re-registering a node does not split again, and removing a junction merges. |
| `NetworkGraphUpdateConnectionsTest` | Proves updateConnections creates missing nodes, merges straight-through runs, and deletes segments that disappear. |
| `NetworkQueueRegressionTest` | Straight loops end, new branches are seen by what waits at them, and queues that are full, closed or a lap behind tell the truth. |
| `NodeIdRangeTest` | Proves NodeId coordinates have the documented range and that checked and unchecked packing agree. |
| `PacketPipelineTest` | Proves frame size mismatches are refused in both directions and the pipeline stays usable after an allocation failure. |
| `PayloadCodecSmokeTest` | Proves small payloads pass through, large repetitive payloads compress, and 500 random sizes round-trip. |
| `PayloadWireFormatTest` | Proves payloads are plain zlib, old Deflater(1) streams stay readable, declared sizes are enforced, uncompressed lies are refused, and concurrent use is safe. |
| `PhysicsBackendBenchmarkTest` | Prints nanoseconds per body per tick for java, ffm and jni; tagged benchmark, asserts nothing. |
| `PhysicsEnginePolicyTest` | Proves Java is chosen unless native is requested, and the system property overrides that choice. |
| `PhysicsHostileInputTest` | Proves NaN, infinite and huge field values are deferred or left unmoved on Java and every native ISA, and that Java and native results are bit-identical. |
| `PhysicsJniTest` | Proves JNI terrain equals the reference, page growth keeps contents, hostile slots and closed batches throw, and closed terrain is refused. |
| `PhysicsJniTestAccess` | Test accessor for the JNI factory, the ISA pin and the engine policy. |
| `PhysicsKernelReferenceTest` | Proves the Java kernel matches hand-computed vanilla arithmetic for free fall, landing, walls, ice friction, deferral, swap-removal and broadphase. |
| `PhysicsParityTest` | Proves the JNI and FFM kernels are bit-equal to the Java reference on each ISA over 3000 bodies for 60 ticks. |
| `PhysicsTestAccess` | Test accessor for the Java and FFM factories and the ISA pin; the FFM part is guarded by Minecraft version. |
| `PhysicsTestSupport` | Helper that builds the shared scenes: empty, floor, random world and random bodies. |
| `PropertiesFileTest` | Fabric's settings file: written with defaults, read back, wrong values, unreadable file. |
| `PropertiesTextTest` | Backslashes, letters and spaces survive the text of a properties file. |
| `RawMemoryTest` | Blocks are aligned and empty, and giving one back twice is harmless. |
| `RequireNative` | Helper that skips or fails native tests according to REQUIRE_LIBRARIES. |
| `RingBufferBatchSmokeTest` | Proves batch consume loses and duplicates nothing under 8 producers, handles empty and partial batches, and keeps the ring consistent when the sink throws. |
| `RingBufferBenchmarkTest` | Prints throughput of MpscRingBuffer against three JDK queues; tagged benchmark, asserts nothing. |
| `RingBufferSmokeTest` | Proves tryConsume under 8 producers loses and duplicates nothing. |
| `SegmentGraphObservationTest` | Proves listeners see only net changes, dirty marks dedupe and skip removed segments, visitors match the map views, batches hold one entry per segment, and a solver tick allocates nothing. |
| `SegmentStatePersistenceTest` | Proves state survives save and restore into rebuilt graphs, equal states give equal bytes, and corrupt, truncated or foreign bytes never throw. |
| `SegmentedGraphBulkTest` | Proves addNodes matches an independent oracle over 25 random grids, batches, a 5000-block run, batch-into-run splits and gap fusion. |
| `SegmentedGraphEditsTest` | Proves the graph matches the oracle after every place, break and rewire on a 9x9 grid over 40 seeds. |
| `SegmentedGraphMutationTest` | Any change to a network leaves the segments that building it at once would, and the others untouched. |
| `SquarePoolTest` | Squares never overlap, and all come back as one. |
| `StreamCompressionTest` | Proves both stream formats give back every piece through any buffers, remember earlier ones, and refuse damage, oversized windows and use after close. |
| `SectionCoderTest` | Proves sections and light come back in every packing, damage is harmless, and wrong arguments are refused. |
| `TerrainQueryTest` | Proves the support query finds the nearest cube below, and modelled terrain stops at complex, unloaded and out-of-snapshot cells. |
| `TransitBatchTest` | Items keep their order when they are moved, restored or sorted in bulk, and the largest messages fit. |
| `TransitClientSyncTest` | Proves the client item table matches the server simulation every tick in progress, order and count with no orphans, and that deltas take under a tenth of the bytes of streamed positions. |
| `TransitDeltaTest` | Proves delta encode and decode are exact, the writer refuses bad input, truncated and corrupt messages are dropped whole, size guards hold, and motion interpolates. |
| `TransitScaleTest` | Proves skipping settled queues, shared workers and wake-up give the same tick results as one thread, tick by tick. |
| `TransitSolverTest` | Proves items cross on the exact tick, keep spacing and capacity, routers choose correctly, SIMD advance equals scalar bit-for-bit, migration keeps items, and warm ticks do not allocate. |
| `VectorBackendParityTest` | Proves SIMD and scalar vector code are bit-identical element-wise and within bound for reductions, on every backend. |
| `ZstdBindingInteropTest` | Proves FFM zstd and JNI zstd read each other's frames on FFM memory. |
| `ZstdCompressionCodecTestAccess` | Test accessor for the FFM zstd codec; guarded by Minecraft version. |
| `ZstdJniCodecTest` | Proves JNI zstd round-trips every size and level, shares a 2-slot pool across 8 threads, recovers after corrupt input, and refuses bad ranges. |
| `ZstdJniTestAccess` | Test accessor for the JNI zstd codec and its availability probe. |

## Copies

### Still to be merged

| What | Where | Who is to own it |
|---|---|---|
| `Slab`, `World`, `rnd` and `CHECK` of the native tests | `cp_selftest.cpp`, `cp_fuzz.cpp`, `cp_bench.cpp` | A header next to them |
| The scalar loops | `VectorBackend`'s defaults, and the ends of the arrays in `SimdVectorBackend` | `VectorBackend`, with a range |

### That stay

| What | Why |
|---|---|
| The physics kernel in Java and in C++ | Each is what the other is checked against, bit for bit. A change goes into both |
| The spacing of items in `TransitSolver` and in `TransitMotion` | The client works out what the server does, one item at a time; the server does all of a queue in one pass |
| Following a run in `SegmentedGraphImpl.traceSegment` and `collectJunctions` | One makes the segment, the other only looks for where many of them start, without entering a run twice |

### Nobody here uses

For the mods that do. They have no caller in Celeris, its tests or its example: `ThrottledQueryCache`, `CapabilityInvalidationFilter` with
`StateBitmask`, `SingletonCapabilityRegistry`, `ScreenTracker`, `CelerisFeatures.isRunningAtFullPerformance`,
`TransitDeltaRecorder.droppedOperations`, and the overloads of `MpscRingBuffer` for payloads wider than eight bytes.
