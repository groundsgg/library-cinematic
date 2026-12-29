package gg.grounds.cinematic.asset

import gg.grounds.cinematic.dialogue.DialogueMode
import gg.grounds.cinematic.dialogue.validateDialogue
import gg.grounds.cinematic.scene.*
import gg.grounds.cinematic.story.*
import gg.grounds.cinematic.validation.*
import java.util.Collections

/**
 * A portable scene and its local story graph. Construction resolves every chapter and checks
 * timings before the host acquires any viewers, renderers or actors.
 *
 * @property id Entry chapter and asset identifier. Scene and path IDs use 1–48 lowercase ASCII
 *   letters, digits, underscores or hyphens.
 * @param entry First chapter, addressed by [id].
 * @param chapters Additional chapters sharing this document's path library.
 * @param maxTransitions Maximum number of joins per playback, including cycles.
 * @throws IllegalArgumentException for invalid references, choices or timing.
 */
public class SceneDocument
@JvmOverloads
constructor(
    public val id: String,
    paths: Map<String, CameraPath>,
    entry: StoryChapter,
    chapters: Map<String, StoryChapter> = emptyMap(),
    maxTransitions: Int = 64,
) {
    /** Construct a standalone camera and stage sequence. */
    public constructor(
        id: String,
        paths: Map<String, CameraPath>,
        sequence: Cinematic,
    ) : this(id, paths, StoryChapter(sequence))

    /** Snapshot of up to 128 local paths, ordered by ID for reproducible exports. */
    public val paths: Map<String, CameraPath> = Collections.unmodifiableMap(paths.toSortedMap())

    /** All authored chapters, including the entry. */
    public val chapters: Map<String, StoryChapter> =
        Collections.unmodifiableMap(mapOf(id to entry) + chapters.toSortedMap())

    /** Validated plans and links for every chapter. */
    public val graph: StoryGraph

    /** Authored entry shots and stage. */
    public val sequence: Cinematic = entry.sequence

    /** Entry plan. Pass this exact instance to the playback controller. */
    public val plan: CompiledCinematic
        get() = graph.scenes.getValue(id).plan

    init {
        if (!assetId.matches(id)) failScene(SceneError.INVALID_ID, "$.id")
        if (id in chapters) failScene(SceneError.DUPLICATE_ID, "$.chapters.$id")
        if (chapters.size > 127) failScene(SceneError.MALFORMED, "$.chapters")
        if (maxTransitions !in 1..256) failScene(SceneError.MALFORMED, "$.maxTransitions")
        require(this.paths.size in 1..128 && this.paths.keys.all(assetId::matches)) {
            "Invalid scene paths"
        }
        val scenes =
            this.chapters.mapValues { (name, chapter) ->
                if (!assetId.matches(name)) failScene(SceneError.INVALID_ID, "$.chapters.$name")
                atChapter(name, id) { compile(chapter) }
            }
        graph = StoryGraph(id, scenes, maxTransitions)
    }

    private fun compile(chapter: StoryChapter): StoryScene {
        chapter.sequence.shots.forEachIndexed { index, shot ->
            if (shot.path !in paths) failScene(SceneError.UNKNOWN_REFERENCE, "$.shots[$index].path")
        }
        val compiled = chapter.sequence.compile(paths::getValue)
        val lines = chapter.dialogue
        validateDialogue(compiled.duration, lines, compiled.stage.actors.map { it.id }.toSet())
        lines.forEachIndexed { i, line ->
            if (line.mode == DialogueMode.INTERACTIVE && i != lines.lastIndex)
                failScene(SceneError.MALFORMED, "$.dialogue[$i].mode")
            if (
                line.mode != DialogueMode.INTERACTIVE &&
                    line.seconds + line.duration > compiled.duration + 1e-8
            )
                failScene(SceneError.INVALID_TIME, "$.dialogue[$i].duration")
        }
        val answers = lines.lastOrNull()?.choices.orEmpty().map { it.id }.toSet()
        if (answers != chapter.branches.keys)
            failScene(SceneError.UNKNOWN_REFERENCE, "$.decision.branches")
        if (chapter.branches.isEmpty() && chapter.rule != DecisionRule.INDIVIDUAL)
            failScene(SceneError.MALFORMED, "$.decision.rule")
        return sceneField("$.decision") {
            StoryScene(
                compiled,
                chapter.automatic,
                chapter.branches,
                chapter.rule,
                chapter.fallbacks,
            )
        }
    }

    /** Encode only authored scene data as a version 1 document. */
    public fun toJson(): String = DocumentJson.write(this)

    /** Portable scene decoding. */
    public companion object {
        /**
         * Parse a scene in memory without reading or rewriting any referenced files.
         *
         * @throws IllegalArgumentException for malformed data or an unsupported document version.
         */
        @JvmStatic public fun fromJson(json: String): SceneDocument = DocumentJson.read(json)
    }
}

/** Prefix diagnostics from shared sequence and dialogue codecs with their chapter location. */
@JvmSynthetic
internal inline fun <T> atChapter(name: String, entry: String, read: () -> T): T {
    try {
        return sceneField("$", read)
    } catch (error: SceneFault) {
        if (name == entry) throw error
        failScene(error.problem.code, "$.chapters.$name" + error.problem.path.removePrefix("$"))
    }
}
