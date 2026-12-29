# Architecture

How the parts of Celeris work together, who owns what, and what happens when something does not work. What each class is for is in
[MODULES.md](MODULES.md).

Celeris is a library. It does nothing in a game by itself, but for one experimental setting (`fastGameCompression`): everything
else waits for a mod to call it.

## In one picture

```
                         a mod
   ┌───────────┬───────────┼───────────┬──────────────┐
   ▼           ▼           ▼           ▼              ▼
pipeline     physics    network     settings       client
(ticks)     (bodies)   (payloads)   platform      (screens,
   │           │           │        health         OpenGL)
   ▼           │           ▼        util
 graph         │       core.memory ─────────► zstd, libdeflate
   │           │       (codecs)                    (JNI)
   ▼           ▼           │
core.topology  native      ▼
core.dirty     kernel   core.memory.backend
core.concurrency (JNI)  (FFM, Unsafe or heap)
```

## Packages and what they may use

Arrows only go down. What is above knows what is below, never the other way round.

| Layer | Packages | May use |
|---|---|---|
| For the game | `client`, `mixin`, the entry points | Everything. The only ones that name a class of Minecraft |
| For the loader | `settings`, `platform`, `config` | `util` |
| What is ticked | `pipeline`, `api.transit`, `network`, `physics` | `graph`, `core`, `util` |
| Networks | `graph.segmented`, `graph.discrete` | `core` |
| Foundations | `core`, `util`, `api.simd` | Each other, as little as they can |

`client` is never loaded on a server, and `settings.EarlySettings` and `platform.Mods` load no class of the game: mixin plugins ask them
before there is one. `api` is only names for what mods ask most often.

## Networks

Both kinds share `NetworkTopology`, which knows the nodes and which of them touch, and nothing else. A node is a packed position
(`NodeId`), and has a small number (its *dense index*) as long as it is there, so that what is kept for each goes in arrays.

**Runs** (`graph.segmented`). For pipes, only junctions and ends matter: what lies between two of them is one segment, with one payload.
A segment is made of its own nodes and nothing else, so a change to a node drops the segments that it is on, and traces only those
again. With a `PayloadMigrator` or a listener, the graph compares what it dropped with what it made: a run that is as it was stays
the same object, with its payload and its id. `addNodes` does the same for many nodes and walks each run once.

**Single nodes** (`graph.discrete`). For signals each block has a level, which is that of its strongest neighbour less one. Nodes that
may be wrong go into a `DirtyQueue`; `SignalSolver` puts them right as the game's own light does. What no longer has a source goes dark,
outward from the change. Then the light that is left comes back in, from the strongest to the weakest, so that each node is given its
level once. The cost is that of what changes, not of the network.

**Items** (`pipeline.transit`). `TransitSolver` moves items along the queues of the segments: first all advance, which can be shared with
workers, then those at a junction are routed, in an order that depends only on positions. The same network with the same items gives
the same result, whatever history built it. When the network changes, `TransitMigrator` puts the items on the new segments; one
whose block is gone waits until the next tick in case it comes back, and is then reported as lost. `TransitDeltaRecorder` writes down what
a client cannot work out by itself, and `TransitMotion` works out the rest there.

## Bodies

`EntityBodyBridge` keeps the entities of a mod in a `BodyBatch`: one array for each quantity, so that a step goes through memory
in order. In a tick it reads the entities that something else has moved, steps all of them, lets the game move those it cannot (they are
*deferred*: next to a block that is no full cube, or in water), and writes back those that changed.

The kernel exists twice: in Java (`JavaPhysicsKernel`), which is what runs, and in C++ (`native/`, over JNI, or FFM if that fails), for the mods that ask for it with
`CelerisPhysics.allowNative`. They give the same bits for the same input. The tests compare them, on every instruction set the
machine has, so a change to one goes into the other in the same commit.

## Bytes

`MemoryBackend` is memory outside the heap behind handles. `CelerisRuntime` picks one for the whole run: FFM, `Unsafe`, or direct buffers.
On top are two codecs that never meet: the *local* one, zstd where its library loads, for what this computer alone reads; and the
*wire* one, always deflate, so that every peer can read it. Native libdeflate and the JDK write other bytes for the same data, in the
same format.

## Threads

| Thread | What runs there |
|---|---|
| The game's (server) | Graphs, solvers, `EntityBodyBridge`. None of them is safe for two threads |
| The game's (render) | `client`, `client.gl` |
| `ChunkWorkers` | Slices of a step, of a pass over items, and whatever a mod gives `Parallel.forEach`. One pool for all mods, started when it is first used. The caller works as well, and does everything if the pool is busy |
| Any | Codecs, `HeapDeflate`, `PayloadCompression`, `Failsafe`, `Mods`, reading a `Setting`; `MpscRingBuffer.tryPublish`, `DirtyQueue.markDirty`, `AsyncResultQueue.offer` |

Who marks a node dirty writes its data first. `markDirty` makes sure that whoever takes the mark sees it, also when the mark was already
there.

## Who owns what

| What | Who lets go of it |
|---|---|
| A handle of `MemoryBackend.allocate` | Whoever allocated it, with `free` |
| `MpscRingBuffer`, `LongRingDirtyQueue`, `DiscreteNodeStore`, `BodyBatch`, `TerrainView`, `MemoryBus`, `AsyncResultQueue` | Whoever made it, with `close`. After that they throw |
| The entities in an `EntityBodyBridge` | Its `close`, after which they can be registered elsewhere |
| zstd contexts, Deflaters and scratch arrays | They stay with their thread, up to 1 MiB each for the arrays, and go with it |
| The backend, the codec, the worker threads, native libraries | Nobody: they are for the whole run |
| `GlFence`, `GlProgram` | Whoever made it, with `delete`, on the render thread |

## What happens when something fails

Everything native has a stand-in in Java, picked once, with a line in the log that says why.

| What does not work | What is used |
|---|---|
| FFM (it needs a launch flag before Java 22) | `Unsafe`, then direct buffers |
| zstd's library | Deflate for local data |
| libdeflate | The JDK's deflate |
| The physics library | The Java kernel, with the same results |
| `jdk.incubator.vector` (it needs a launch flag), or Java 17 | Plain loops, which the JVM vectorises in part |
| A library that cannot be unpacked into the cache folder | A new temporary folder |
| A codec that fails its self-test | The next one |
| Packets that lie about their size | `PayloadCompression` refuses them before it allocates anything |

`-Dceleris.compatMode=true` starts with all the stand-ins. For the parts of a mod, `Failsafe` does the same: one that throws is
turned off, and one that crashed the game stays off the next time.

## One source for all versions

One source is built for each version and loader; Stonecutter comments (`//? if fabric {`) pick the lines. A build also runs on the
versions after it, up to the next one: what they do differently is looked up by name (`ClientGame`, `Mods.hasClass`). The code that needs
Java 21 or newer is in `src/ffm` and `src/vector`, compiled on its own and loaded by reflection, so that the rest runs without it.

## Rules for new code

- **Look first** in [Where each job is done](MODULES.md#where-each-job-is-done).
- **Nothing per tick** allocates once it is warm. What is called for each item takes and gives primitives.
- **The same input gives the same result**, whatever the order in which things were added: sort by position, never by hash.
- **Whoever allocates, frees.** If a constructor can fail half way, it frees what it had.
- **Everything native has a stand-in**, and a test that runs both.
- **A faster way needs a slower one to compare it with.** The tests of graphs, signals and physics make up thousands of random cases and
  compare with the plain way of doing it. A new shortcut goes in with its comparison.
