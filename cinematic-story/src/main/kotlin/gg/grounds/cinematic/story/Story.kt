package gg.grounds.cinematic.story

import gg.grounds.cinematic.actor.validateRoles
import gg.grounds.cinematic.scene.CompiledCinematic
import gg.grounds.cinematic.validation.SceneError
import gg.grounds.cinematic.validation.assetId
import gg.grounds.cinematic.validation.failScene
import java.util.Collections

/** How a cast and camera move between sequences. */
public enum class JoinMode {
    /** Jump immediately. */
    CUT,
    /** Fade through black with pack support, otherwise cut. */
    FADE,
    /** Interpolate the camera to the next opening pose. */
    TRAVEL,
}

/**
 * A validated edge after inclusion in a [StoryGraph].
 *
 * @property target Scene ID.
 * @property mode Camera join.
 * @property duration Total join time in seconds.
 */
public class StoryLink
@JvmOverloads
constructor(
    public val target: String,
    public val mode: JoinMode = JoinMode.CUT,
    public val duration: Double = if (mode == JoinMode.CUT) 0.0 else 1.0,
    keepActors: Set<String> = emptySet(),
    /** Keep the outgoing clock and weather until overridden. */
    public val keepEnvironment: Boolean = false,
    /** Transfer compatible active voices at the next chapter opening. */
    public val keepAudio: Boolean = false,
) {
    /** Role IDs whose renderer and world leases survive this join. */
    public val keepActors: Set<String> = Collections.unmodifiableSet(keepActors.toSet())

    init {
        require(if (mode == JoinMode.CUT) duration == 0.0 else duration.isFinite() && duration > 0)
    }
}

/**
 * One sequence with either an automatic continuation or explicit choices.
 *
 * @property plan Compiled sequence.
 * @property automatic Optional link on natural completion.
 */
public class StoryScene
@JvmOverloads
constructor(
    public val plan: CompiledCinematic,
    public val automatic: StoryLink? = null,
    branches: Map<String, StoryLink> = emptyMap(),
    /** How explicit replies are resolved by the host. */
    public val rule: DecisionRule = DecisionRule.INDIVIDUAL,
    fallbacks: Map<DecisionEnd, StoryLink> = emptyMap(),
) {
    /** Links indexed by host answer ID. No implicit default. */
    public val branches: Map<String, StoryLink> = Collections.unmodifiableMap(branches.toMap())

    /** Explicit alternatives for unsuccessful votes. Skip and cancellation never choose a link. */
    public val fallbacks: Map<DecisionEnd, StoryLink> =
        Collections.unmodifiableMap(fallbacks.toMap())

    init {
        require(fallbacks.isEmpty() || branches.isNotEmpty())
        require(fallbacks.keys.none { it == DecisionEnd.SELECTED || it == DecisionEnd.CANCELLED })
        require(automatic == null || branches.isEmpty())
        require(branches.keys.all(assetId::matches))
    }
}

/**
 * Reusable graph. Cycles are allowed within a per-playback budget.
 *
 * @property entry Initial scene ID.
 * @property maxTransitions Fail before taking another link after this many joins.
 */
public class StoryGraph(
    public val entry: String,
    scenes: Map<String, StoryScene>,
    public val maxTransitions: Int = 64,
) {
    /** Immutable index of all reachable and optional scenes. */
    public val scenes: Map<String, StoryScene> = Collections.unmodifiableMap(scenes.toMap())

    init {
        require(entry in scenes && maxTransitions in 1..256 && scenes.keys.all(assetId::matches))
        for ((id, scene) in this.scenes) {
            val prefix = if (id == entry) "$" else "$.chapters.$id"
            fun check(link: StoryLink, path: String) {
                val next =
                    this.scenes[link.target]
                        ?: failScene(
                            SceneError.UNKNOWN_REFERENCE,
                            "$path.target",
                            "Missing scene ${link.target}",
                        )
                try {
                    scene.plan.stage.validateRoles(next.plan.stage, link.keepActors)
                } catch (_: IllegalArgumentException) {
                    failScene(SceneError.UNKNOWN_REFERENCE, "$path.keepActors")
                }
            }
            scene.automatic?.let { check(it, "$prefix.automatic") }
            scene.branches.forEach { (answer, link) ->
                check(link, "$prefix.decision.branches.$answer")
            }
            scene.fallbacks.forEach { (end, link) ->
                check(link, "$prefix.decision.fallbacks.$end")
            }
        }
    }
}

/** Who can select the next link. */
public enum class DecisionRule {
    /** One participant. */
    INDIVIDUAL,
    /** More than half of all connected participants must agree. */
    MAJORITY,
    /** Only the designated participant can answer. */
    LEADER,
}

/** Terminal event for a single question. */
public enum class DecisionEnd {
    /** A valid choice has won. */
    SELECTED,
    /** All votes received without a strict majority. */
    NO_MAJORITY,
    /** Deadline reached before a decision. */
    TIMEOUT,
    /** No eligible voters remain. */
    DISCONNECTED,
    /** Host ended or skipped the decision. */
    CANCELLED,
}

/** Synchronous result of one decision on the thread driving the round. */
public fun interface DecisionListener {
    /** Called once on the resolving thread. Only [DecisionEnd.SELECTED] carries an answer ID. */
    public fun resolved(reason: DecisionEnd, answer: String?)
}

/**
 * Tick-thread ballot. Use stable participant IDs. Supply monotonic nanoseconds to each operation.
 * Call [tick] even without votes. On disconnect the ballot is discarded and the quorum recomputed.
 * Call [cancel] before skipping the group. The callback runs once with a non-null answer only for
 * [DecisionEnd.SELECTED]. Forward it to each remaining viewer on their tick thread.
 */
public class DecisionRound
@JvmOverloads
constructor(
    private val rule: DecisionRule,
    participants: Set<String>,
    choices: Set<String>,
    private val deadlineNanos: Long,
    private val leader: String? = null,
    private val outcome: DecisionListener,
) {
    private val voters = participants.toMutableSet()
    private val options = choices.toSet()
    private val votes = mutableMapOf<String, String>()
    private var done = false

    init {
        require(voters.isNotEmpty() && voters.none { it.isBlank() })
        require(options.isNotEmpty() && options.all(assetId::matches))
        require(if (rule == DecisionRule.LEADER) leader in voters else leader == null)
        require(rule != DecisionRule.INDIVIDUAL || voters.size == 1)
    }

    /** Accept at most one vote per eligible participant before the exclusive deadline. */
    public fun vote(id: String, answer: String, now: Long): Boolean {
        tick(now)
        if (
            done ||
                id !in voters ||
                answer !in options ||
                id in votes ||
                leader != null && id != leader
        )
            return false
        votes[id] = answer
        resolve()
        return true
    }

    /** Remove a participant permanently. A missing leader never delegates implicitly. */
    public fun disconnect(id: String, now: Long) {
        tick(now)
        if (done || !voters.remove(id)) return
        votes.remove(id)
        if (id == leader || voters.isEmpty()) end(DecisionEnd.DISCONNECTED) else resolve()
    }

    /** Expire before processing any event at the deadline. */
    public fun tick(now: Long) {
        if (!done && now - deadlineNanos >= 0) end(DecisionEnd.TIMEOUT)
    }

    /** Close without choosing a link. */
    public fun cancel() {
        if (!done) end(DecisionEnd.CANCELLED)
    }

    private fun resolve() {
        val threshold = if (rule == DecisionRule.MAJORITY) voters.size / 2 else 0
        val winner =
            votes.values.groupingBy { it }.eachCount().entries.find { it.value > threshold }
        if (winner != null) end(DecisionEnd.SELECTED, winner.key)
        else if (votes.size == voters.size) end(DecisionEnd.NO_MAJORITY)
    }

    private fun end(reason: DecisionEnd, answer: String? = null) {
        done = true
        outcome.resolved(reason, answer)
    }
}
