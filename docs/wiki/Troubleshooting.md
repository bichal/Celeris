# Troubleshooting

Start with the log. Celeris writes short lines when it starts, and each line says what it chose. Search the log for lines that start with `Celeris`.

## A normal start

Here is an example of a start where the native parts work:

```text
Celeris engine initializing
Celeris memory backend: FFM
Celeris compression codec: chosen on first use
Celeris network compression level: 1
Celeris physics engine: native-jni-avx2
Celeris engine working
```

The line `Celeris engine working` means Celeris started. Two lines may appear later: `Celeris compression codec: zstd ...` when a mod first compresses something, and the physics engine line when the first physics work starts. If no mod compresses anything, zstd is never loaded.

## What the values mean

| Log line | Good value | Other values |
|---|---|---|
| `Celeris memory backend` | `FFM` | `Unsafe` works without flags on any Java version. `Heap (compat mode)` uses plain Java only, and is the slowest. |
| `Celeris compression codec` | `zstd` (after `chosen on first use` at startup) | `deflate` is used when zstd is not available. It works too. |
| `Celeris deflate` (on first use) | `libdeflate` | `the JDK's` is used when there is no native library for your system. It works too, slower. |
| `Celeris physics engine` | `java`, or a name that starts with `native` | `java` is the Java kernel, the default. A mod that asks for the native kernel (Velox does) gets a name that starts with `native`. |

## Common problems

### A mod says Celeris is missing

The mod needs Celeris, and it is not installed, or the file is for a different Minecraft version. Download the file for your version from [Requirements and files](Requirements-and-files), and put it in the `mods` folder.

### The physics engine says java

This is not an error. The Java kernel is the default: the native kernel runs only for a mod that asks for it, or when you start with `-Dceleris.physics.engine=auto`. The native kernel is faster in the kernel itself (1.5 to 2 times), but in a real server the two give the same tick to within noise. See [Benchmarks](Benchmarks).

If a mod should be using the native kernel and the line still says `java`:

- Check you did not add `-Dceleris.physics.engine=java`, which overrides the mod.

- On Java 21, add `--enable-preview`. See [JVM flags](JVM-flags).
- On NeoForge, remove `--enable-native-access` from the arguments if you added it.
- On Java 25, there is nothing to add. If the line still says `java`, report it with your log.

### I changed a setting, and nothing happened

- On NeoForge, a change made in the game applies to the next packet. If you edited the file by hand, restart.
- On Fabric, restart after you edit `celeris.properties` by hand.

### The Fabric game will not start with Celeris

Check that you took the file that ends in `-fabric.jar`, and that Fabric API is installed.

### The server is still slow

Celeris speeds up some parts of the game, not all of them. See [Performance](Performance) to learn what Celeris helps with.

## Known issue in version 0.3.1.1

In version 0.3.1.1, the native parts use function names that do not match the Java classes. Java cannot link them, so the native physics kernel and native zstd are not used. Celeris falls back to the FFM path or to Java code, and it keeps working.

Version 0.3.2 fixes this: update Celeris. On 0.3.1.1, `--enable-preview` on Java 21 lets Celeris use the FFM path, so the native physics kernel can run. See [JVM flags](JVM-flags).

## Frequently asked questions

**Do I need Celeris?**
Only if a mod you use asks for it. On its own, Celeris adds nothing to the game.

**Is it safe to remove?**
Yes, if no installed mod needs it. Mods that need it will not load without it.

**Does Celeris change how the game looks or plays?**
No.

**Do players need it?**
Only if the mods they play need it.

**Which Java do I need?**
Java 21 for Minecraft 1.21.x. Java 25 for Minecraft 26.x.

**Where do I report a bug?**
On the [issues page](https://github.com/bichal/Celeris/issues). Include the Celeris lines from the log, and your Minecraft and loader versions.
