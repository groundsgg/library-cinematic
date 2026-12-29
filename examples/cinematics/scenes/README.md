# Portable scenes, version 1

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
