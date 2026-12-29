# Cinematic packages

Java and Kotlin use the same class names. Start with `gg.grounds.cinematic` and append the package shown below. The package layout does not change Maven coordinates or JSON asset IDs.

| Artifact           | Package           | Examples                                                           |
| ------------------ | ----------------- | ------------------------------------------------------------------ |
| cinematic-core     | core              | Flight, Pose, Vec3                                                 |
| cinematic-editor   | scene             | SceneDocument, CameraDraft, Cinematic, CompiledCinematic, Timeline |
| cinematic-editor   | actor             | Stage, Actor, ActorSession, ActorProvider                          |
| cinematic-editor   | asset             | SceneStore, SceneValidator, SceneCheck, DraftFiles                 |
| cinematic-editor   | validation        | SceneProblem, SceneError                                           |
| cinematic-editor   | editor            | RouteEditor, StudioFiles, SharedStudio                             |
| cinematic-editor   | dialogue          | DialogueLine, DialogueTrack, DialoguePort                          |
| cinematic-editor   | story             | StoryGraph, DecisionRound                                          |
| cinematic-editor   | audio             | AudioTrack, AudioRenderer                                          |
| cinematic-editor   | visual            | VisualPreset, VisualRegistry                                       |
| cinematic-editor   | template          | SceneTemplate, SceneSlot                                           |
| cinematic-minestom | minestom.playback | Playback, CameraView, PlaybackGroup                                |
| cinematic-minestom | minestom.editor   | CameraEditor, RouteOverlay                                         |
| cinematic-minestom | minestom.media    | VanillaAudio, TimelineShader                                       |
| cinematic-npc      | npc               | NpcActors, NpcVisual                                               |

Use `cinematic-editor` to validate and sample [portable scenes](cinematics/scenes/README.md) without a server. It brings in `cinematic-core`. Add the Minestom adapter for viewer playback. The experimental NPC adapter is optional.

The [Java consumer](consumer/src/main/java/Consumer.java) shows how to combine a scene store, playback and decisions. The [Minestom example](minestom/src/main/kotlin/Demo.kt) shows Kotlin imports and editor wiring.
