package gg.grounds.cinematic.editor

/** Per-viewer output. The host releases its own sounds, captions and effects on close. */
interface CueOutput {
    fun caption(text: String)

    fun sound(key: String)

    fun effects(names: List<String>)
}

/** Advance before checking finished so cues at the last point get their full display time. */
class CueTrack(
    private val plan: CompiledCinematic,
    private val output: CueOutput,
    private val packed: Boolean = false,
    private val filter: String? = null,
) {
    private var timeline = plan.timeline()
    private var grade = filter
    private var fade: Ramp? = null
    private var bars: Ramp? = null
    private var end = plan.duration + 0.1
    private var snapUntil = -1.0
    private var lastEffects = emptyList<String>()
    private var latestCaption = ""
    private var captionEnd = 0.0

    // Normal playback uses the smooth client shader. Interrupted ramps use the
    // pack's static levels until the next trigger so the client clock can stop.
    private class Ramp(val transition: Transition, val start: Double, val frozen: Boolean) {
        fun effect(time: Double): String? {
            val elapsed = time - start
            if (!frozen && elapsed < 0.8) return transition.name.lowercase()
            val u = (elapsed / 0.65).coerceIn(0.0, 1.0)
            val t = u * u * (3 - 2 * u)
            val increasing = transition == Transition.BARS_IN || transition == Transition.FADE_OUT
            val level = Math.round(20 * (if (increasing) t else 1 - t))
            if (level == 0L) return null
            val prefix =
                if (transition == Transition.BARS_IN || transition == Transition.BARS_OUT)
                    "letterbox"
                else "fade"
            return "${prefix}_$level"
        }
    }

    fun captionAt(time: Double): String = if (time < captionEnd) latestCaption else ""

    fun finished(time: Double) = time >= end

    /** Freeze current ramps without changing the event cursor or the lifetime of late cues. */
    fun freeze(time: Double) {
        require(time.isFinite() && time >= 0.0)
        fade = fade?.let { Ramp(it.transition, it.start, true) }
        bars = bars?.let { Ramp(it.transition, it.start, true) }
        render(time)
    }

    /** Rebuild visual state without replaying sounds or intermediate captions. */
    fun seek(time: Double) {
        require(time.isFinite() && time >= 0.0)
        timeline = plan.timeline()
        grade = filter
        fade = null
        bars = null
        end = plan.duration + 0.1
        snapUntil = time + 0.08
        latestCaption = ""
        captionEnd = 0.0
        consume(time, true)
        output.caption(captionAt(time))
    }

    fun advance(time: Double): Boolean {
        consume(time, false)
        return time < snapUntil
    }

    private fun consume(time: Double, seeking: Boolean) {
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
            when (cue.transition) {
                Transition.NONE -> Unit
                Transition.FADE_IN,
                Transition.FADE_OUT -> fade = Ramp(cue.transition, at, seeking)
                Transition.BARS_IN,
                Transition.BARS_OUT -> bars = Ramp(cue.transition, at, seeking)
            }
            if (cue.transition != Transition.NONE) end = maxOf(end, at + 0.85)
        }
        render(time)
    }

    private fun render(time: Double) {
        if (packed) {
            val names = listOfNotNull(grade, bars?.effect(time), fade?.effect(time))
            if (names != lastEffects) {
                output.effects(names)
                lastEffects = names
            }
        }
    }
}
