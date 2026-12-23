# Native libraries

Some parts of Celeris are written in C and C++, because they run much faster there. They are compiled into one library file per system: `.so` on Linux, `.dll` on Windows and `.dylib` on macOS. The library files sit inside the Celeris jar.

## What is inside

| Library | What it is | Source code |
|---|---|---|
| zstd 1.5.7 | Zstandard, a compression library from Meta, released under the BSD 3-Clause license. It is built from the official release, plus a few small Celeris functions so that Java 21 can call it. | [native/zstd](https://github.com/bichal/Celeris/tree/main/native/zstd) |
| libdeflate 1.25 | A faster version of deflate, the compression Java and Minecraft use, by Eric Biggers, released under the MIT license. It is built from the official release, into the same file as zstd. | [native/zstd](https://github.com/bichal/Celeris/tree/main/native/zstd) |
| Physics kernel | Celeris's own code that moves batches of items and bodies. | [native](https://github.com/bichal/Celeris/tree/main/native) |

## How they are built

- GitHub Actions builds each library on its own system.
- Each release is built from the same tagged commit as its source files.
- Nothing is built by hand, and no compiled library is kept in the repository.

The release workflow packs the libraries into the jars and uploads them. The release page also has a Java only file, with no native parts at all.

## What happens if a library does not load

Celeris does not stop. It uses the Java code instead, and the log says which one it chose. See [Troubleshooting](Troubleshooting.md).

## Where they are unpacked

Java can only load a library from a file, so Celeris copies it out of the jar: to `celeris/natives` in the cache folder
of your user (`%LOCALAPPDATA%` on Windows, `~/Library/Caches` on macOS, `~/.cache` on Linux), or to a new temporary
folder if it cannot write there. Later starts use the same copy, after checking it
is still the same as the one in the jar. You can delete the folder while the game is closed.
