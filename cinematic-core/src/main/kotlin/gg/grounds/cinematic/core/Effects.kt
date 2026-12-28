package gg.grounds.cinematic.core

public enum class Effect {
    BLOOM,
    VIGNETTE,
    LETTERBOX,
    FADE,
}

public data class EffectKey(public val seconds: Double, public val intensity: Double) {
    init {
        require(seconds.isFinite() && seconds >= 0) { "Invalid effect time" }
        require(intensity in 0.0..1.0) { "Effect intensity must be in [0, 1]" }
    }
}

/** An independent channel on the same clock as the camera. Holds its last value. */
public class EffectTrack
@JvmOverloads
constructor(
    public val effect: Effect,
    keys: List<EffectKey>,
    public val easing: Easing = Easing.SMOOTHSTEP,
) {
    public val keys: List<EffectKey> = java.util.Collections.unmodifiableList(keys.toList())

    init {
        require(
            this.keys.isNotEmpty() &&
                this.keys.zipWithNext().all { (a, b) -> a.seconds < b.seconds }
        ) {
            "Expected strictly ordered effect keys"
        }
    }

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
        val t =
            when (easing) {
                Easing.CONSTANT -> u
                Easing.SMOOTHSTEP -> u * u * (3 - 2 * u)
            }
        return (a.intensity + (b.intensity - a.intensity) * t).coerceIn(0.0, 1.0)
    }
}

public class EffectTimeline(vararg tracks: EffectTrack) {
    private val channels = tracks.associateBy { it.effect }

    init {
        require(channels.size == tracks.size) { "Duplicate effect track" }
    }

    public fun track(effect: Effect): EffectTrack? = channels[effect]

    public fun sample(effect: Effect, seconds: Double): Double =
        channels[effect]?.sample(seconds) ?: 0.0
}
