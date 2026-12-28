# Camera assets

Use UTF-8 JSON. The editor saves a draft for further editing. An export creates a path and a sequence. One sequence can use the same path multiple times with different captions, pans and effects.

| Asset       | File under the asset directory | Root fields                                | Reader                 |
| ----------- | ------------------------------ | ------------------------------------------ | ---------------------- |
| Draft       | `<id>.json`                    | `version`, `points`, optional `pan`        | `CameraDraft.fromJson` |
| Camera path | `paths/<id>.json`              | `type: "camera-path"`, `version`, `points` | `CameraPath.fromJson`  |
| Sequence    | `sequences/<id>.json`          | `type: "cinematic"`, `version`, `shots`    | `Cinematic.fromJson`   |

IDs match `[a-z0-9_-]{1,48}`. Pass the ID without a directory or extension. The file readers accept regular files up to 256 KiB each. Export requires both target names to be unused. Later edits to the draft leave exported files unchanged.

## Choosing the version

Use the first applicable row for each document. The writers select the version from the actual content.

| Content                                                   | Draft | Sequence |
| --------------------------------------------------------- | ----- | -------- |
| Any cue with non-default `effects`, with or without a pan | 4     | 3        |
| A pan without custom effects                              | 3     | 2        |
| A point event or hard cut without a pan or custom effects | 2     | 1        |
| Basic motion                                              | 1     | 1        |

A camera path always uses version 1. Store cuts on its points. Store events and pans on the shot that uses the path. Drafts have no `type` field. Omit unused optional objects. Changing only the version number can make a document unreadable.

## Points and shots

- Follow the [draft](../examples/routes/timeline.json) and [path](../examples/cinematics/paths/terrace.json) examples. Each point needs `position` and `lookAt` as three finite numbers in XYZ order, `holdSeconds` from 0 to 600, `speed` from 0.1 to 100 blocks per second and `easing` set to `CONSTANT` or `SMOOTHSTEP`. Coordinates are limited to ±30,000,000. Adjacent positions must differ. Keep the target distinct from the camera throughout the flight.
- A draft can hold up to 128 points. Playback and export require at least two. The route editor also limits the preview to 3,200 blocks and 8,192 vertices. For a stationary pan, use a hold on a point.
- In drafts, put the outgoing `cut` boolean inside the optional [timeline object](../README.md#point-timeline). On a path, include `cut` on every point and omit `timeline`. A cut holds the outgoing pose until the next arrival. The final point has no outgoing leg.
- A sequence contains 1–128 ordered shots. Each requires a `path` ID and a `cues` array, which may be empty. Use one cue per referenced point. Include `point` (one-based), `caption`, `sound`, `grade` and `transition`. Use the same values as the draft timeline. See [two shots on one path](../examples/cinematics/sequences/reprise.json).
- An optional [pan](../examples/cinematics/sequences/pan.json) belongs at the draft root or inside a shot. Its 1–128 keys use strictly increasing seconds relative to the shot, within the flight duration. Yaw and pitch are degrees. Pitch ranges from −90 to 90.
- Optional [effect settings](../examples/cinematics/sequences/layers.json) belong inside an event. Transition duration uses milliseconds. See [supported durations and strengths](../README.md#layering-effects). Color, bloom, vignette and bars can persist across shots. Set or clear them explicitly when a shot needs a different look.

## Validate before playback

Compile against the target asset directory to catch missing paths, out-of-range cue numbers and pans longer than their paths. Parsing a sequence alone cannot check those references. With the Minestom distribution built, run this from the repository root using JDK 25.

```sh
./gradlew :examples:minestom:installDist
jshell --class-path 'examples/minestom/build/install/minestom/lib/*'
```

Paste the following into JShell.

```java
import gg.grounds.cinematic.editor.*;
import java.nio.file.*;
var draft = CameraDraft.fromJson(Files.readString(Path.of("examples/routes/timeline.json")));
draft.compile().getDuration()
var files = new CinematicFiles(Path.of("examples/cinematics"));
for (var id : java.util.List.of("reprise", "pan", "layers")) {
    var plan = files.load(id);
    System.out.println(id + " " + plan.getDuration() + " seconds");
}
```

Use `/exit` to leave JShell. Replace the example paths and IDs to check your own files. Loading validates the files and references. Check the actual world, chunk visibility and resource pack on the playback server.
