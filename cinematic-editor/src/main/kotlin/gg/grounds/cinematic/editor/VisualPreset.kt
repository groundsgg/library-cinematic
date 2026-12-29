package gg.grounds.cinematic.editor

import gg.grounds.cinematic.core.EffectKey
import gg.grounds.cinematic.core.Pose
import java.util.Collections

/** Renderer responsibilities. Providers own only the state they change. */
enum class VisualChannel {
    /** Transform the sampled camera pose. */
    CAMERA,
    /** Viewer-local overlay or filter. */
    SCREEN,
    /** Viewer-local world overrides. */
    ENVIRONMENT,
    /** Emit particles for this viewer. */
    PARTICLE,
    /** Effect requiring a confirmed resource pack. */
    PACK,
}

/**
 * A renderer capability. Use a distinct ID for each shader or filter.
 *
 * @property channel Type of output.
 * @property id Namespaced provider ID.
 */
data class VisualEffect(val channel: VisualChannel, val id: String) {
    init {
        require(id.matches(Regex("[a-z0-9._-]+:[a-z0-9._/-]+")))
    }
}

/**
 * A normalized intensity envelope with an ordered list of alternatives. The first available
 * provider wins. No match disables this layer and records it in [VisualSession.skipped].
 *
 * @property effect Preferred provider.
 */
class VisualLayer(
    val effect: VisualEffect,
    keys: List<EffectKey>,
    fallbacks: List<VisualEffect> = emptyList(),
) {
    internal val choices = listOf(effect) + fallbacks
    private val samples = keys.toList()

    init {
        require(choices.distinct().size == choices.size)
        require(
            samples.isNotEmpty() && samples.zipWithNext().all { (a, b) -> a.seconds < b.seconds }
        )
    }

    /** Linear interpolation. Zero before the first key. Hold the final value until teardown. */
    fun intensity(seconds: Double): Double {
        require(seconds.isFinite() && seconds >= 0)
        val index = samples.binarySearchBy(seconds) { it.seconds }
        if (index >= 0) return samples[index].intensity
        val next = index.inv()
        if (next == 0) return 0.0
        val a = samples[next - 1]
        val b = samples.getOrNull(next) ?: return a.intensity
        return a.intensity +
            (b.intensity - a.intensity) * ((seconds - a.seconds) / (b.seconds - a.seconds))
    }
}

/** Per-viewer provider lease. Save the previous state on acquisition and restore it on close. */
interface VisualLease : AutoCloseable {
    /** Apply an absolute frame. Return the incoming pose unchanged for non-camera output. */
    fun render(seconds: Double, intensity: Double, pose: Pose): Pose
}

/** Viewer-specific capability registry. Register only supported filters and shaders. */
class VisualRegistry(private val packed: Boolean) {
    private val factories = mutableMapOf<VisualEffect, () -> VisualLease>()

    /** Register once. Factories must roll back partial acquisition if they throw. */
    fun register(effect: VisualEffect, open: () -> VisualLease): VisualRegistry {
        require(effect !in factories)
        factories[effect] = open
        return this
    }

    /** Whether this viewer can use the provider, including resource-pack readiness. */
    fun supports(effect: VisualEffect) =
        effect in factories && (packed || effect.channel != VisualChannel.PACK)

    internal fun acquire(effect: VisualEffect) = factories.getValue(effect).invoke()
}

/** Reusable ordered composition. Camera transforms see the preceding layers' output. */
class VisualPreset(vararg layers: VisualLayer) {
    private val layers = layers.toList()

    init {
        require(this.layers.distinctBy { it.effect }.size == this.layers.size)
    }

    /** Append another preset without changing either source. */
    operator fun plus(other: VisualPreset) = VisualPreset(*(layers + other.layers).toTypedArray())

    /** Resolve before acquiring any state. A provider may only own one active layer per session. */
    fun open(registry: VisualRegistry): VisualSession {
        val resolved = layers.map { layer ->
            layer to layer.choices.firstOrNull(registry::supports)
        }
        val active = resolved.mapNotNull { it.second }
        require(active.distinct().size == active.size) { "Conflicting visual providers" }
        return VisualSession(resolved, registry)
    }
}

/** A single scene or editor preview. Rendering or acquisition failure releases all prior leases. */
class VisualSession
internal constructor(resolved: List<Pair<VisualLayer, VisualEffect?>>, registry: VisualRegistry) :
    AutoCloseable {
    private val leases = mutableListOf<Pair<VisualLayer, VisualLease>>()
    private var closed = false
    /** Selected capabilities by preferred ID, including any substitutions. */
    val selected: Map<VisualEffect, VisualEffect> =
        Collections.unmodifiableMap(
            resolved.mapNotNull { (layer, key) -> key?.let { layer.effect to it } }.toMap()
        )
    /** Unavailable effects with no usable fallback. */
    val skipped: List<VisualEffect> =
        Collections.unmodifiableList(resolved.filter { it.second == null }.map { it.first.effect })

    init {
        guarded {
            for ((layer, key) in resolved) if (key != null)
                leases.add(layer to registry.acquire(key))
        }
    }

    /** Sample the preset at camera time. Supports backward seeks and repeated previews. */
    fun render(seconds: Double, pose: Pose): Pose = guarded {
        require(seconds.isFinite() && seconds >= 0)
        leases.fold(pose) { current, (layer, lease) ->
            lease.render(seconds, layer.intensity(seconds), current)
        }
    }

    /** Render the current editor frame without advancing its clock. */
    fun preview(clock: PreviewClock, pose: Pose) = render(clock.seconds, pose)

    private inline fun <T> guarded(block: () -> T): T {
        check(!closed)
        try {
            return block()
        } catch (e: Exception) {
            try {
                close()
            } catch (c: Exception) {
                if (c !== e) e.addSuppressed(c)
            }
            throw e
        }
    }

    /** Restore in reverse acquisition order. Attempt all releases even after a failure. */
    override fun close() {
        if (closed) return
        closed = true
        var failure: Exception? = null
        for ((_, lease) in leases.asReversed()) try {
            lease.close()
        } catch (e: Exception) {
            if (failure == null) failure = e else if (failure !== e) failure.addSuppressed(e)
        }
        leases.clear()
        failure?.let { throw it }
    }
}
