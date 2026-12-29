package gg.grounds.cinematic.editor

import gg.grounds.cinematic.core.*
import kotlin.math.*

/** A viewer-specific copy or an authorized, exclusive lease of a world actor. */
public interface ActorBinding : AutoCloseable {
    /** Supported clip IDs and positive durations in seconds. */
    public val clips: Map<String, Double>

    /**
     * Resolve a model-specific anchor in scene space for this pose, or return null for standard
     * anchors.
     */
    public fun anchor(name: String, root: RootPose): Vec3? = null

    /** Return true for a speaking interval on the host's dialogue track. */
    public fun speaking(seconds: Double): Boolean = false

    /** Apply an absolute pose without advancing a second clock or firing sound cues. */
    public fun render(root: RootPose, clip: ClipPose, head: Pose)

    /** Remove the copy or restore the shared character and release ownership. */
    override fun close()
}

/**
 * Optional adapter for a single viewer. Resolve assets and authorize world actors before publishing
 * anything.
 */
public fun interface ActorProvider {
    /** Prepare a hidden binding. Throw if a source is missing, denied or already controlled. */
    public fun prepare(actor: Actor): ActorBinding
}

/**
 * Owns one viewer's bindings. Construct on the host thread, before taking the camera. Every
 * accepted binding is closed on partial failure or normal termination.
 *
 * @property stage Immutable definition used for both anchors and rendering.
 * @param provider Host-specific renderer and access policy.
 * @param player Optional scene-space lookup for a live player.
 */
public class ActorSession
@JvmOverloads
constructor(
    stage: Stage,
    private val provider: ActorProvider,
    private val player: AnchorLookup? = null,
) : AnchorLookup, AutoCloseable {
    private val bindings = linkedMapOf<String, ActorBinding>()
    private var closed = false

    public var stage: Stage = stage
        private set

    init {
        transition(stage, emptySet())
    }

    /**
     * Keep compatible roles, release all others before preparing replacements. Failure closes the
     * session.
     */
    public fun transition(next: Stage, keep: Set<String>) {
        check(!closed)
        stage.validateRoles(next, keep)
        try {
            for (id in bindings.keys.toList().asReversed()) if (id !in keep)
                bindings.remove(id)?.close()
            stage = next
            for (actor in next.actors) {
                if (actor.id in keep) continue
                val binding = provider.prepare(actor)
                bindings[actor.id] = binding
                require(binding.clips.values.all { it.isFinite() && it > 0 })
            }
        } catch (e: Exception) {
            try {
                close()
            } catch (c: Exception) {
                if (c !== e) e.addSuppressed(c)
            }
            throw e
        }
    }

    /** Resolve model anchors without depending on the order in which the host moves entities. */
    override fun find(target: String, anchor: String, seconds: Double): Vec3? {
        check(!closed)
        if (target == "player") return player?.find(target, anchor, seconds)
        val actor = stage.actors.firstOrNull { it.id == target } ?: return null
        return bindings.getValue(target).anchor(anchor, actor.root(seconds))
    }

    /**
     * Sample every role, including gaze toward the camera. All positions are relative to the same
     * origin.
     */
    @JvmOverloads
    public fun render(seconds: Double, camera: Vec3, speaker: String? = null) {
        check(!closed)
        val lookup = AnchorLookup { target, name, time ->
            if (target == "camera") camera else find(target, name, time)
        }
        for (actor in stage.actors) {
            val binding = bindings.getValue(actor.id)
            val root = actor.root(seconds)
            val eye =
                binding.anchor("head", root)
                    ?: Vec3(root.position.x, root.position.y + 1.62, root.position.z)
            val yaw = Math.toRadians(root.yaw)
            val base = Pose(eye, Vec3(eye.x - sin(yaw), eye.y, eye.z + cos(yaw)))
            binding.render(
                root,
                actor.animation(
                    seconds,
                    binding.clips,
                    actor.id == speaker || binding.speaking(seconds),
                ),
                stage.look(actor.id, seconds, base, lookup),
            )
        }
    }

    /** Close every binding in reverse order, even when one renderer fails. */
    override fun close() {
        if (closed) return
        closed = true
        var failure: Exception? = null
        for (binding in bindings.values.toList().asReversed()) try {
            binding.close()
        } catch (e: Exception) {
            if (failure == null) failure = e else if (e !== failure) failure.addSuppressed(e)
        }
        bindings.clear()
        failure?.let { throw it }
    }
}
