# Settings

Celeris has two settings: the network compression level, and fast game compression.

## Network compression level

When Celeris sends data over the network, it can compress it first. The level sets how hard it tries.

| Level | What happens |
|---|---|
| 0 | No compression. Least CPU work, most data sent. |
| 1 | The default. Fastest compression. |
| 9 | Smallest data sent. Most CPU work. |

Levels in between trade CPU work for size. Higher numbers give smaller data, and use more CPU.

Only the sender's level matters. The level on a server controls what the server sends. The level on a player's game controls what that player sends. The two sides do not need to match.

## Fast game compression (experimental)

Minecraft compresses every large network packet and every chunk it saves. With this setting on, Celeris does both with
its native code: the same format, 1.5 to 3 times faster.

- It is **off** by default. When it is off, Celeris does not touch any of the game's code.
- Your worlds stay normal worlds. You can turn it off, or remove Celeris, at any time.
- Other players and servers do not need Celeris.
- With Krypton installed, Celeris leaves the packets to it, and with C2ME, the chunks. The log says so, and on Fabric the
  settings screen too.
- Another mod that replaces the same parts of the game may stop working. If something breaks, turn it off.
- It needs a restart of the game or server.
- Without a native library for your system, it does nothing.

## Change them on NeoForge

**In the game:** open Mods, then Celeris, then Config. Change the value and save. It applies to the next packet.

**In the file:** open `config/celeris-common.toml` and set the values:

```toml
compressionLevel = 1
fastGameCompression = false
```

On newer NeoForge versions (26.3 and later), the file is named `celeris-local.toml` instead. If you edit the file by hand, restart the game or server.

## Change them on Fabric

**With Mod Menu:** open Mods, then Celeris, then Config. Changes apply at once and are saved for you. You need [Mod Menu](https://modrinth.com/mod/modmenu) for this screen.

**In the file:** Celeris creates `config/celeris.properties` the first time it starts. Open it and set:

```properties
compressionLevel=1
fastGameCompression=false
```

Restart the game or server after you edit this file by hand.

## Allowed values

For `compressionLevel`, use a whole number from 0 to 9. For `fastGameCompression`, use `true` or `false`.

On Fabric, a number outside that range is replaced by the nearest allowed value, 0 or 9, and a warning goes to the log. A value that is not a number is replaced by the default, 1.

## Examples

**The server CPU is busy, and bandwidth is not a concern.** Use 0. Celeris does not compress the data it sends.

**Players have slow connections, and the server has CPU to spare.** Try a higher value, such as 5 or 9.

**You are not sure.** Keep the default, 1.
