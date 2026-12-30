# Cinematic packages

Java and Kotlin use the same class names. Start with `gg.grounds.cinematic` and append the package shown below. The package layout does not change Maven coordinates or JSON asset IDs.

| Artifact           | Package           | Examples                                                          |
| ------------------ | ----------------- | ----------------------------------------------------------------- |
| cinematic-core     | core              | Flight, Pose, Vec3                                                |
| cinematic-scene    | scene             | CameraDraft, Cinematic, CompiledCinematic, Timeline               |
| cinematic-scene    | actor             | Stage, Actor, ActorSession, ActorProvider                         |
| cinematic-story    | asset             | SceneDocument, SceneStore, SceneValidator, SceneCheck, DraftFiles |
| cinematic-scene    | validation        | SceneProblem, SceneError                                          |
| cinematic-editor   | editor            | RouteEditor, StudioFiles, SharedStudio                            |
| cinematic-dialogue | dialogue          | DialogueLine, DialogueTrack, DialoguePort                         |
| cinematic-story    | story             | StoryChapter, StoryGraph, DecisionRound                           |
| cinematic-scene    | audio             | AudioTrack, AudioRenderer                                         |
| cinematic-scene    | visual            | VisualPreset, VisualRegistry                                      |
| cinematic-story    | template          | SceneTemplate, SceneSlot                                          |
| cinematic-minestom | minestom.playback | Playback, CameraView, PlaybackGroup                               |
| cinematic-minestom | minestom.editor   | CameraEditor, RouteOverlay                                        |
| cinematic-minestom | minestom.media    | VanillaAudio, TimelineShader                                      |
| cinematic-paper    | paper             | PaperCamera, CameraSession, CameraFeed, PaperPerspective          |
| cinematic-npc      | npc               | NpcActors, NpcVisual                                              |

Use `cinematic-story` to validate and sample [portable scenes](cinematics/scenes/README.md) without a server. It brings in `cinematic-dialogue`, `cinematic-scene` and `cinematic-core`. Add `cinematic-editor` for interactive editing. Add the Minestom adapter for viewer playback. Use `cinematic-npc` with your own `NpcVisual` implementation for private copies and exclusive world ownership.

The [Java consumer](consumer/src/main/java/Consumer.java) shows how to combine a scene store, playback and decisions. The [Minestom example](minestom/src/main/kotlin/Demo.kt) shows Kotlin imports and editor wiring.

## Plug in your own providers

Create one `StoryProviders` per viewer. Pass your actor provider, dialogue port, line catalogue, locale supplier, audio renderer, sound resolver and visual registry. The optional live anchor lookup supports player-relative shots. Set `external = true` for a visual preset without screen overlays. Use `Playback.bindScene` before the first tick for individual decisions. For voting, supply the group result through `bindStory` and `decide`. See the [complete story demo](minestom/README.md).

## Paper camera

Add `cinematic-paper` and supply the Paper API at compile time. The [Java example](paper/src/main/java/PaperConsumer.java) compiles against the public 26.3 API. The client camera uses Mojang-mapped game packets. Check packet availability and tracking on your target Paper build before deployment.

Create one `PaperCamera` per plugin on the main thread. Call `play(player, plan)` for camera motion or use a `CameraFeed` to sample poses from your own timeline. The display is private to the viewer. Keep the route in sent chunks. A feed returns null to finish. Close an individual session to cancel it and close the driver on plugin shutdown. For an editor that already owns a tracked entity, use `PaperPerspective.focus` and close the perspective before removing the entity. The driver leaves dialogue input, actor rendering, effects and audio to the host.

## Verify packaged modules

The tested toolchain uses JDK 25, Gradle 9.5.1 and Kotlin/JVM 2.4.0. The Minestom consumer supplies Minestom 2026.12.17a-26.4.1 at runtime. Run these commands from the repository root.

```sh
./gradlew build verifyDemoArchives
./gradlew -p examples/java run
./gradlew -p examples/kotlin run
./gradlew -p examples/consumer run
./gradlew -p examples/paper run
```

The first command publishes all eight modules to `build/demo-repo`. It checks a Kotlin source and a generated Dokka Javadoc page inside each pair of classifier archives. All four builds have their own settings and resolve the local Maven coordinates without project substitution. They read the same version from `version.txt`. For an isolated version, use `-PversionOverride=VALUE` for publication and `-PcinematicVersion=VALUE` on each consumer invocation.

The [portable Java](java/src/main/java/CameraDemo.java) and [portable Kotlin](kotlin/src/main/kotlin/Market.kt) examples load the market scene and exercise validation and decision callbacks. Both check that the server and editor classes are absent. The [Minestom consumer](consumer/src/main/java/Consumer.java) verifies playback separately. Local builds require access to public Gradle and Maven dependencies on a cold cache. They require no Grounds service or package credentials.

The release verification job runs all four consumers with `-Preleased=true` and the released version. For local checks use Gradle properties `github.user` and `github.token`, or supply `GITHUB_ACTOR` and a `GITHUB_TOKEN` with package read access to `groundsgg/library-cinematic`.

### Optional Grounds model example

The default build includes the portable NPC adapter and its tests. To test the [Grounds bridge](grounds-npc) as well, run `./gradlew -PwithNpc :examples:grounds-npc:build`. Resolving `gg.grounds:npc-core:2.1.0` requires package read access to `groundsgg/library-npc`. Use the same environment variables or the Gradle user properties `github.user` and `github.token`. Keep credentials outside the checkout.
