![Celeris](./docs/media/banner.png)

<p align="center">
<img src="https://img.shields.io/badge/Minecraft-1.20_--_26.3-3c8527?style=for-the-badge" alt="Minecraft 1.20 to 26.3">
<img src="https://img.shields.io/badge/NeoForge_and_Fabric-Client_and_Server-e8710a?style=for-the-badge" alt="NeoForge and Fabric, client and server">
<img src="https://img.shields.io/badge/Type-Library-7c3aed?style=for-the-badge" alt="Library">
</p>

<!-- publish:off -->
<!-- Only on GitHub: CurseForge wants links to other sites at the bottom of the page, after the description. -->
<p align="center">
<a href="https://modrinth.com/mod/sQphaM3I"><img src="https://img.shields.io/badge/Download_on-Modrinth-1bd96a?style=for-the-badge&logo=modrinth&logoColor=white" alt="Download on Modrinth"></a>
<a href="https://www.curseforge.com/projects/1722411"><img src="https://img.shields.io/badge/Download_on-CurseForge-f16436?style=for-the-badge&logo=curseforge&logoColor=white" alt="Download on CurseForge"></a>
<a href="https://github.com/bichal/Celeris/releases"><img src="https://img.shields.io/badge/Download_on-GitHub-24292f?style=for-the-badge&logo=github&logoColor=white" alt="Download on GitHub"></a>
</p>
<!-- publish:on -->

> **Celeris is a performance library for NeoForge and Fabric mods.** You install it because a mod you want needs it. On its own it adds nothing you can see in game: it gives those mods fast building blocks, so that they can do heavy work without slowing the game down.

## 📦 Requirements

- 🟩 **Minecraft:** 1.20 to 1.21.11, or 26.1 to 26.3. Download the file made for your version.
- 🔶 **Loader:** NeoForge, or Fabric with Fabric API, and Forge on 1.20 and 1.20.1.
- ☕ **Java:** 17 up to 1.20.4, 21 up to 1.21.11, 25 for 26.x. The official launcher already brings the right one.
- 🖥️ **Where:** wherever the mod that needs it goes, client or server. Players without Celeris can join a server that has it.

## ⚡ What it gives those mods

- 🧵 **Work off the main thread.** Heavy jobs run on worker threads and their results come back to the game thread
  through lock-free queues, without stalling a tick or a frame.
- 🧠 **Less garbage-collector pressure.** Large buffers live in off-heap memory, so big data does not cause GC pauses.
- 📐 **Vector math.** Bulk number crunching uses the CPU's SIMD units when Java allows it, and plain loops when it
  does not.
- 🗜️ **Compression.** Native zstd for mods' own data and native deflate for network packets (no JVM flags needed).
- 📦 **Items in pipes.** Networks that carry items from block to block, with no entity per item, that keep the items
  when pipes are placed, broken or saved.
- 🔌 **Signal networks.** Redstone-style graphs that only recompute what a change touches.
- 🏃 **Batch physics.** Thousands of entities and dropped items moved in one pass, following vanilla's movement rules.

## 🛡️ Safe everywhere

- ✅ Every fast path has a pure-Java fallback. If something can't run the fast way on your machine, Celeris uses the
  slower one instead of crashing.
- ✅ Optional on both sides of a connection: you can also join any server with it, and a Fabric client can join a
  NeoForge server that has it.
- ✅ Network payloads are size-capped and their headers are checked before anything uses them.
- ✅ The native code is checked with AddressSanitizer and UBSan in CI, and its results match the Java version bit
  for bit.

## 🏁 How fast

| Job | With Celeris | Without | |
|---|---|---|---|
| A server with 20,000 items falling (with the Velox mod) | 28.0 ms per tick | 493.0 ms | **18× faster** |
| The same items once they rest | 21.3 ms per tick | 260.4 ms | **12× faster** |
| Compressing 38 KiB of mod data | 542 MiB/s | 42 MiB/s, Java's deflate | **12.8× faster**, nearly the same size |
| Decompressing it | 1,296 MiB/s | 417 MiB/s | **3.1× faster** |
| One worker thread handing results to the game | 39.5 million/s | 8.0 million/s, JCTools | **4.9× faster** |

![Milliseconds per tick of a server with thousands of dropped items](https://raw.githubusercontent.com/bichal/Celeris/main/docs/media/benchmarks/ingame.png)

A server has 50 ms for each tick, so those 20,000 items go from 2 to 4 ticks per second to the full 20. That gain comes
from Velox moving the items in batches with Celeris. Native code is not what makes the difference there, so the native
physics kernel is off until a mod asks for it.

Server: Minecraft 1.21.1, median of three runs on 2026-10-30. The rest: Celeris 0.2.3, October 2026, on a shared 4-core
cloud machine. The [benchmarks page](https://github.com/bichal/Celeris/wiki/Benchmarks) has the method, every table, and
the cases where Celeris is not the fastest.

## ⚙️ Settings

- **Network compression level** (0 to 9, default 1): how hard Celeris compresses the packets it sends. 0 sends them
  uncompressed, 1 is the fastest, 9 gives the smallest packets. Only the sender's setting matters.
  - **NeoForge:** Mods → Celeris → Config, or `compressionLevel` in `config/celeris-common.toml`.
  - **Fabric:** with Mod Menu, Mods → Celeris → Config; or `compressionLevel`
    in `config/celeris.properties` (restart after editing it by hand).
- **Fast game compression** (off by default, experimental): Minecraft's own packets and saved chunks through native
  deflate too, 1.5 to 3 times faster in the same format. Worlds and other players need nothing. What Krypton
  or C2ME already do is left to them; another mod that replaces the same code may stop working. `fastGameCompression`
  in the same files; restart after changing it.

Optional JVM flags are on the [wiki](https://github.com/bichal/Celeris/wiki/JVM-flags).

## 🔧 Native code

Celeris ships two native libraries, built from public source by GitHub Actions, from
the same tagged commit as every file published here:

- **zstd 1.5.7** (Meta's Zstandard, BSD-3-Clause) and **libdeflate 1.25** (Eric Biggers, MIT), in one library, compiled from the official release tarball and checked against its
  SHA-256, plus a few small functions of Celeris's own that let Java 21 call it without extra flags:
  [`native/zstd`](https://github.com/bichal/Celeris/tree/main/native/zstd).
- **The physics kernel**, Celeris's own C++ code: [`native/`](https://github.com/bichal/Celeris/tree/main/native).

GitHub releases also carry a Java-only file with no native code at all. See [Native libraries](https://github.com/bichal/Celeris/wiki/Native-libraries).

## 📚 Learn more

The **[Celeris wiki](https://github.com/bichal/Celeris/wiki)** has the settings, JVM flags, the guide for mod authors, performance numbers and how to
build the project.

<p align="center">
<!-- publish:only curseforge -->
<a href="https://modrinth.com/mod/sQphaM3I"><img src="https://img.shields.io/badge/Also_on-Modrinth-1bd96a?style=for-the-badge&logo=modrinth&logoColor=white" alt="Also on Modrinth"></a>
<!-- /publish:only -->
<!-- publish:only modrinth -->
<a href="https://www.curseforge.com/projects/1722411"><img src="https://img.shields.io/badge/Also_on-CurseForge-f16436?style=for-the-badge&logo=curseforge&logoColor=white" alt="Also on CurseForge"></a>
<!-- /publish:only -->
<a href="https://github.com/bichal/Celeris/wiki"><img src="https://img.shields.io/badge/Wiki-Guide_--_source-24292f?style=for-the-badge&logo=github&logoColor=white" alt="Guide and source on GitHub"></a>
<a href="https://github.com/bichal/Celeris/issues"><img src="https://img.shields.io/badge/Found_a_bug-Report_it-d73a4a?style=for-the-badge&logo=github&logoColor=white" alt="Report a bug"></a>
<a href="https://github.com/bichal/Celeris/tree/main/docs/changelogs"><img src="https://img.shields.io/badge/Whats_new-Changelog-2f81f7?style=for-the-badge&logo=github&logoColor=white" alt="Changelog"></a>
</p>

<!-- bichal:license -->
## License

| Content | License |
|---|---|
| Source code | [AGPL-3.0](https://www.gnu.org/licenses/agpl-3.0.html), see [`LICENSE-AGPL`](./LICENSE-AGPL) |
| Artwork, branding and documentation | [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/), see [`LICENSE-CC`](./LICENSE-CC) |
| Zstandard (zstd) (bundled) | [BSD-3-Clause](https://github.com/facebook/zstd), see [`NOTICE`](./NOTICE) |
| libdeflate (bundled) | [MIT](https://github.com/ebiggers/libdeflate), see [`NOTICE`](./NOTICE) |

**Source code:** you may study, modify and redistribute it under the AGPL; if you run a modified version as a network service, its source must be available to that service's users.

**Artwork:** credit Bichal, no commercial use without permission, and share derivatives under the same license.

See [`LICENSE`](./LICENSE) for the full summary.
<!-- /bichal:license -->

## Credit

Celeris is made by Bichal. If you use, modify, or redistribute Celeris, or build on it, keep this credit and name Bichal as the original author. This requirement is an additional term under section 7 of the AGPL-3.0.

Want to use Celeris in a closed-source or commercial project? Contact Bichal for a separate commercial license.

---

<!-- bichal:footer -->
Code: **AGPL-3.0** · Art: **CC BY-NC-SA 4.0** · Made by **Bichal**
<!-- /bichal:footer -->
