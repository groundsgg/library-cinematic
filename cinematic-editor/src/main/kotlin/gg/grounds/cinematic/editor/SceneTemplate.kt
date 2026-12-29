package gg.grounds.cinematic.editor

import gg.grounds.cinematic.core.Pose
import gg.grounds.cinematic.core.Vec3
import java.util.function.Function
import java.util.function.Predicate
import kotlin.math.*

/**
 * A named required input. Use immutable values and a pure validator for domain constraints.
 *
 * @property name Binding key, unique within a template.
 */
public class SceneSlot<T : Any>
@JvmOverloads
constructor(
    public val name: String,
    private val type: Class<T>,
    private val accepts: Predicate<T> = Predicate { true },
) {
    init {
        require(assetId.matches(name))
    }

    @JvmSynthetic
    internal fun read(value: Any?): T {
        require(value != null) { "Missing scene input $name" }
        require(type.kotlin.isInstance(value)) { "Wrong type for scene input $name" }
        @Suppress("UNCHECKED_CAST") val typed = value as T
        require(accepts.test(typed)) { "Invalid scene input $name" }
        return typed
    }
}

/** Inputs validated against the declared slots before building any tracks. */
public class SceneValues internal constructor(slots: List<SceneSlot<*>>, inputs: Map<String, Any>) {
    private val values = slots.associateWith { it.read(inputs[it.name]) }

    init {
        require(inputs.size == slots.size) { "Unexpected scene input" }
    }

    /** Read a required input using its original declaration. */
    @Suppress("UNCHECKED_CAST")
    public operator fun <T : Any> get(slot: SceneSlot<T>): T = values.getValue(slot) as T
}

/**
 * Replacement for a role's host lookup key. Ownership must match the source template.
 *
 * @property source Required ownership policy. World actors still require authorization at binding.
 * @property reference Asset or host character reference.
 */
public data class SceneActor(val source: ActorSource, val reference: String)

/**
 * One immutable instance in destination coordinates. Use a zero playback anchor for world
 * positions. Create independent playback, dialogue and audio cursors per viewer.
 *
 * @property plan Transformed camera and stage.
 */
public class SceneInstance
internal constructor(
    public val plan: CompiledCinematic,
    lines: List<DialogueLine>,
    clips: List<AudioClip>,
) {
    /** Localized references and answer IDs. */
    public val dialogue: List<DialogueLine> = java.util.List.copyOf(lines)
    /** Fixed sources are already placed. Actor sources follow the transformed stage. */
    public val audio: List<AudioClip> = java.util.List.copyOf(clips)

    init {
        require(audio.all { it.position == null || coordinate(it.position) }) {
            "Invalid audio placement"
        }
        val ids = plan.stage.actors.map { it.id }.toSet()
        validateDialogue(plan.duration, dialogue, ids)
        require(audio.all { it.actor == null || it.actor in ids }) { "Unknown audio role" }
    }
}

/**
 * Reuse a compiled sequence without retiming its camera or mutating the authored tracks. [origin]
 * is the authored pivot. [roles] lists required substitutions by local role ID. Remaining actors
 * retain their authored references. Use [slots] for locations, [LineText] references and other
 * parameters. Track factories receive checked inputs and must return template-space data. They run
 * before any viewer or renderer is acquired.
 */
public class SceneTemplate
@JvmOverloads
constructor(
    private val source: CompiledCinematic,
    private val origin: Vec3,
    roles: Set<String> = emptySet(),
    slots: List<SceneSlot<*>> = emptyList(),
    private val dialogue: Function<SceneValues, List<DialogueLine>> = Function { emptyList() },
    private val audio: Function<SceneValues, List<AudioClip>> = Function { emptyList() },
) {
    private val required = roles.toSet()
    private val declarations = slots.toList()

    init {
        require(declarations.distinctBy { it.name }.size == declarations.size)
        require(source.stage.actors.map { it.id }.containsAll(required))
    }

    /**
     * Rotate around the vertical axis using Minecraft yaw, then move the pivot to [destination].
     */
    @JvmOverloads
    public fun instantiate(
        destination: Vec3,
        yaw: Double = 0.0,
        actors: Map<String, SceneActor> = emptyMap(),
        inputs: Map<String, Any> = emptyMap(),
    ): SceneInstance {
        require(actors.keys == required) { "Expected actor bindings $required" }
        val values = SceneValues(declarations, inputs)
        val placement = ScenePlacement(origin, destination, yaw)
        val stage = source.stage
        val cast =
            stage.actors.map { role ->
                val binding = actors[role.id]
                require(binding == null || role.source == binding.source) {
                    "Incompatible source for ${role.id}"
                }
                Actor(
                    role.id,
                    binding?.reference ?: role.reference,
                    role.points.map { key ->
                        key.copy(
                            position = placement.point(key.position),
                            yaw = key.yaw % 360 + placement.yaw,
                        )
                    },
                    role.source,
                    role.clips,
                    role.gaze.map(placement::focus),
                )
            }
        val plan = source.placed(Stage(cast, stage.focus.map(placement::focus)), placement)
        return SceneInstance(
            plan,
            dialogue.apply(values),
            audio.apply(values).map { clip ->
                clip.copy(position = clip.position?.let(placement::point))
            },
        )
    }
}

internal class ScenePlacement(
    private val origin: Vec3,
    private val destination: Vec3,
    angle: Double,
) {
    val yaw = angle % 360
    private val c = cos(Math.toRadians(yaw))
    private val s = sin(Math.toRadians(yaw))

    init {
        require(yaw.isFinite())
    }

    private fun rotate(v: Vec3) = Vec3(c * v.x - s * v.z, v.y, s * v.x + c * v.z)

    fun point(v: Vec3): Vec3 {
        val d = rotate(Vec3(v.x - origin.x, v.y - origin.y, v.z - origin.z))
        return Vec3(destination.x + d.x, destination.y + d.y, destination.z + d.z)
    }

    fun focus(key: FocusKey) =
        key.copy(offset = if (key.target == "fixed") point(key.offset) else rotate(key.offset))

    fun then(next: ScenePlacement) = ScenePlacement(origin, next.point(destination), yaw + next.yaw)

    fun pose(raw: Pose) = Pose(point(raw.position), point(raw.lookAt))
}
