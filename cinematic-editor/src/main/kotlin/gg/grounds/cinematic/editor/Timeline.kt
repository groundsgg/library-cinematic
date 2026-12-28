package gg.grounds.cinematic.editor

/** Changes take effect on arrival, before the point's hold. */
enum class Grade {
    KEEP,
    CLEAR,
    WARM,
    NOIR,
    VIGNETTE,
    BLOOM,
}

enum class Transition {
    NONE,
    FADE_IN,
    FADE_OUT,
    BARS_IN,
    BARS_OUT,
}

enum class CueSound {
    NONE,
    CLICK,
    WIND,
    PORTAL,
    SPLASH,
}

/** Null retains the previous layer. Zero explicitly removes it. */
data class CueEffects
@JvmOverloads
constructor(
    val durationMs: Int = 650,
    val strength: Int = 100,
    val vignette: Int? = null,
    val bloom: Int? = null,
) {
    companion object {
        val durations = listOf(250, 650, 1000, 1500, 2000, 3000)
        val strengths = listOf(25, 50, 75, 100)
    }

    init {
        require(durationMs in durations && strength in strengths)
        for (value in listOfNotNull(vignette, bloom)) require(value in 0..100 && value % 5 == 0)
    }
}

data class Cue
@JvmOverloads
constructor(
    val caption: String = "",
    val sound: CueSound = CueSound.NONE,
    val grade: Grade = Grade.KEEP,
    val transition: Transition = Transition.NONE,
    val effects: CueEffects = CueEffects(),
) {
    init {
        require(caption.length <= 64 && caption.none { it.isISOControl() })
    }
}

/** Per-playback cursor. Never skip events if one server tick spans several points. */
class Timeline internal constructor(private val plan: CompiledCinematic) {
    constructor(draft: CameraDraft) : this(draft.compile())

    private var next = 0

    fun advance(seconds: Double, emit: (Int, Cue) -> Unit) =
        advanceTo(seconds) { emit(it.point, it.cue) }

    fun advanceTo(seconds: Double, emit: (Arrival) -> Unit) {
        require(seconds.isFinite() && seconds >= 0.0)
        while (next < plan.arrivals.size && plan.arrivals[next].seconds <= seconds) emit(
            plan.arrivals[next++]
        )
    }
}
