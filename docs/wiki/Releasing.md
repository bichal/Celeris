# Releasing

This page is for maintainers.

## Steps

1. Set the new version under `[mod]` in `mod.stonecutter.properties.toml`.
2. Write what changed for players in `docs/changelogs/VERSION.md`, with the latest file there as a model. In
   `CHANGELOG.md`, give the changes under *Unreleased* the version and the date.
3. Commit and push. Every push does a dry run. In that CI run, open the `release-preview` artifact and check the pages
   and files.
4. From the `bichal-build-logic` folder, check the release, then start it:

```bash
./bichal release celeris          # is the changelog there, and is everything committed and in sync?
./bichal release celeris --push   # the same, then pushes the tag v<version>
```

To let people try it before that, add `--beta` or `--alpha`: it tags the next one of that version (`v<version>-beta.1`,
then `-beta.2`...), as often as you like and with nothing to commit. The sites show it as a beta or an alpha.

The tag makes CI build every library and jar, test them, and publish them to GitHub, Modrinth, CurseForge and the
Maven repository. If one of the sites fails, the others still get theirs, and the *Publish release* workflow
uploads the files that are missing. The build logic's wiki explains
[how a release works](https://github.com/bichal/BichalBuildLogic/blob/main/docs/wiki/Publishing.md).

## This wiki

The pages are in `docs/wiki/`: edit them there, and not in the wiki. The *Mods* workflow of the build logic brings them here,
with each release that it starts, or alone with the action *wiki*.
