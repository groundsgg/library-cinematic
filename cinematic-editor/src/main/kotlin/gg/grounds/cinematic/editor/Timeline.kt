package gg.grounds.cinematic.editor

import java.util.function.BiConsumer
import java.util.function.Consumer

/** Changes take effect on arrival, before the point's hold. */
public enum class Grade {
    KEEP,
    CLEAR,
    WARM,
    NOIR,
    VIGNETTE,
    BLOOM,
}

/** A fade to or from black, or a letterbox animation. NONE leaves ongoing transitions alone. */
public enum class Transition {
    NONE,
    FADE_IN,
    FADE_OUT,
    BARS_IN,
    BARS_OUT,
}

/** Named sound presets. NONE emits no sound. */
public enum class CueSound {
    NONE,
    CLICK,
    WIND,
    PORTAL,
    SPLASH,
}

/**
 * Transition parameters and independent layer updates. Null retains a layer, zero clears it.
 *
 * @property durationMs Animation length in milliseconds from [durations].
 * @property strength Peak opacity in percent from [strengths].
 * @property vignette Edge shading in increments of five percent from 0 to 100.
 * @property bloom Glow in increments of five percent from 0 to 100.
 */
public data class CueEffects
@JvmOverloads
constructor(
    val durationMs: Int = 650,
    val strength: Int = 100,
    val vignette: Int? = null,
    val bloom: Int? = null,
) {
    /** Values supported by the resource pack. */
    public companion object {
        /** Supported lengths in milliseconds. */
        public val durations: List<Int> = listOf(250, 650, 1000, 1500, 2000, 3000)
        /** Supported peak opacities in percent. */
        public val strengths: List<Int> = listOf(25, 50, 75, 100)
    }

    init {
        require(durationMs in durations && strength in strengths)
        for (value in listOfNotNull(vignette, bloom)) require(value in 0..100 && value % 5 == 0)
    }
}

/**
 * Actions attached to a point, triggered before its hold.
 *
 * @property caption Up to 64 UTF-16 code units without control characters. Empty skips the caption.
 * @property sound One-shot audio preset.
 * @property grade Color or overlay preset.
 * @property transition Animated overlay change.
 * @property effects Animation settings and optional persistent layer changes.
 * @property scene Optional viewer environment, shake and plugin marker.
 */
public data class Cue
@JvmOverloads
constructor(
    val caption: String = "",
    val sound: CueSound = CueSound.NONE,
    val grade: Grade = Grade.KEEP,
    val transition: Transition = Transition.NONE,
    val effects: CueEffects = CueEffects(),
    val scene: SceneCue? = null,
) {
    init {
        require(caption.length <= 64 && caption.none { it.isISOControl() })
    }
}

/**
 * Single-threaded cursor. Listeners run synchronously on the advancing thread, once per crossed
 * point. Use a fresh cursor for every playback.
 */
public class Timeline internal constructor(private val plan: CompiledCinematic) {
    public constructor(draft: CameraDraft) : this(draft.compile())

    private var next = 0

    /** Emits each newly reached zero-based point index and cue through [seconds], inclusive. */
    public fun advance(seconds: Double, emit: BiConsumer<Int, Cue>): Unit =
        advanceTo(seconds) { emit.accept(it.point, it.cue) }

    /**
     * Emits complete arrivals through [seconds] in playback order. The cursor never rewinds. Create
     * a fresh timeline to replay.
     */
    public fun advanceTo(seconds: Double, emit: Consumer<Arrival>) {
        require(seconds.isFinite() && seconds >= 0.0)
        while (next < plan.arrivals.size && plan.arrivals[next].seconds <= seconds) emit.accept(
            plan.arrivals[next++]
        )
    }
}
