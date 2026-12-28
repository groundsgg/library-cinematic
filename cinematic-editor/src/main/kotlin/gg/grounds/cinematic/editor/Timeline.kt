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

data class Cue(
    val caption: String = "",
    val sound: CueSound = CueSound.NONE,
    val grade: Grade = Grade.KEEP,
    val transition: Transition = Transition.NONE,
) {
    init {
        require(caption.length <= 64 && caption.none { it.isISOControl() })
    }
}

/** Per-playback cursor. Never skip events if one server tick spans several points. */
class Timeline(private val draft: CameraDraft) {
    private val flight = requireNotNull(draft.flight)
    private var next = 0

    fun advance(seconds: Double, emit: (Int, Cue) -> Unit) {
        require(seconds.isFinite() && seconds >= 0.0)
        while (next < draft.nodes.size && flight.arrivals[next] <= seconds) {
            val index = next++
            emit(index, draft.nodes[index].cue)
        }
    }
}
