# Cinematic 1.x compatibility policy

This policy starts with the first 1.0.0 release. The 0.x series has no migration guarantee for APIs or asset formats. The release tag and its published Maven
artifacts establish the baseline.

## Scope

| Module               | 1.x status     | Supported surface                                                               |
| -------------------- | -------------- | ------------------------------------------------------------------------------- |
| `cinematic-core`     | Stable         | Documented Java and Kotlin camera, motion and sampling APIs                     |
| `cinematic-editor`   | Stable         | Documented Java and Kotlin scene, validation, authoring, binding and media APIs |
| `cinematic-minestom` | Stable adapter | Documented playback and editor APIs on the specified Minestom runtime           |
| `cinematic-npc`      | Experimental   | Opt-in NPC bridge built with `-PwithNpc` and access to `npc-core`               |

For stable modules, a 1.x update must allow existing Java and Kotlin callers to
recompile and previously compiled callers to link and run. Preserve JVM signatures,
named Kotlin parameters, documented nullability, callback order and ownership of
resources. Keep deprecated entry points working through 1.x and document their
replacement. Reserve breaking changes for a major release. Treat new abstract
interface members and exhaustive enum or sealed-type changes as breaking.

This covers documented public declarations. Kotlin internals, example commands,
build tasks, editor lock files, caches and host-specific pack or packet layouts
are outside the guarantee. Experimental adapter changes must be called out in release
notes. Pin that adapter and its NPC dependency together.

## Runtime and assets

The qualification environment uses JDK 25, Kotlin/JVM 2.4.0 and Gradle 9.5.1.
Core and editor run without Minecraft or Grounds services. The Minestom host supplies
`net.minestom:minestom:2026.12.17a-26.4.1` for Java Edition 26.4.1. The optional
NPC build uses `gg.grounds:npc-core:2.1.0`. Qualify other runtime versions separately.
Keep the Java baseline and existing supported host combinations available throughout
1.x.

A 1.x reader must read files written by earlier 1.x writers and preserve their
documented meaning on re-export. Formatting and key order may change. Give incompatible
formats a distinct version. Older readers may reject newer versions. Report unsupported
portable scenes through `SceneValidator` or `SceneStore` before replacing a file or
opening a camera. Direct JSON readers throw `IllegalArgumentException`.

The [Kotlin consumer](examples/kotlin/src/main/kotlin/Market.kt) checks canonical
round trips and rejection of version 999 for the shipped draft, paths, sequences
and portable scenes. A stored portable scene is limited to 256 KiB, 128 paths
and 128 chapters including the entry. A path has 2–128 points. Each chapter
has 1–128 shots and up to 32 actors. These are validation limits.

## Playback measurement

Run the [packaged consumers](examples/PACKAGES.md#verify-packaged-modules).
The Minestom consumer measures one shared clock, 32 camera views and one guard
per view. Each round runs 100 ticks at simulated 50 ms intervals. It warms up
for five rounds and measures 20 more. After each round it pauses the group,
skips one viewer, resumes the others and closes the group. Each camera and
actor must close exactly once.

On Linux x86-64, Ryzen 9 9950X3D and Temurin 25.0.2, a local qualification run
measured 0.018 ms median and 0.036 ms p95 per group tick over 2,000 ticks.
The test uses in-memory views and excludes networking, packet encoding, terrain,
rendering, audio devices and initial loading. It establishes no production
viewer limit. Compare runs on the same host and inspect regressions before release.

## Release checks

1. Run the normal build, Dokka, archive verification and all three [standalone consumers](examples/PACKAGES.md#verify-packaged-modules).
   With package access, also run `./gradlew -PwithNpc build verifyDemoArchives`.
2. From 1.0 onward, retain the tagged asset corpus and compiled Java and Kotlin
   consumers. For each later 1.x candidate, compare the public API against the
   baseline and the preceding release. Run those compiled consumers against the
   candidate, then recompile their sources and rerun the assets and cleanup tests.
3. Review the [Release Please configuration](release-please-config.json), proposed
   version, changelog, dependency updates and required checks. Verify the
   [market acceptance](https://github.com/groundsgg/library-cinematic/issues/10)
   before tagging 1.0. Repeat it for changes to playback or export and record
   the map version and scene checksum.
4. The [tag workflow](.github/workflows/release.yml) publishes the default modules
   and then runs all three consumers against the exact released version. Verify
   the workflow results and the published classifiers before announcing support.
