# Using Celeris in your mod

This page shows how to add Celeris to your mod as a dependency. For short code you can copy, see [Examples](Examples.md).

## 1. Add the repository and the dependency

Put the version you want in place of `VERSION`; the [releases page](https://github.com/bichal/Celeris/releases) lists them.

For NeoForge, in `build.gradle.kts`:

```kotlin
repositories {
    maven("https://bichal.github.io/Celeris/maven") {
        content { includeGroup("net.bichal.mods") }
    }
}

dependencies {
    // One artifact per Minecraft build: celeris-1.21.1, celeris-1.21.10, celeris-1.21.11 or celeris-26.1
    implementation("net.bichal.mods:celeris-1.21.1:VERSION")
}
```

For Fabric with Fabric Loom, use the `-fabric` artifact:

```kotlin
dependencies {
    modImplementation("net.bichal.mods:celeris-1.21.1-fabric:VERSION")
}
```

## 2. Declare Celeris as required

For NeoForge, add this to `neoforge.mods.toml`. Replace `yourmod` with your own mod id.

```toml
[[dependencies.yourmod]]
modId = "celeris"
type = "required"
versionRange = "[VERSION,)"
ordering = "AFTER"
side = "BOTH"
```

For Fabric, add `"celeris": ">=VERSION"` to the `depends` section of `fabric.mod.json`.

Use the oldest Celeris version your mod was tested with, and at least 0.3.2 if it calls `CelerisPhysics.allowNative`:
that is the first version whose native parts load.

### Or put it inside your jar

Then players have nothing else to install. If several mods have it inside, the loader takes the newest one. Keep the
dependency above: the Celeris inside your jar meets it.

```kotlin
dependencies {
    jarJar("net.bichal.mods:celeris-1.21.1:VERSION")          // NeoForge, with ModDevGradle
    include("net.bichal.mods:celeris-1.21.1-fabric:VERSION")  // Fabric, with Loom
}
```

If a player has Celeris in the `mods` folder too, Fabric takes the newest, but NeoForge always takes that one. When it is
older than your `versionRange` the game stops at its error screen, which shows the `reason` of the dependency:

```toml
reason = "Celeris comes inside this mod, but there is an older one in your mods folder: delete it"
```

Celeris is AGPL-3.0-only: read its [license](https://github.com/bichal/Celeris#license) before you distribute it. The
build for 1.21.10 also runs on Minecraft 1.21.5 and 1.21.6, for mods whose jar starts there.

## 3. Know the main packages

| Package | What it is for |
|---|---|
| `core.memory` | Off-heap memory, and compression with zstd (or deflate for network packets). |
| `core.concurrency` | `MpscRingBuffer`, a lock-free queue on off-heap memory. Many threads can add to it, and one thread reads from it. |
| `framework.async` | `AsyncResultQueue`: hands results from worker threads to the game thread. |
| `framework.ticking` | `IdleTickFilter`: skips work while nothing is waiting. |
| `framework.capability` and `framework.query` | Capability caching and throttled queries. |
| `api.simd` | `VectorOperations`: SIMD math, with a plain Java fallback that gives the same results. |
| `core.topology` and `graph` | Network topology, and graphs for pipes, wires and signals. |
| `pipeline` | Solvers that move items through pipes, such as `TransitSolver`. |
| `api.transit` | What a client needs to draw moving items. |
| `network` | Compressed data for your own packets. Celeris has no network channel of its own. |
| `physics` | Batch physics for many bodies, with a native C++ kernel or a Java kernel. |

Most parts are used from one thread, normally the server or game thread. The examples say which thread each call belongs on.

## Choosing the physics engine

Batch physics runs on the pure-Java kernel unless you ask for the native one. The native kernel (JNI, or FFM where JNI cannot load) steps bodies 1.5 to 2 times faster than the Java kernel, but it only pays off when your own work leaves room for it, so it is a choice for your mod, not for Celeris. To make it, call this from your mod's initialiser:

```java
CelerisPhysics.allowNative("yourmodid");
```

It is a request, not a command. Celeris still falls back to the Java kernel if the native library cannot load, and a player or server owner can force the Java kernel with `-Dceleris.physics.engine=java`. The engine is chosen once per JVM, the first time any mod creates a batch or a terrain, or asks `isAvailable()` or `engineName()`. A request made after that is logged and has no effect. Every mod that calls `allowNative` shares the one engine. To turn native on for all mods during a test, start with `-Dceleris.physics.engine=auto`. See [JVM flags](JVM-flags.md).

## Options chosen at startup

Celeris chooses each path (memory, math, physics, compression) the first time that part is used, keeps the choice for the rest of the session, and logs it once. To force the plain Java paths, start the game with `-Dceleris.compatMode=true`. See [JVM flags](JVM-flags.md).
