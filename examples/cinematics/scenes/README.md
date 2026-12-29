# Portable scenes, version 1

See the [package guide](../../PACKAGES.md) for Java and Kotlin imports.

[market.json](market.json) contains the market square, its dialogue and two alternative endings. Load it directly from UTF-8 text with the editor module. No server, working directory or secondary asset lookup is required to sample the plan.

```kotlin
import gg.grounds.cinematic.asset.SceneDocument

val scene = SceneDocument.fromJson(text)
val camera = scene.plan.sample(7.5)
val sky = scene.plan.environment(7.5)
val exported = scene.toJson()
```

## Reading the example

- The document has type `scene` and version `1`. Its version covers all embedded tracks. The separate path and sequence files elsewhere in the examples have independent version numbers.
- Scene, path and actor IDs use 1–48 lowercase ASCII letters, digits, underscores or hyphens. Path and actor IDs each have their own scene-local namespace. A shot selects an embedded path by ID. Several shots can reuse a path with different cues or pan keys.
- Positions, targets and offsets are XYZ vectors in blocks. Movement speed is in blocks per second. Angles are in degrees. Holds, transitions, clip durations and start times are in seconds. Clip speed is a multiplier. Pan times are shot-local. Stage time starts at the beginning of the sequence.
- Each cue fires on arrival at its one-based point within the shot. The Kotlin and Java APIs index points from zero. The first cue sets clear weather and time of day to 1500 Minecraft ticks. Effect durationMs values use milliseconds.
- Camera focus follows the local actor `guard`. The guard starts walking after three seconds, looks at the camera from second seven and plays the wave clip at 7.3 seconds. The host resolves the model reference, clip library and camera anchor. An event such as `demo:farewell` is a marker for the host.
- Keep viewer identities, credentials, permissions, executable handlers, locks and undo history outside the document. The optional stage contains authored tracks only. Loading an unsupported version fails in memory and leaves the input file untouched.

## Dialogue and story chapters

The root ID names the entry chapter. The optional `chapters` object maps additional IDs to their own shots, stage, dialogue and exits. All chapters share the root path library. A document can contain up to 128 chapters including the entry. Cycles are allowed. The playback transition budget defaults to 64 and accepts 1–256 joins.

The Minestom demo loads this file for `/story`. It presents the guard’s question at second seven. The viewer can select `gate` for a 1.5-second camera move or `square` for a cut. Both destinations retain the same guard. Commands and translations live in the host.

- Each `dialogue` array contains up to 1,024 ordered lines. Use `SUBTITLE`, `NARRATOR`, `SPATIAL` or `INTERACTIVE`. A spatial line requires a speaker ID from the local stage. Passive lines must fit within the chapter and cannot overlap.
- Each text contains an `id` for the translation catalog and a readable `fallback`. For choices, the ID also identifies the answer and follows the same naming rules as a chapter ID. The host can translate labels independently for each viewer.
- An optional final interactive line pauses the scene. Its duration is a real-time timeout in seconds. Supply 1–16 distinct choices and a matching `decision.branches` entry for every ID. To ask another question, link to another chapter.
- A chapter can instead use an `automatic` link at natural completion. Links accept a target chapter ID, a join mode (`CUT`, `TRAVEL` or `FADE`), a duration in seconds and a `keepActors` list. Retained roles need matching sources and references at both ends.
- The decision rule is `INDIVIDUAL`, `MAJORITY` or `LEADER`. Participants and leader identity come from the host. Optional `decision.fallbacks` map `TIMEOUT`, `NO_MAJORITY` or `DISCONNECTED` to links. The loader validates and preserves these links. Automatic fallback playback is still pending. Cancellation and skipping never select an answer.

Use `scene.graph` for playback and create a fresh dialogue track per visit from `scene.chapters`. Use the compiled plan for that chapter from `scene.graph.scenes`. The loader validates all chapters before host capability checks run.

## Checking a scene before playback

Use the same validator on the build server, during bundle checks and in the playback host. The asset ID must match the JSON document and the filename without its extension.

```kotlin
val validator = SceneValidator()
val result = validator.validate("market", text)
result.problem?.let { problem ->
    println("${result.assetId} ${problem.code} ${problem.path}")
}
```

A successful result exposes the compiled plan through `document.plan`. A failure contains the first problem and no playable document. Use the enum name for localization. For example, an unknown path in the first shot produces `UNKNOWN_REFERENCE` at `$.shots[0].path`. Array indices in diagnostics start at zero even when a cue refers to a one-based point number.

Pass optional `SceneCheck` implementations to the validator in execution order. They can inspect additional tracks or a snapshot of available models and renderer capabilities. Return `MISSING_CAPABILITY` for an unavailable host feature. Keep these checks free of side effects. Acquire the camera, actors and audio only after validation succeeds.

## Storage limits

- Each document can contain up to 256 KiB of UTF-8 data (262,144 bytes). The JSON reader allows 32 levels below the root. Duplicate object keys and non-finite numeric values are rejected.
- A scene supports up to 128 paths, 128 shots and 32 actors. Each path has 2–128 points. Each actor has 1–128 waypoints. The limit for each list of cues, gaze keys, focus keys, pan keys or animation clips is 128.
- Use `SceneStore(directory, validator)` for a dedicated scene directory. Call `load("market")` or `save("market", text)`. The store rejects symbolic links and special files. Keep the directory and its parents under host control during access.
- Saving validates the text before writing a temporary file in the same directory. The old file remains in place if validation or atomic replacement fails. Filesystems without atomic replacement return `IO_ERROR`.

## Media

Each chapter owns its `audio` intervals and `visuals` layers. Audio assets are catalog keys. Use either an actor ID or a fixed position for spatial sound. Times, offsets, periods and fades use seconds. Volume and visual intensity range from zero to one.

Call `document.checkVisuals(registry)` before taking control of a viewer. Each layer selects the first available provider in order. The market requests a pack vignette with a particle fallback. A missing required layer fails preflight. Pass `external = true` to preflight, preset opening and cue playback to suppress screen layers and fades for an external camera.

## Template bindings

The market template declares a pivot and three required slots. The host supplies a model reference for `host`, localized text for `question` and an authored position for `door`. Call `document.instantiate(destination, yaw, bindings)` with a `TemplateBindings` builder or a map. Positive yaw rotates around the pivot in Minecraft degrees. Use a zero playback anchor with the resulting world coordinates.

A role keeps its authored ownership policy across all chapters. Shared WORLD roles require explicit permission from the host predicate for each role ID and resolved reference. Keep host lookups and live actor leases outside the document.

## Chapter transitions

Forward resolved votes to `playback.decide(reason, answer)` on the viewer thread. Only SELECTED accepts an answer. TIMEOUT, DISCONNECTED and NO_MAJORITY follow the corresponding explicit fallback when present. Cancellation and skip never supply a vote.

Links release actors except those named in `keepActors`. Set `keepEnvironment` to inherit the last sampled clock and weather until the destination supplies its own values. Set `keepAudio` to transfer active voices to matching opening clips with the same asset, resolved event, bus, source and period. Otherwise both channels reset. TRAVEL interpolates from the displayed camera pose while the new chapter clock waits.

## Reproduce the market fixture

From the repository root with JDK 25, run `./gradlew :cinematic-minestom:test --tests '*MarketExportTest'`. The regular CI build includes this suite. It loads the checked-in JSON, exports it and reads it back. The test uses local camera, actor, sound, dialogue and particle adapters. No server process, account, pack or Grounds service is needed.

The suite compares sequential samples with seeks, exercises both routes and checks viewer isolation, group timing, failed rendering, invalid saves and cleanup. Visual acceptance in a Minecraft client is a separate step.
