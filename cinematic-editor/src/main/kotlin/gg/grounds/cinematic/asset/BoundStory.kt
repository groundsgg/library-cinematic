package gg.grounds.cinematic.asset

import gg.grounds.cinematic.actor.*
import gg.grounds.cinematic.core.Vec3
import gg.grounds.cinematic.dialogue.*
import gg.grounds.cinematic.story.*
import gg.grounds.cinematic.template.*
import gg.grounds.cinematic.visual.VisualPreset
import java.util.function.BiPredicate

/** Complete playback data for one placement. Each chapter plan is also indexed in [graph]. */
public class BoundStory
internal constructor(
    /** Links and plans for this placement. */
    public val graph: StoryGraph,
    chapters: Map<String, SceneInstance>,
    visuals: Map<String, VisualPreset>,
) {
    /** Placed tracks by chapter ID. */
    public val chapters: Map<String, SceneInstance> = java.util.Map.copyOf(chapters)
    /** Immutable presets shared across placements. Open a new session per viewer. */
    public val visuals: Map<String, VisualPreset> = java.util.Map.copyOf(visuals)
}

internal fun SceneDocument.validateTemplate(definition: TemplateDefinition) {
    for (slot in definition.slots) {
        when (slot.kind) {
            SlotKind.ACTOR ->
                require(
                    graph.scenes.values
                        .flatMap { it.plan.stage.actors }
                        .filter { it.id == slot.target }
                        .map { it.source }
                        .distinct()
                        .size == 1
                )
            SlotKind.TEXT ->
                require(
                    chapters.values.any { part -> part.dialogue.any { it.text?.id == slot.target } }
                )
            SlotKind.POSITION ->
                require(
                    chapters.values.any { part ->
                        part.audio.any { it.asset == slot.target && it.position != null }
                    }
                )
        }
    }
}

internal fun SceneDocument.place(
    destination: Vec3,
    yaw: Double,
    inputs: Map<String, Any>,
    allowWorld: BiPredicate<String, String>,
): BoundStory {
    val definition = requireNotNull(template) { "Scene has no template" }
    require(coordinate(destination))
    require(inputs.keys == definition.slots.map { it.name }.toSet()) {
        "Expected declared scene inputs"
    }
    val actors = mutableMapOf<String, SceneActor>()
    val lines = mutableMapOf<String, LineText>()
    val positions = mutableMapOf<String, Vec3>()
    for (slot in definition.slots) {
        val value = inputs[slot.name]
        when (slot.kind) {
            SlotKind.ACTOR -> {
                require(value is SceneActor)
                actors[slot.target] = value
            }
            SlotKind.TEXT -> {
                require(value is LineText)
                lines[slot.target] = value
            }
            SlotKind.POSITION -> {
                require(value is Vec3 && coordinate(value))
                positions[slot.target] = value
            }
        }
    }
    val placed = chapters.mapValues { (id, part) ->
        val plan = graph.scenes.getValue(id).plan
        val cast = actors.filterKeys { role -> plan.stage.actors.any { it.id == role } }
        SceneTemplate(
                plan,
                definition.origin,
                cast.keys,
                dialogue = {
                    part.dialogue.map { line ->
                        val text = lines[line.text?.id ?: return@map line] ?: return@map line
                        DialogueLine(
                            line.seconds,
                            text,
                            line.mode,
                            line.duration,
                            line.speaker,
                            line.choices,
                        )
                    }
                },
                audio = {
                    part.audio.map { clip ->
                        if (clip.position == null) clip
                        else clip.copy(position = positions[clip.asset] ?: clip.position)
                    }
                },
            )
            .instantiate(destination, yaw, cast)
    }
    val scenes = placed.mapValues { (id, instance) ->
        val part = chapters.getValue(id)
        for (role in instance.plan.stage.actors) if (role.source == ActorSource.WORLD)
            require(allowWorld.test(role.id, role.reference)) {
                "Unauthorized world actor ${role.id}"
            }
        StoryScene(instance.plan, part.automatic, part.branches, part.rule, part.fallbacks)
    }
    return BoundStory(
        StoryGraph(id, scenes, graph.maxTransitions),
        placed,
        chapters.mapValues { it.value.visuals },
    )
}
