# Requirements and files

## What you need

- Minecraft 1.20 to 26.4.1.
- NeoForge, or Fabric with [Fabric API](https://modrinth.com/mod/fabric-api). On 1.20 and 1.20.1, Forge as well.
- Java 17 up to Minecraft 1.20.4, Java 21 up to 1.21.11, and Java 25 for 26.x.
- Celeris on each side that runs a mod that needs it: the client, the server, or both.

## Pick your file

Each file covers a range of Minecraft versions. Find your version in the table, and download that file. `VERSION` stands for the version of Celeris: take the newest.

| Minecraft version | NeoForge file | Java |
|---|---|---|
| 1.20 and 1.20.1 (Forge or NeoForge) | `celeris-VERSION+1.20.1.jar` | 17 |
| 1.20.2 to 1.20.4 | `celeris-VERSION+1.20.4.jar` | 17 |
| 1.20.5 and 1.20.6 | `celeris-VERSION+1.20.6.jar` | 21 |
| 1.21 to 1.21.6 | `celeris-VERSION+1.21.1.jar` | 21 |
| 1.21.7 to 1.21.10 | `celeris-VERSION+1.21.10.jar` | 21 |
| 1.21.11 | `celeris-VERSION+1.21.11.jar` | 21 |
| 26.1 to 26.3 | `celeris-VERSION+26.1.jar` | 25 |
| 26.4, 26.4.1 | `celeris-VERSION+26.4.jar` | 25 |

**Example 1:** You play Minecraft 1.21.4 with NeoForge. 1.21.4 is in the row "1.21 to 1.21.6", so you download `celeris-VERSION+1.21.1.jar`.

**Example 2:** Your server runs Minecraft 26.2 with NeoForge. 26.2 is in the last row, so you download `celeris-VERSION+26.1.jar`.

## Fabric

Fabric files have `-fabric` at the end of their name. Use the same row of the table as above.

**Example:** You play Minecraft 26.2 with Fabric. Download `celeris-VERSION+26.1-fabric.jar`.

You also need Fabric Loader 0.16 or newer, and Fabric API.

## Put the file in the mods folder

Copy the jar into the `mods` folder of your game or server. Remove any older Celeris jar first, so only one is there.

## Smaller downloads

The GitHub release page has two kinds of smaller files:

- One file per system: Windows, Linux or macOS. Each one has only the native parts for its system.
- A Java only file. It has no native parts, so it works on every system, but Celeris then uses its Java code paths.

Use these only if you want to save space. The normal file works everywhere.

Every file was started on each Minecraft version in its row before it was released.
