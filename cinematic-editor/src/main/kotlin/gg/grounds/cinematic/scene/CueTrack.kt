package gg.grounds.cinematic.scene

/** Per-viewer output. The host releases its own sounds, captions and effects on close. */
public interface CueOutput {
    /** Replace the viewer caption. Empty text clears it. */
    public fun caption(text: String)

    /** Play a one-shot Minecraft sound by its unqualified resource key. */
    public fun sound(key: String)

    /**
     * Replace the ordered cinematic passes. An empty list releases the passes owned by this
     * playback.
     */
    public fun effects(names: List<String>)
}

/** Advance before checking finished so cues at the last point get their full display time. */
public class CueTrack
@JvmOverloads
constructor(
    private val plan: CompiledCinematic,
    private val output: CueOutput,
    packed: Boolean = false,
    private val filter: String? = null,
    external: Boolean = false,
) {
    private val packed = packed && !external
    /** Whether the output supports fades between sequences. */
    public val supportsFade: Boolean
        get() = packed

    /** Replace the fade pass during a join. Zero restores the scene passes. */
    public fun bridgeFade(level: Int) {
        require(level in 0..20)
        if (packed)
            output.effects(
                if (level == 0) lastEffects
                else lastEffects.filterNot { it.startsWith("fade_") } + "fade_$level"
            )
    }

    /** Release scene-specific output while retaining the same viewer and pack capabilities. */
    public fun next(target: CompiledCinematic): CueTrack {
        if (latestCaption.isNotEmpty()) output.caption("")
        if (lastEffects.isNotEmpty()) output.effects(emptyList())
        return CueTrack(target, output, packed, filter)
    }

    private var timeline = plan.timeline()
    private var grade = filter
    private var vignette: Int? = null
    private var bloom: Int? = null
    private var fade: Ramp? = null
    private var bars: Ramp? = null
    private var end = plan.duration + 0.1
    private var snapUntil = -1.0
    private var lastEffects = emptyList<String>()
    private var latestCaption = ""
    private var captionEnd = 0.0

    // Normal playback uses the smooth client shader. Interrupted ramps use the
    // pack's static levels until the next trigger so the client clock can stop.
    private data class Ramp(
        val transition: Transition,
        val start: Double,
        val frozen: Boolean,
        val fx: CueEffects,
    ) {
        fun effect(time: Double): String? {
            val elapsed = time - start
            val duration = fx.durationMs / 1000.0
            if (!frozen && elapsed < duration + 0.15) {
                val name = transition.name.lowercase()
                return if (fx.durationMs == 650 && fx.strength == 100) name
                else "${name}_${fx.durationMs}_${fx.strength}"
            }
            val u = (elapsed / duration).coerceIn(0.0, 1.0)
            val t = u * u * (3 - 2 * u)
            val increasing = transition == Transition.BARS_IN || transition == Transition.FADE_OUT
            val level = Math.round(fx.strength / 5.0 * (if (increasing) t else 1 - t))
            if (level == 0L) return null
            val prefix =
                if (transition == Transition.BARS_IN || transition == Transition.BARS_OUT)
                    "letterbox"
                else "fade"
            return "${prefix}_$level"
        }
    }

    /**
     * Returns the last emitted caption while active at [time], or empty text. Seek before querying
     * an earlier frame.
     */
    public fun captionAt(time: Double): String = if (time < captionEnd) latestCaption else ""

    /**
     * True once camera motion and the latest triggered sounds, transitions and captions have
     * finished.
     */
    public fun finished(time: Double): Boolean = time >= end

    /** Freeze current ramps without changing the event cursor or the lifetime of late cues. */
    public fun freeze(time: Double) {
        require(time.isFinite() && time >= 0.0)
        fade = fade?.let { it.copy(frozen = true) }
        bars = bars?.let { it.copy(frozen = true) }
        render(time)
    }

    /** Rebuild visual state without replaying sounds or intermediate captions. */
    public fun seek(time: Double) {
        require(time.isFinite() && time >= 0.0)
        timeline = plan.timeline()
        grade = filter
        vignette = null
        bloom = null
        fade = null
        bars = null
        end = plan.duration + 0.1
        snapUntil = time + 0.08
        latestCaption = ""
        captionEnd = 0.0
        consume(time, true)
        output.caption(captionAt(time))
    }

    /**
     * Advance in elapsed seconds and emit due events in order. Call [seek] before moving backwards.
     *
     * @return Whether the host should disable camera interpolation for this frame.
     */
    public fun advance(time: Double): Boolean = advance(time, false)

    /** Use [manualClock] for new ramps when the viewer clock differs from real time. */
    public fun advance(time: Double, manualClock: Boolean): Boolean {
        consume(time, false, manualClock)
        return time < snapUntil
    }

    private fun consume(time: Double, seeking: Boolean, manualClock: Boolean = false) {
        timeline.advanceTo(time) { arrival ->
            val cue = arrival.cue
            val at = if (seeking) arrival.seconds else time
            if (arrival.cut) snapUntil = at + 0.08
            if (cue.caption.isNotBlank()) {
                latestCaption = cue.caption
                captionEnd = at + 2.0
                if (!seeking) output.caption(cue.caption)
                end = maxOf(end, captionEnd)
            }
            val key =
                when (cue.sound) {
                    CueSound.NONE -> null
                    CueSound.CLICK -> "ui.button.click"
                    CueSound.WIND -> "entity.breeze.wind_burst"
                    CueSound.PORTAL -> "entity.enderman.teleport"
                    CueSound.SPLASH -> "entity.generic.splash"
                }
            if (key != null && !seeking) {
                output.sound(key)
                end = maxOf(end, time + 0.8)
            }
            if (!packed) return@advanceTo
            when (cue.grade) {
                Grade.KEEP -> Unit
                Grade.CLEAR -> grade = null
                Grade.BLOOM -> grade = "bloom_12"
                else -> grade = cue.grade.name.lowercase()
            }
            cue.effects.vignette?.let { vignette = it }
            cue.effects.bloom?.let { bloom = it }
            when (cue.transition) {
                Transition.NONE -> Unit
                Transition.FADE_IN,
                Transition.FADE_OUT ->
                    fade = Ramp(cue.transition, at, seeking || manualClock, cue.effects)
                Transition.BARS_IN,
                Transition.BARS_OUT ->
                    bars = Ramp(cue.transition, at, seeking || manualClock, cue.effects)
            }
            if (cue.transition != Transition.NONE)
                end = maxOf(end, at + cue.effects.durationMs / 1000.0 + 0.2)
        }
        render(time)
    }

    private fun render(time: Double) {
        if (packed) {
            val color =
                when (grade) {
                    "vignette" -> grade.takeIf { vignette == null }
                    "bloom_12" -> grade.takeIf { bloom == null }
                    else -> grade
                }
            val names =
                listOfNotNull(
                    color,
                    bloom?.takeIf { it > 0 }?.let { "bloom_${it/5}" },
                    vignette?.takeIf { it > 0 }?.let { "vignette_${it/5}" },
                    bars?.effect(time),
                    fade?.effect(time),
                )
            if (names != lastEffects) {
                output.effects(names)
                lastEffects = names
            }
        }
    }
}
