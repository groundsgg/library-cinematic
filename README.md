# Grounds Cinematic

An MIT-licensed camera library for JVM 25. Use the Kotlin core from Java or Kotlin without a Minecraft server or Grounds services. The editor and Minestom adapter are optional.

Run `./gradlew test`, `./gradlew spotlessApply` and `./gradlew build` from the repository root.

Start with the [Java example](#use-from-a-standalone-java-project) for a server-free integration, the [Minestom demo](#local-minestom-camera-demo) for an in-game preview or the [JSON format reference](docs/formats.md) to generate and validate assets.

## Sampling a flight

```kotlin
import gg.grounds.cinematic.core.*

val focus = Vec3(8.0, 3.0, 5.0)
val flight = Flight(
    points = listOf(
        Point(Vec3(0.0, 2.0, 0.0), focus),
        Point(Vec3(5.0, 4.0, 1.0), focus, holdSeconds = 1.0),
        Point(Vec3(12.0, 2.0, 3.0), focus)
    ),
    legs = listOf(Leg(speed = 4.0), Leg(seconds = 3.0)),
    totalSeconds = 10.0
)
val pose = flight.sample(2.5)
val preview = flight.polyline(maxDeviation = 0.02)
```

All times use seconds. Positions and targets share one coordinate system in blocks. Translate both by the host anchor. Construct once per edit and sample from elapsed monotonic time. The host owns chunk preparation, orientation, camera control and cleanup.

- Centripetal Catmull-Rom is the default. Choose `Curve.LINEAR` for straight segments. A bounded adaptive chord table approximates travel distance. The preview uses the same curves with a separate spatial tolerance.
- Each leg uses blocks per second or an explicit duration. A requested total scales flexible durations proportionally after reserving holds and fixed durations. Arrival times precede holds. Smoothstep eases each selected leg independently, stopping at its boundaries.
- The target interpolates between adjacent targets using eased travel progress. Sampling clamps to the clip. Invalid parameters or a sampled camera coinciding with its target throw `IllegalArgumentException`. Hosts must release camera ownership on failure.
- Preview vertices approximate geometry. Obtain time markers by sampling at integer seconds. Several seconds can occupy one position during a hold.

## Panning and tracking

Use a pan to turn independently of travel speed. The camera can rotate during a hold. A live target can instead follow a moving subject, such as a vehicle.

```kotlin
val pan = Pan(listOf(PanKey(0.0, 170.0, 0.0), PanKey(3.0, -170.0, 12.0)))
val turning = flight.sample(1.5, pan)
val moving = Aim { seconds, _ -> Vec3(seconds, 2.0, 4.0) }
val tracking = flight.sample(1.5, moving)
```

Yaw and pitch use degrees. Zero faces +Z, positive yaw turns toward −X and positive pitch looks down. Adjacent keys take the shortest yaw turn, so use intermediate keys for longer rotations. A pan holds its first and last orientations outside the key range. Smoothstep eases into and out of each key. Use `Easing.CONSTANT` for uniform angular speed.

For Minestom, set `playback.aim = moving` for one viewer. Supply target positions relative to the playback anchor. Return `null` if the subject disappears. The camera then uses the shot's pan or the path's original look target. Live tracking uses elapsed time across the whole sequence. Each recorded pan starts on its own shot clock.

Try `/sequence pan` in the Minestom demo. The [example shot](examples/cinematics/sequences/pan.json) turns for two seconds at rest, then the [path](examples/cinematics/paths/terrace.json) accelerates and brakes smoothly. A pan raises the sequence version to at least 2. Each pan accepts 1–128 strictly increasing key times from zero through the shot duration. Custom effect settings take precedence and produce sequence version 3. Live targets are supplied by the host at runtime.

### Recording a pan in the editor

Add two camera points, face the starting direction and run `/cine pan 0`. Turn toward the final direction and run `/cine pan end`. Use `/cine pan 1.5` for an intermediate key. Recording at an existing time replaces that key. The optional final argument `constant` or `smoothstep` controls the entire pan. Use `/cine pan remove 2` to remove the second key in time order, `/cine pan clear` to restore path targets, or `/cine undo` to undo the last change.

The Minestom demo plays the draft with `/cine play`. When embedding `CameraEditor`, set `previewDraft` to render the full draft using `Playback.sequence(draft.compile(), ...)`. The original flight callback receives only the path.

Pan times scale proportionally when a route edit changes total duration. Removing all but one camera point clears the pan. Drafts with pans use version 3, or version 4 when they also contain custom effect settings. Export keeps the pan in the sequence and leaves the path reusable.

### Preview controls for host applications

Create one `PreviewClock(plan)` and `CueTrack(plan, output, packed)` per viewer. Start ticking after camera preparation. Use `clock.tick(monotonicNanoseconds)` for the pose and cue time. Check completion after advancing the cues. Keep a paused camera on the displayed pose even if a live target moves.

- Call `clock.pause()` and `track.freeze(clock.seconds)` to hold the current frame. The host stops its own active sounds. Call `clock.resume()` to continue on the next tick.
- Call `clock.jump(index)`, `clock.previous()` or `clock.next()` to pause on a point. Indices start at zero. Simultaneous arrivals at a cut share one visible stop.
- Call `track.seek(clock.seconds)` and snap the camera to `plan.sample(clock.seconds)`. Seeking restores the latest caption and visual effects without playing skipped sounds. Future arrivals fire again after a backwards jump.
- Normal transitions use the animated pack passes. Interrupting a transition switches that ramp to the pack's static intensity levels until it finishes.

## Shared adapter checks

The Gradle test fixtures provide `DemoRoutes.corner()` (five points, 24 seconds) and `DemoRoutes.longFlight()` (512 blocks, 64 seconds). Compare both adapters at identical elapsed times. With a world origin aligned to chunk boundaries the short path crosses x = 16. The long path tests distance numerically. Chunk visibility, camera motion and private editor displays still require in-client verification.

## Use from a standalone Java project

With JDK 25 installed, run these commands from a fresh checkout. Gradle resolves public dependencies and places the snapshot in a local directory inside this checkout.

```sh
./gradlew :cinematic-core:publishAllPublicationsToDemoRepository
./gradlew -p examples/java run
```

The [Java example](examples/java) is a separate Gradle build. It consumes the Maven coordinate `gg.grounds:cinematic-core:0.1.0-SNAPSHOT` from `build/demo-repo`. For your own project, point a Maven repository at the absolute path of that directory and include Maven Central for the Kotlin standard library. The prototype has no hosted release yet.

The core requires no server, player account, Grounds services, private repositories, resource packs or credentials. Supply your own clock and world coordinates. Host-specific playback, permissions and networking belong in separate adapters.

## License

[MIT](LICENSE). See [NOTICE](NOTICE) for the Gradle Wrapper.

## Local Minestom camera demo

Run `./gradlew :examples:minestom:run` with JDK 25. Connect a Java Edition 26.4.1 client to `127.0.0.1:25589`. The offline test server listens on loopback only. Keep it local. It creates a disposable world with lit landmarks.

- Use `/sequence reprise` for two shots on the same path with different captions. With the optional pack active, use `/sequence reprise pack` to see the warm and monochrome passes. The Gradle demo reads `examples/cinematics/`. A standalone distribution reads `cinematics/` in its working directory unless you set `-Dcinematic.assets=<directory>`. Copy both `paths/` and `sequences/` from a Paper export to that directory. Coordinates are absolute in the demo.
- Use `/shortflight` for the 24-second turn or `/longflight` for the 64-second, 512-block crossing. Press Shift or use `/skip` to return. You can also launch with `--args=short` or `--args=long` to start six seconds after spawn.
- The player stays at the position where playback began. A private empty display carries the view. A second player should retain their own view. Verify both normal completion and early exit. Check the original terrain and movement after each return.
- The long route looks back at its fixed target after crossing the midpoint. Watch terrain loading on both sides of the crossing and at the far end.

### In-game route editor

The local demo opens the editor on join. Select a hotbar slot and right-click to use its tool. Open slot 9 to exit, then use `/cine` to return. You can also use `/cine tools`, `/cine exit` and `/cine help`.

| Slot | Action                                                    |
| ---- | --------------------------------------------------------- |
| 1    | Add a camera point at eye level.                          |
| 2    | Aim at a cube and select it.                              |
| 3    | Move the selected point to your current view.             |
| 4    | Set the selected point's target to your eye position.     |
| 5    | Edit speed, hold time and easing in one dialog.           |
| 6, 7 | Select the previous or next point, wrapping at both ends. |
| 8    | Preview the route. Press Shift to stop.                   |
| 9    | Open the editor menu to manage routes and points.         |

The menu asks before overwriting an existing file. Select a point to insert before it or delete it.

The hotbar uses client-only inventory packets. The editor intercepts inventory clicks, drops, swaps and world interactions while active. Leaving resends your current server inventory and restores the original selected slot. Save before disconnecting. Leaving the tools keeps your draft in memory during the session.

Double-tap Jump to fly in the demo. Look toward your subject, run `/cine add`, move and repeat. Each point captures your eye position and a target five blocks ahead. A solid cyan line with direction arrows follows your route. Green marks the start and red marks the end. Only you see these numbered displays. Click a number in `/cine list` or run `/cine select 2` to see the arrival time, incoming travel time and dashed yellow sightline. Return with `/cine overview`. No pack is needed.

| Command                                | Result                                                               |
| -------------------------------------- | -------------------------------------------------------------------- |
| `/cine list`                           | Show coordinates and timing. Numbering starts at 1.                  |
| `/cine insert 2`                       | Insert your view before point 2.                                     |
| `/cine target 2`                       | Set point 2’s viewing target to your current eye position.           |
| `/cine move 2`                         | Replace point 2 with your view and keep its timing.                  |
| `/cine delete 2`                       | Remove point 2.                                                      |
| `/cine speed 1 4`                      | Travel from point 1 to 2 at an average of four blocks per second.    |
| `/cine ease 1 smooth`                  | Ease into and out of that leg. Use `constant` for steady speed.      |
| `/cine hold 2 1.5`                     | Pause at point 2 for 1.5 seconds.                                    |
| `/cine hide`, `/cine show`             | Toggle your markers. Editing shows them again.                       |
| `/cine play`                           | Hide the displays and fly your route. Press Shift to stop.           |
| `/cine save tower`, `/cine load tower` | Write or replace your local file, or open it in the editor.          |
| `/cine clear`, `/cine undo`            | Clear the draft or toggle the last change. Undo also covers loading. |

Files live under `cinematics/<player-uuid>/<name>.json` relative to the server working directory. Names use 1–48 lowercase ASCII letters, digits, underscores or hyphens. Use `CameraDraft.fromJson` and `toJson` for editable drafts. Each point has absolute XYZ arrays for `position` and `lookAt`, a `holdSeconds` value, and outgoing `speed` and `easing` (`CONSTANT` or `SMOOTHSTEP`). A single point can be saved. Playback needs at least two.

The demo works best near spawn or along the positive X axis within the preloaded corridor. The editor accepts up to 128 points, 3200 blocks and 8192 path vertices. It keeps up to 384 nearby displays within 48 blocks. To embed it, register `CameraEditor`, provide your own permission and playback callbacks, forward `PlayerPacketEvent` to `packet` and `PlayerCustomClickEvent` to `click`, call `tick(player)` on player ticks and `forget(player)` on departure. Scope the directory to a single world. This local file store runs synchronously and assumes trusted builders.

### Integrating the experimental adapter

The optional `cinematic-minestom` module targets Minestom `2026.12.17a-26.4.1`. The host supplies Minestom, schedules `Playback.tick(System.nanoTime())` on player ticks and owns input routing. Serialize operations per connection. Call `skip()` on explicit skip and `close()` before transfer, disconnect, replacement or shutdown. Give a session exclusive camera ownership. An interrupted session must never resume on another connection.

Implement `DisplayCamera.Terrain` for your world. Preparation may wait up to five seconds. During playback a missing window fails the flight. The demo preloads a narrow corridor and sends a moving window of terrain packets to one viewer. It assumes a static test world. It does not migrate entity tracking or confirm client rendering. Production hosts must integrate their own chunk and visibility policies.

### Clean view and optional post effects

The default presentation sends a spectator view only to the camera viewer. The player's actual server game mode stays unchanged. On Java Edition 26.4.1 this hides the hand, normal crosshair, hotbar, health and hunger during the test flight. Exit restores the current server mode and ability flags. Use `Presentation(cleanView = false)` if your host handles the view itself.

The host must retain control of movement and interactions during a flight. Spectator controls, crosshairs over interactable targets, chat, local tutorial prompts, debug overlays and other plugins' UI can still appear. Pause your own overlays for the duration of the camera session. This is not a client-wide F1 toggle.

Build the optional pack with `./gradlew :examples:minestom:cinematicPack`. Put `examples/minestom/build/packs/cinematic-pack-26.4.1.zip` in the client's resource pack folder and activate it before using the demo commands.

| Command     | Effect                                   |
| ----------- | ---------------------------------------- |
| `/vignette` | Gradually darkens the edges of the image |
| `/noir`     | High-contrast grayscale                  |
| `/warm`     | Warm color grade                         |

The regular flights work without this pack. The demo trusts manual pack selection. In an integration, confirm that the matching assets loaded before requesting custom effects. Pass an ordered list of effect keys to combine passes. The host owns coordination with other users of the post-effect channel and supplies the currently desired effects on exit.

```kotlin
val presentation = Presentation(
    effects = listOf(Key.key("cinematic:warm"), Key.key("cinematic:vignette")),
    underlyingEffects = { currentHostEffects() },
)
val camera = DisplayCamera(player, terrain, presentation)
```

With no effect keys the adapter leaves the post-effect channel untouched.

### Timed effects

Run `/cinema` with the **built ZIP** enabled. The 24-second demo opens from black, brings in letterbox bars, ramps the vignette up and down, adds a soft bloom around highlights and fades to black before returning control. The ZIP build runs `TimelineShader.generate` on the keyframes in `BakeShowcase.kt` to create `assets/cinematic/shaders/include/showcase.glsl`. Rebuild and reload the ZIP whenever these keys change.

Use `Presentation(effects = listOf(Key.key("cinematic:showcase")))` for the baked clip. A single post effect evaluates all channels every rendered frame, starting when the client first renders it. Its clock follows Minecraft game time and can drift from server playback during lag. Keep clips under 600 seconds. Skip removes the effect immediately.

For timelines defined at runtime, pass the tracks to the camera instead.

```kotlin
val timeline = EffectTimeline(
    EffectTrack(Effect.FADE, listOf(EffectKey(0.0, 1.0), EffectKey(2.0, 0.0))),
    EffectTrack(Effect.LETTERBOX, listOf(EffectKey(0.0, 0.0), EffectKey(2.0, 1.0))),
)
val camera = DisplayCamera(player, terrain, timeline = timeline)
```

Each channel uses strictly increasing times in seconds and strengths from 0 to 1. It starts at zero before its first key and holds its last value. The default interpolation is smoothstep. Choose `Easing.CONSTANT` for a linear ramp. Runtime playback samples the camera and effects at the same elapsed time. Skip releases the presentation immediately.

Minestom applies static keys first, then bloom, vignette, letterbox and fade. The runtime adapter uses 20 nonzero levels per channel and sends changed combinations only. Maximum letterboxing covers 12.5% at each edge. Bloom uses a local 25-tap highlight filter. Test shader cost and visible stepping on your target devices.

## Sharing routes between platforms

The `cinematic-editor` module exposes `CameraDraft`, `RouteEditor`, `DraftFiles` and `routeGeometry` in `gg.grounds.cinematic.editor`. It depends on the core and Gson. It has no Minecraft server or Grounds service dependencies. Java callers should import the editor package and recompile. The Minestom package retains Kotlin aliases for `CameraDraft` and `CameraNode`.

Use `CameraDraft.fromJson(json)` for [draft versions 1–4](docs/formats.md). With at least two points, use `draft.flight` for motion alone or `draft.compile()` for the pan and event timeline as well. Call `routeGeometry(draft, selected)` with a zero-based point index or `null` for the overview. Each beam describes two absolute endpoints, width and tint. Labels carry a role, point number and timing. Hosts handle language, visibility, permissions and entity lifetime.

### Point timeline

A `CameraNode` stores its cue and outgoing leg. Routes without events, hard cuts or pans keep the version 1 schema. Version 2 adds a `timeline` object to each point with non-default settings. Points may omit the entire object. When present it has the following required fields. Version 4 also accepts [effect settings](#layering-effects).

```json
{
  "caption": "Look up",
  "sound": "WIND",
  "grade": "WARM",
  "transition": "BARS_IN",
  "cut": false
}
```

Captions accept up to 64 characters without control characters. Sounds are `NONE`, `CLICK`, `WIND`, `PORTAL` or `SPLASH`. Grades are `KEEP`, `CLEAR`, `WARM`, `NOIR`, `VIGNETTE` or `BLOOM`. Transitions are `NONE`, `FADE_IN`, `FADE_OUT`, `BARS_IN` or `BARS_OUT`. A cut holds the pose until the next arrival. Use `Flight.segments` to draw paths with gaps at cuts.

Create a new `Timeline(draft)` per playback and call `advance(elapsedSeconds)` with the camera clock. Each arrival, including point zero, emits its zero-based index and cue once. The host renders the effects and handles cleanup. Paper and Minestom share `CueTrack` for subtitle timing, sounds, grades, transitions and cuts. For a custom adapter implement `CueOutput`, advance the track once per tick, then check `finished` to allow final cues to finish. Release the output on completion, skip or interruption.

### Layering effects

Build the matching pack with `./gradlew :examples:minestom:cinematicPack`. Try `/sequence layers pack` in the Minestom demo after enabling it. The [example](examples/cinematics/sequences/layers.json) combines a warm grade, vignette and bloom with half-height letterboxing, then fades to black.

Add an optional `effects` object to a cue. Drafts that use it export as version 4 and sequences as version 3. Older documents retain their defaults.

```json
{
  "durationMs": 1500,
  "strength": 50,
  "vignette": 75,
  "bloom": 25
}
```

- Fade and letterbox transitions accept durations of 250, 650, 1000, 1500, 2000 or 3000 milliseconds. Strength is the peak opacity or bar height in percent, with choices of 25, 50, 75 or 100. Defaults are 650 and 100. Use the same strength on the reverse transition to avoid a jump.
- Vignette and bloom each accept 0–100 percent in steps of five. Omit a layer to retain its current value or set it to zero to disable it. Explicit layers override the matching legacy grade. Use WARM or NOIR for independent color grading.
- The pack animates normal transitions per frame. Pause, seek and interrupted ramps use matching static levels. Without pack support, camera motion, captions and sounds still work.

### Reusable camera paths and sequences

A [camera path](examples/cinematics/paths/orbit.json) contains positions, look targets, holds, speed, easing and cuts. A [cinematic](examples/cinematics/sequences/reprise.json) lists shots in playback order. Each shot references a path by ID and has its own `cues` array. Use an empty array for a shot without events. JSON point numbers start at 1. Kotlin indices start at 0. Each point accepts one cue per shot.

```kotlin
val files = CinematicFiles(Path.of("examples/cinematics"))
val plan = files.load("reprise")
val cursor = plan.timeline()
val pose = plan.sample(elapsedSeconds)
cursor.advanceTo(elapsedSeconds) { arrival -> render(arrival.cue) }
```

Create one cursor per playback and advance it with the same clock used for sampling. At a join the camera cuts to the incoming shot. If the outgoing and incoming points share a timestamp, both arrivals fire in that order. Effects persist until another cue changes them. For custom rendering, Minestom's `Playback(plan, anchor, view) { arrival -> ... }` manages its own cursor and calls the host for each arrival.

For the built-in Minestom renderer use `Playback.sequence(plan, anchor, player, terrain, packed = packLoaded)`. It owns the cursor, private camera, captions and sounds. Pack effects default to off. Enable them only after the viewer has loaded the matching pack. Supply a `Presentation` with `underlyingEffects` if another system manages the player's post effects. Tick and close the returned playback like a regular flight.

Use `files.export(id, draft)` to split an existing draft into two new files. IDs match `[a-z0-9_-]{1,48}`. Loading resolves all paths and validates cue references before playback. For other storage backends, use `Cinematic.fromJson(text).compile { id -> CameraPath.fromJson(readPath(id)) }`. The resolver runs once per distinct ID per compilation.
