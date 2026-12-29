package gg.grounds.cinematic.minestom.media

import gg.grounds.cinematic.core.*

/** Generates pack-time GLSL functions for the client clock in the example pack. */
public object TimelineShader {
    /**
     * Return GLSL for all passes, using seconds as input. Rejects keys at or beyond 600 seconds and
     * times indistinguishable as floats.
     */
    @JvmStatic
    public fun generate(timeline: EffectTimeline): String = buildString {
        for (effect in Effect.entries) {
            val track = timeline.track(effect)
            appendLine("float cinematic_${effect.name.lowercase()}(float t) {")
            if (track == null) {
                appendLine("    return 0.0;")
            } else {
                val keys = track.keys
                require(keys.last().seconds < 600.0) {
                    "Clip exceeds the half-period of the client clock"
                }
                // Clamp a small negative delta from timer rounding at the first frame.
                if (keys.first().seconds > 0)
                    appendLine("    if (t < ${keys.first().seconds}) return 0.0;")
                appendLine("    float value = ${keys.first().intensity};")
                for ((a, b) in keys.zipWithNext()) {
                    require(a.seconds.toFloat() < b.seconds.toFloat()) {
                        "Key times coincide at shader precision"
                    }
                    if (a.intensity == b.intensity) continue
                    val weight =
                        when (track.easing) {
                            Easing.SMOOTHSTEP -> "smoothstep(${a.seconds}, ${b.seconds}, t)"
                            Easing.CONSTANT ->
                                "clamp((t - ${a.seconds}) / ${b.seconds-a.seconds}, 0.0, 1.0)"
                        }
                    appendLine("    value = mix(value, ${b.intensity}, $weight);")
                }
                appendLine("    return value;")
            }
            appendLine("}")
        }
    }
}
