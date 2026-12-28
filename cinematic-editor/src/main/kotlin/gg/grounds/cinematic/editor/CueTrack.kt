package gg.grounds.cinematic.editor

/** Per-viewer output. The host releases its own sounds, captions and effects on close. */
interface CueOutput {
    fun caption(text: String)

    fun sound(key: String)

    fun effects(names: List<String>)
}

/** Advance before checking finished so cues at the last point get their full display time. */
class CueTrack(
    plan: CompiledCinematic,
    private val output: CueOutput,
    private val packed: Boolean = false,
    filter: String? = null,
) {
    private val timeline = plan.timeline()
    private var grade = filter
    private var fade: String? = null
    private var bars: String? = null
    private var fadeEnd = Double.POSITIVE_INFINITY
    private var barsEnd = Double.POSITIVE_INFINITY
    private var end = plan.duration + 0.1
    private var snapUntil = -1.0

    fun finished(time: Double) = time >= end

    fun advance(time: Double): Boolean {
        require(time.isFinite() && time >= 0.0)
        var changed = false
        // Release the animated passes after the ramp. Their clocks are relative
        // to the first rendered frame and must restart on the next trigger.
        if (time >= fadeEnd) {
            fade = if (fade == "fade_out") "fade_20" else null
            fadeEnd = Double.POSITIVE_INFINITY
            changed = true
        }
        if (time >= barsEnd) {
            bars = if (bars == "bars_in") "letterbox_20" else null
            barsEnd = Double.POSITIVE_INFINITY
            changed = true
        }
        timeline.advanceTo(time) { arrival ->
            val cue = arrival.cue
            if (arrival.cut) snapUntil = time + 0.08
            if (cue.caption.isNotBlank()) {
                output.caption(cue.caption)
                end = maxOf(end, time + 2.0)
            }
            val key =
                when (cue.sound) {
                    CueSound.NONE -> null
                    CueSound.CLICK -> "ui.button.click"
                    CueSound.WIND -> "entity.breeze.wind_burst"
                    CueSound.PORTAL -> "entity.enderman.teleport"
                    CueSound.SPLASH -> "entity.generic.splash"
                }
            if (key != null) {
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
            val pass = cue.transition.name.lowercase()
            when (cue.transition) {
                Transition.NONE -> Unit
                Transition.FADE_IN,
                Transition.FADE_OUT -> {
                    fade = pass
                    fadeEnd = time + 0.8
                }
                Transition.BARS_IN,
                Transition.BARS_OUT -> {
                    bars = pass
                    barsEnd = time + 0.8
                }
            }
            if (cue.transition != Transition.NONE) end = maxOf(end, time + 0.85)
            changed = true
        }
        if (changed) {
            output.effects(listOfNotNull(grade, bars, fade))
        }
        return time < snapUntil
    }
}
