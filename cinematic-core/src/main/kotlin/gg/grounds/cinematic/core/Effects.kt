package gg.grounds.cinematic.core

/** Independent post-processing channels, composited in declaration order. */
public enum class Effect {
    BLOOM,
    VIGNETTE,
    LETTERBOX,
    FADE,
}

/**
 * A sample on a single effect channel.
 *
 * @property seconds Finite nonnegative time from playback start.
 * @property intensity Normalized strength from zero to one inclusive.
 */
public data class EffectKey(public val seconds: Double, public val intensity: Double) {
    init {
        require(seconds.isFinite() && seconds >= 0) { "Invalid effect time" }
        require(intensity in 0.0..1.0) { "Effect intensity must be in [0, 1]" }
    }
}

/**
 * One channel on the camera clock.
 *
 * @property effect Channel controlled by this track.
 * @param keys Nonempty samples with strictly increasing times.
 * @property easing Interpolation between successive samples.
 */
public class EffectTrack
@JvmOverloads
constructor(
    public val effect: Effect,
    keys: List<EffectKey>,
    public val easing: Easing = Easing.SMOOTHSTEP,
) {
    /** Immutable samples in time order. */
    public val keys: List<EffectKey> = java.util.Collections.unmodifiableList(keys.toList())

    init {
        require(
            this.keys.isNotEmpty() &&
                this.keys.zipWithNext().all { (a, b) -> a.seconds < b.seconds }
        ) {
            "Expected strictly ordered effect keys"
        }
    }

    /** Returns zero before the first key and holds the last intensity after the final key. */
    public fun sample(seconds: Double): Double {
        require(seconds.isFinite())
        val index = keys.binarySearchBy(seconds) { it.seconds }
        if (index >= 0) return keys[index].intensity
        val next = index.inv()
        if (next == 0) return 0.0
        val a = keys[next - 1]
        if (next == keys.size) return a.intensity
        val b = keys[next]
        val u = (seconds - a.seconds) / (b.seconds - a.seconds)
        val t = easing.progress(u)
        return (a.intensity + (b.intensity - a.intensity) * t).coerceIn(0.0, 1.0)
    }
}

/**
 * Immutable set of independent channels.
 *
 * @throws IllegalArgumentException if two tracks control the same effect.
 */
public class EffectTimeline(vararg tracks: EffectTrack) {
    private val channels = tracks.associateBy { it.effect }

    init {
        require(channels.size == tracks.size) { "Duplicate effect track" }
    }

    /** Returns the channel definition or null when the effect is absent. */
    public fun track(effect: Effect): EffectTrack? = channels[effect]

    /** Returns the normalized intensity at [seconds], or zero for an absent channel. */
    public fun sample(effect: Effect, seconds: Double): Double =
        channels[effect]?.sample(seconds) ?: 0.0
}
