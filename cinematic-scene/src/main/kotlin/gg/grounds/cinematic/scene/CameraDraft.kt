package gg.grounds.cinematic.scene

import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.core.*

/**
 * Editable point and its arrival event.
 *
 * @property point Eye, target and hold.
 * @property outgoing Motion toward the next point. Ignored at the last node.
 * @property cue Event applied before the hold.
 */
public data class CameraNode
@JvmOverloads
constructor(
    public val point: Point,
    public val outgoing: Leg = Leg(),
    public val cue: Cue = Cue(),
) {
    @get:JvmSynthetic internal val motion = PathPoint(point, outgoing)
}

/**
 * Immutable edit snapshot. Empty and single-node drafts cannot play.
 *
 * @param nodes Up to 128 nodes with distinct adjacent positions.
 * @property stage Shared actor and tracking definitions.
 * @property pan Optional rotation spanning at most the duration of this draft.
 */
public class CameraDraft
@JvmOverloads
constructor(
    nodes: List<CameraNode> = emptyList(),
    public val pan: Pan? = null,
    public val stage: Stage = Stage(),
) {
    /** Ordered nodes detached from the input list. */
    public val nodes: List<CameraNode> = java.util.Collections.unmodifiableList(nodes.toList())
    /** Reusable motion without events, or null until two nodes exist. */
    public val path: CameraPath?
    /** Base motion for geometry previews. Use [compile] to include the pan and events. */
    public val flight: Flight?
        get() = path?.flight

    /**
     * Creates a single shot referencing [pathId]. The caller supplies the path to the resolver.
     *
     * @throws IllegalArgumentException if the draft cannot play or the ID is invalid.
     */
    public fun cinematic(pathId: String): Cinematic {
        requireNotNull(path)
        val cues = nodes.indices.filter { nodes[it].cue != Cue() }.associateWith { nodes[it].cue }
        return Cinematic(listOf(Shot(pathId, cues, pan)), stage)
    }

    /** Resolves the current draft in memory. Requires two or more nodes. */
    public fun compile(): CompiledCinematic = cinematic("draft").compile { requireNotNull(path) }

    init {
        require(nodes.size <= 128) { "Use at most 128 points." }
        require(nodes.zipWithNext().none { (a, b) -> a.point.position == b.point.position }) {
            "Move before adding another point."
        }
        path = if (nodes.size < 2) null else CameraPath(nodes.map { it.motion })
        if (pan != null) {
            require(
                pan.keys.size <= 128 &&
                    pan.keys.last().seconds <= requireNotNull(path).flight.duration
            )
        }
    }

    /** Keep key times proportional when a spatial or timing edit changes the total duration. */
    public fun withNodes(next: List<CameraNode>): CameraDraft {
        val edited = CameraDraft(next, stage = stage)
        if (pan == null || edited.flight == null) return edited
        val before = requireNotNull(flight).duration
        val after = requireNotNull(edited.flight).duration
        val adjusted =
            if (before == after) pan
            else
                Pan(
                    pan.keys.map {
                        it.copy(seconds = it.seconds / before * after)
                    },
                    pan.easing,
                )
        return CameraDraft(next, adjusted, stage)
    }

    /** Writes a draft using the earliest schema that supports every selected feature. */
    public fun toJson(): String = AssetJson.draft(this)

    /** Draft decoding. */
    public companion object {
        /** Reads draft versions 1–6. Invalid JSON or geometry throws [IllegalArgumentException]. */
        @JvmStatic public fun fromJson(json: String): CameraDraft = AssetJson.readDraft(json)
    }
}
