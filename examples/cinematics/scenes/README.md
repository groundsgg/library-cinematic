# Portable scenes, version 1

See the [package guide](../../PACKAGES.md) for Java and Kotlin imports.

[market.json](market.json) contains the camera and stage for one market square sequence. Load it directly from UTF-8 text with the editor module. No server, working directory or secondary asset lookup is required to sample the plan.

```kotlin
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
