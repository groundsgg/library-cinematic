package gg.grounds.cinematic.dialogue

import gg.grounds.cinematic.actor.AnchorLookup
import gg.grounds.cinematic.core.Vec3
import gg.grounds.cinematic.scene.CompiledCinematic
import gg.grounds.cinematic.validation.SceneError
import gg.grounds.cinematic.validation.failScene
import java.util.Locale
import java.util.function.Consumer
import java.util.function.Supplier

/** Where to present a line. Only interactive lines hold the scene clock. */
public enum class DialogueMode {
    SUBTITLE,
    SPATIAL,
    NARRATOR,
    INTERACTIVE,
}

/**
 * A localized string.
 *
 * @property id Stable catalog key.
 * @property fallback Readable source text if the requested translation is unavailable.
 */
public data class LineText(val id: String, val fallback: String) {
    init {
        require(id.matches(Regex("[a-z0-9._:/-]{1,128}")))
        require(
            fallback.isNotBlank() && fallback.length <= 512 && fallback.none { it.isISOControl() }
        )
    }
}

/** Resolve per viewer when a line opens. Missing translations use the authored fallback. */
public fun interface LineCatalog {
    /** Return plain text or null when the language or key is unavailable. */
    public fun resolve(locale: Locale, id: String): String?
}

/**
 * A line on the sequence clock. For interactive lines [duration] is the real-time input timeout.
 *
 * @property seconds Start time in scene seconds.
 * @property text Localized inline text. Absent for catalogue references.
 * @property reference Conversation resolved by the host instead of inline text and choices.
 * @property mode Presentation requested from the host.
 * @property duration Display time in scene seconds or input timeout in real seconds.
 * @property speaker Optional role ID, required for spatial dialogue.
 */
public class DialogueLine
@JvmOverloads
constructor(
    public val seconds: Double,
    public val text: LineText?,
    public val mode: DialogueMode,
    public val duration: Double,
    public val speaker: String? = null,
    choices: List<LineText> = emptyList(),
    public val reference: DialogueReference? = null,
) {
    /** Ordered answers. The stable text ID, never the translated label, is returned. */
    public val choices: List<LineText> = java.util.List.copyOf(choices)

    /** IDs accepted by the timeline regardless of the host's presentation or language. */
    public val outcomes: List<String> =
        reference?.outcomes ?: java.util.List.copyOf(this.choices.map { it.id })

    init {
        require((text == null) == (reference != null))
        require(reference == null || choices.isEmpty())
        require(seconds.isFinite() && seconds >= 0 && duration in 0.05..600.0)
        require(mode != DialogueMode.SPATIAL || speaker != null)
        require(
            if (mode == DialogueMode.INTERACTIVE) outcomes.size in 1..16 else outcomes.isEmpty()
        )
        require(choices.distinctBy { it.id }.size == choices.size)
    }
}

/** Exactly one terminal state for each opened question. */
public enum class ReplyKind {
    ANSWER,
    TIMEOUT,
    CANCELLED,
    DISCONNECTED,
    SKIPPED,
}

/**
 * Terminal question result.
 *
 * @property line Original prompt definition.
 * @property kind How the handoff ended.
 * @property answer Chosen ID for an explicit answer, otherwise null.
 */
@ConsistentCopyVisibility
public data class DialogueResult
internal constructor(val line: DialogueLine, val kind: ReplyKind, val answer: String?)

/** One presentation lease. Close removes this line and restores its input controls. */
public interface DialoguePanel : AutoCloseable {
    /** Refresh a moving speaker's head position in scene coordinates. */
    public fun move(head: Vec3?) {}
}

/**
 * Optional bridge to the host's UI or dialogue engine. Present [DialoguePrompt.text] accessibly.
 */
public fun interface DialoguePort {
    /** Acquire one panel. Roll back any partial acquisition if this method throws. */
    public fun open(prompt: DialoguePrompt): DialoguePanel
}

/** A localized single-use prompt. Submit responses on the playback thread. */
public class DialoguePrompt
internal constructor(
    /** Definition of this prompt. */
    public val line: DialogueLine,
    /** Initial speaker head in scene coordinates, if present. */
    public val head: Vec3?,
    private val locale: Locale,
    private val catalog: LineCatalog,
) {
    private fun local(value: LineText) =
        catalog.resolve(locale, value.id)?.takeUnless { it.isBlank() } ?: value.fallback

    /**
     * Localized inline line. For a reference the host supplies all text through its own renderer.
     */
    public val text: String? = line.text?.let(::local)
    /** Ordered inline labels. Referenced conversations own their choices and return only exits. */
    public val choices: Map<String, String> =
        java.util.Collections.unmodifiableMap(line.choices.associate { it.id to local(it) })
    @get:JvmSynthetic @set:JvmSynthetic internal var reply: DialogueResult? = null

    /** Returns false for stale, duplicate or unknown answers. */
    public fun answer(id: String): Boolean = id in line.outcomes && submit(ReplyKind.ANSWER, id)

    /** Dismiss the question without selecting an answer. */
    public fun cancel(): Boolean = submit(ReplyKind.CANCELLED, null)

    private fun submit(kind: ReplyKind, id: String?): Boolean {
        if (reply != null || line.outcomes.isEmpty()) return false
        reply = DialogueResult(line, kind, id)
        return true
    }
}

/**
 * Per-viewer dialogue cursor. Clamp playback with [limit] before dispatching any frame. Poll
 * [waiting] even while paused. The caller owns the camera throughout the handoff. Serialize input,
 * frames and close on the viewer thread. Each interactive outcome runs on that thread after the
 * panel close attempt, including cancellation. Close standalone tracks on exit. Once attached to
 * playback, the player controller owns cleanup.
 */
public class DialogueTrack(
    /** The exact sequence whose actor IDs and duration were validated. */
    public val plan: CompiledCinematic,
    lines: List<DialogueLine>,
    private val locale: Supplier<Locale>,
    private val catalog: LineCatalog,
    private val port: DialoguePort,
    private val outcome: Consumer<DialogueResult>,
) : AutoCloseable {
    private val lines = lines.toList()
    private val actors = plan.stage.actors.associateBy { it.id }
    private var next = 0
    private var panel: DialoguePanel? = null
    private var prompt: DialoguePrompt? = null
    private var opened = 0L
    private var closed = false

    init {
        validateDialogue(plan.duration, this.lines, actors.keys)
    }

    /** True when control belongs to a question. */
    public val blocked: Boolean
        get() = prompt?.line?.mode == DialogueMode.INTERACTIVE

    /** ID of the actor currently speaking. */
    public val speaker: String?
        get() = prompt?.line?.speaker

    /** Preserve each interactive boundary even across long server ticks. */
    public fun limit(seconds: Double): Double {
        require(seconds.isFinite() && seconds >= 0)
        for (i in next until lines.size) {
            val line = lines[i]
            if (line.seconds > seconds) break
            if (line.mode == DialogueMode.INTERACTIVE) return line.seconds
        }
        return seconds
    }

    /** Open due lines after positioning the camera. Resolve anchors relative to the scene. */
    public fun frame(seconds: Double, now: Long, lookup: AnchorLookup?) {
        check(!closed && !blocked)
        require(limit(seconds) == seconds)
        fun head(id: String?) = id?.let {
            lookup?.find(it, "head", seconds)
                ?: actors.getValue(it).root(seconds).position.let { p ->
                    Vec3(p.x, p.y + 1.62, p.z)
                }
        }
        prompt?.let {
            if (seconds >= it.line.seconds + it.line.duration) release(ReplyKind.CANCELLED)
        }
        while (next < lines.size && lines[next].seconds <= seconds) {
            val line = lines[next++]
            if (line.mode != DialogueMode.INTERACTIVE && seconds >= line.seconds + line.duration)
                continue
            val request = DialoguePrompt(line, head(line.speaker), locale.get(), catalog)
            val lease = port.open(request)
            if (closed) {
                request.cancel()
                lease.close()
                return
            }
            prompt = request
            panel = lease
            opened = now
        }
        panel?.move(head(speaker))
    }

    /** Poll a held question using monotonic wall time. Timeouts win on the deadline tick. */
    public fun waiting(now: Long): Boolean {
        if (!blocked) return false
        val current = checkNotNull(prompt)
        if (now - opened >= (current.line.duration * 1e9).toLong()) release(ReplyKind.TIMEOUT)
        else if (current.reply != null) release(null)
        return blocked
    }

    private fun release(reason: ReplyKind?) {
        val current = prompt ?: return
        val lease = panel
        prompt = null
        panel = null
        val reply =
            if (reason == null) checkNotNull(current.reply)
            else DialogueResult(current.line, reason, null)
        current.reply = reply
        try {
            lease?.close()
        } finally {
            if (current.line.mode == DialogueMode.INTERACTIVE) outcome.accept(reply)
        }
    }

    /** Invalidate pending input before releasing the speaker and camera. */
    public fun stop(reason: ReplyKind) {
        require(reason != ReplyKind.ANSWER)
        closed = true
        release(reason)
    }

    /** Cancel any open question. Safe to repeat. */
    override fun close(): Unit = stop(ReplyKind.CANCELLED)
}

@JvmSynthetic
/** Validate all line timings and speaker references before playback. */
public fun validateDialogue(duration: Double, lines: List<DialogueLine>, actors: Set<String>) {
    if (lines.size > 1024) failScene(SceneError.MALFORMED, "$.dialogue")
    for ((i, line) in lines.withIndex()) {
        if (line.speaker != null && line.speaker !in actors)
            failScene(SceneError.UNKNOWN_REFERENCE, "$.dialogue[$i].speaker")
        val prev = lines.getOrNull(i - 1)
        if (
            line.seconds > duration ||
                prev != null &&
                    (line.seconds <= prev.seconds ||
                        prev.mode != DialogueMode.INTERACTIVE &&
                            prev.seconds + prev.duration > line.seconds)
        )
            failScene(SceneError.INVALID_TIME, "$.dialogue[$i].seconds")
    }
}
