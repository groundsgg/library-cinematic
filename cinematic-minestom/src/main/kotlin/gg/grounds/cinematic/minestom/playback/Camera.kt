package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.actor.ActorProvider
import gg.grounds.cinematic.actor.ActorSession
import gg.grounds.cinematic.actor.AnchorLookup
import gg.grounds.cinematic.asset.BoundStory
import gg.grounds.cinematic.asset.SceneDocument
import gg.grounds.cinematic.audio.AudioClip
import gg.grounds.cinematic.audio.AudioTrack
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.dialogue.DialogueLine
import gg.grounds.cinematic.dialogue.DialogueResult
import gg.grounds.cinematic.dialogue.DialogueTrack
import gg.grounds.cinematic.dialogue.ReplyKind
import gg.grounds.cinematic.scene.Arrival
import gg.grounds.cinematic.scene.CompiledCinematic
import gg.grounds.cinematic.scene.CueTrack
import gg.grounds.cinematic.scene.Environment
import gg.grounds.cinematic.scene.Timeline
import gg.grounds.cinematic.story.DecisionEnd
import gg.grounds.cinematic.story.JoinMode
import gg.grounds.cinematic.story.StoryGraph
import gg.grounds.cinematic.story.StoryLink
import gg.grounds.cinematic.story.StoryProviders
import gg.grounds.cinematic.visual.VisualPreset
import gg.grounds.cinematic.visual.VisualSession
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.function.Consumer
import java.util.function.Function
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.*
import net.minestom.server.network.packet.server.play.*
import net.minestom.server.network.packet.server.play.data.PositionPath

/** Outcome of one playback. Cleanup failures produce FAILED. */
public enum class Result {
    /** The camera and final cues have finished. */
    COMPLETED,
    /** Explicitly skipped by the caller. */
    SKIPPED,
    /** Closed early, for example on disconnect. */
    INTERRUPTED,
    /** Preparation timed out or a playback operation threw an exception. */
    FAILED,
}

/** Host owns terrain visibility. Return false until the start position is prepared. */
public interface CameraView : AutoCloseable {
    /**
     * Check terrain at the absolute starting position. Return false to retry on a subsequent tick.
     */
    public fun prepare(position: Pos): Boolean

    /** Attach the viewer at the prepared starting pose. */
    public fun show(position: Pos)

    /** Update the absolute pose using normal camera interpolation. */
    public fun move(position: Pos)

    /** Jump to a new shot. Override to suppress interpolation across the cut. */
    public fun cut(position: Pos): Unit = move(position)

    /** Update time-based effects at the current position in seconds. */
    public fun advance(seconds: Double) {}
}

/** Optional connection guard checked on every tick, including preparation and pauses. */
public interface BoundCameraView : CameraView {
    /** False once the original viewer disconnects or changes worlds. */
    public fun attached(): Boolean
}

/** Optional viewer-local time and weather output. Restore owned overrides on close. */
public interface SceneView : CameraView {
    /** Apply active tracks to the viewer only. May be repeated while paused. */
    public fun environment(state: Environment)
}

/** Receives authored markers synchronously on the viewer tick thread. */
public fun interface SceneEventListener {
    /** Called after the arrival listener if playback is still active. */
    public fun onMarker(name: String, arrival: Arrival)
}

/** Factory for one viewer and one scene visit. Called on the viewer tick thread. */
public fun interface MediaFactory<T : AutoCloseable> {
    /**
     * Return a fresh resource or null to omit this track. Playback closes the returned resource on
     * scene exit or termination. Roll back any partial acquisition before throwing.
     */
    public fun open(plan: CompiledCinematic): T?
}

/**
 * Single-use playback. Bind resources before starting and serialize all calls, including close, on
 * the viewer tick thread. Supply monotonic nanoseconds. Close abandoned sessions to release the
 * view and bound tracks. Do not share mutable tracks between viewers.
 */
public class Playback
private constructor(
    @get:JvmSynthetic internal val source: Any,
    private var duration: Double,
    private val sample: (Double, Aim?) -> Pose,
    private var timeline: Timeline?,
    private val onArrival: Consumer<Arrival>,
    private val anchor: Vec,
    private val view: CameraView,
    private var cues: CueTrack? = null,
) : AutoCloseable {
    /** Play a path relative to [anchor]. Playback owns [view] and closes it on termination. */
    public constructor(
        flight: Flight,
        anchor: Vec,
        view: CameraView,
    ) : this(flight, flight.duration, flight::sample, null, {}, anchor, view)

    /**
     * Play a compiled sequence relative to [anchor]. [onArrival] runs on the tick thread for each
     * crossed point.
     */
    @JvmOverloads
    public constructor(
        cinematic: CompiledCinematic,
        anchor: Vec,
        view: CameraView,
        onArrival: Consumer<Arrival> = Consumer {},
    ) : this(
        cinematic,
        cinematic.duration,
        cinematic::sample,
        cinematic.timeline(),
        onArrival,
        anchor,
        view,
    )

    /** Factories for playback with built-in cue handling. */
    public companion object {
        /** Render the full sequence. Enable pack passes only for viewers with the pack loaded. */
        @JvmStatic
        @JvmOverloads
        public fun sequence(
            plan: CompiledCinematic,
            anchor: Vec,
            player: Player,
            terrain: DisplayCamera.Terrain,
            packed: Boolean = false,
            presentation: Presentation = Presentation(),
        ): Playback {
            val camera = SequenceCamera(player, DisplayCamera(player, terrain, presentation))
            return withCues(plan, anchor, camera, CueTrack(plan, camera, packed))
        }

        @JvmSynthetic
        internal fun withCues(
            plan: CompiledCinematic,
            anchor: Vec,
            view: CameraView,
            track: CueTrack,
        ): Playback =
            Playback(plan, plan.duration, plan::sample, plan.timeline(), {}, anchor, view, track)
    }

    private var plan = source as? CompiledCinematic
    private var graph: StoryGraph? = null
    private var joins = 0
    private var bridge: StoryJoin? = null
    private lateinit var displayed: Pos
    private var dialogueFactory: Function<String, DialogueTrack?>? = null

    /** Scene owning the current timeline, or null for a standalone sequence. */
    public var currentScene: String? = null
        private set

    /**
     * Bind all viewer services to a portable document before starting its entry plan. Individual
     * answers and fallback exits follow authored links. Use [bindStory] directly when the host
     * aggregates group votes. The observer also receives skipped questions.
     */
    @JvmOverloads
    public fun bindScene(
        document: SceneDocument,
        providers: StoryProviders,
        observer: Consumer<DialogueResult> = Consumer {},
    ): Playback =
        bindChapters(
            document.graph,
            providers,
            observer,
            { document.chapters.getValue(it).dialogue },
            { document.chapters.getValue(it).audio },
            { document.chapters.getValue(it).visuals },
        )

    /** Bind a placed template with the same ownership and decision rules as a portable document. */
    @JvmOverloads
    public fun bindScene(
        story: BoundStory,
        providers: StoryProviders,
        observer: Consumer<DialogueResult> = Consumer {},
    ): Playback =
        bindChapters(
            story.graph,
            providers,
            observer,
            { story.chapters.getValue(it).dialogue },
            { story.chapters.getValue(it).audio },
            { story.visuals.getValue(it) },
        )

    private fun bindChapters(
        story: StoryGraph,
        providers: StoryProviders,
        observer: Consumer<DialogueResult>,
        lines: (String) -> List<DialogueLine>,
        clips: (String) -> List<AudioClip>,
        preset: (String) -> VisualPreset,
    ): Playback {
        check(fresh && graph == null && source === story.scenes.getValue(story.entry).plan)
        return guarded {
            for (id in story.scenes.keys) {
                require(preset(id).unsupported(providers.visuals, providers.external) == null) {
                    "Unsupported effect in chapter $id"
                }
            }
            fun track(id: String): DialogueTrack =
                providers.dialogue(story.scenes.getValue(id).plan, lines(id)) { reply ->
                    observer.accept(reply)
                    when (reply.kind) {
                        ReplyKind.ANSWER -> choose(requireNotNull(reply.answer))
                        ReplyKind.TIMEOUT -> decide(DecisionEnd.TIMEOUT)
                        ReplyKind.CANCELLED -> decide(DecisionEnd.CANCELLED)
                        ReplyKind.SKIPPED,
                        ReplyKind.DISCONNECTED -> Unit
                    }
                }
            bindStory(story, ::track)
            bindActors(providers.actors, providers.player)
            bindVisuals {
                preset(checkNotNull(currentScene)).open(providers.visuals, providers.external)
            }
            bindAudio { plan -> providers.audio(plan, clips(checkNotNull(currentScene))) }
            bindDialogue(track(story.entry))
        }
    }

    /**
     * Bind before starting. Use [bindDialogue] for the entry. On subsequent visits [onEnter] runs
     * on the viewer tick thread and returns a fresh track for that scene or null. Playback closes
     * the track on departure or termination.
     */
    @JvmOverloads
    public fun bindStory(
        story: StoryGraph,
        onEnter: Function<String, DialogueTrack?> = Function { null },
    ): Playback {
        check(fresh && graph == null && story.scenes.getValue(story.entry).plan === source)
        graph = story
        currentScene = story.entry
        dialogueFactory = onEnter
        return this
    }

    /**
     * Queue one explicit answer on the viewer thread. A group outcome supersedes an unanswered
     * local question. Resume a manually paused group separately.
     */
    public fun choose(answer: String): Boolean = decide(DecisionEnd.SELECTED, answer)

    /**
     * Apply a resolved vote on the viewer thread. Cancellation and missing fallbacks take no link.
     */
    @JvmOverloads
    public fun decide(reason: DecisionEnd, answer: String? = null): Boolean {
        if (!shown || result != null || bridge != null) return false
        val scene = graph?.scenes?.get(currentScene) ?: return false
        if ((reason == DecisionEnd.SELECTED) != (answer != null)) return false
        val link =
            (if (answer != null) scene.branches[answer] else scene.fallbacks[reason])
                ?: return false
        guarded {
            queue(link)
            if (result == null && awaitingInput) dialogue?.close()
        }
        return result == null
    }

    private fun queue(link: StoryLink) {
        visuals?.close()
        visuals = null
        if (!link.keepAudio) {
            audio?.close()
            audio = null
        }
        if (++joins > checkNotNull(graph).maxTransitions) finish(Result.FAILED)
        else bridge = StoryJoin(link, displayed, cues?.supportsFade == true)
    }

    private fun join(step: StoryJoin, delta: Double, now: Long) {
        step.elapsed += delta
        val t =
            if (step.mode == JoinMode.CUT) 1.0
            else (step.elapsed / step.link.duration).coerceAtMost(1.0)
        if (step.mode == JoinMode.FADE && t < 0.5) {
            cues?.bridgeFade(Math.round(40 * t).toInt())
            return
        }
        if (step.destination == null) {
            dialogue?.close()
            if (result != null) return
            dialogue = null
            val target = checkNotNull(graph).scenes.getValue(step.link.target).plan
            actors?.transition(target.stage, step.link.keepActors)
            inherited = if (step.link.keepEnvironment) applied else null
            plan = target
            currentScene = step.link.target
            timeline = target.timeline()
            duration = target.duration
            seconds = 0.0
            offset = 0.0
            cues = cues?.next(target)
            val pos = position(0.0)
            step.destination = pos
            if (step.mode != JoinMode.TRAVEL) view.cut(pos)
            environment()
        }
        val pos = checkNotNull(step.destination)
        when (step.mode) {
            JoinMode.TRAVEL -> view.move(step.travel(pos, t))
            JoinMode.FADE -> cues?.bridgeFade(Math.round(40 * (1 - t)).toInt())
            JoinMode.CUT -> Unit
        }
        if (t < 1.0) return
        dialogue = dialogueFactory?.apply(step.link.target)
        check(dialogue == null || dialogue?.plan === plan)
        bridge = null
        openScene(now, pos)
    }

    private var visualFactory: MediaFactory<VisualSession>? = null
    private var visuals: VisualSession? = null

    /** Acquire viewer-specific presets after camera attachment and release before each join. */
    public fun bindVisuals(factory: MediaFactory<VisualSession>): Playback {
        check(fresh && source is CompiledCinematic && visualFactory == null)
        visualFactory = factory
        return this
    }

    private var audioFactory: MediaFactory<AudioTrack>? = null
    private var audio: AudioTrack? = null

    /** Create fresh viewer-local audio per scene. A carry link retains matching opening voices. */
    public fun bindAudio(factory: MediaFactory<AudioTrack>): Playback {
        check(fresh && source is CompiledCinematic && audioFactory == null)
        audioFactory = factory
        return this
    }

    private var dialogue: DialogueTrack? = null

    /** Attach a viewer-local track for this exact plan before the first tick. */
    public fun bindDialogue(track: DialogueTrack): Playback {
        check(fresh && dialogue == null && source === track.plan)
        dialogue = track
        return this
    }

    /** True when input owns the clock. Manual resume cannot bypass a question. */
    public val awaitingInput: Boolean
        get() = dialogue?.blocked == true

    private var actors: ActorSession? = null

    /**
     * Bind a viewer-specific actor provider before the first tick. Playback owns the resulting
     * session.
     */
    @JvmOverloads
    public fun bindActors(provider: ActorProvider, player: AnchorLookup? = null): Playback {
        check(source is CompiledCinematic && fresh && actors == null)
        guarded { actors = ActorSession(source.stage, provider, player) }
        return this
    }

    /** Per-viewer target in flight coordinates, before the anchor offset. */
    public var aim: Aim? = null

    /**
     * Optional host callback for namespaced markers. Invoked once per arrival on this viewer's
     * tick. A callback failure terminates playback and releases its resources.
     */
    public var onEvent: SceneEventListener? = null

    private fun dispatch(arrival: Arrival) {
        if (result != null) return
        onArrival.accept(arrival)
        if (result == null) arrival.cue.scene?.event?.let { onEvent?.onMarker(it, arrival) }
    }

    private var inherited: Environment? = null
    private var applied: Environment? = null

    private fun environment() {
        val active = plan ?: return
        if (view is SceneView && (active.hasEnvironment || inherited != null || applied != null)) {
            val state = active.environment(seconds).inherit(inherited)
            view.environment(state)
            applied = state.takeIf { it.timeOfDay != null || it.rain != null }
        }
    }

    @get:JvmSynthetic
    internal val fresh: Boolean
        get() = requested == null && result == null

    private var requested: Long? = null
    private var shown = false
    private var previous: Long? = null
    private var origin = 0L
    private var offset = 0.0
    private val finished = CompletableFuture<Result>()

    /**
     * Resolves once after cleanup, including on failure. Register callbacks on the owner thread.
     */
    public val completion: CompletionStage<Result> = finished.minimalCompletionStage()

    /** Current sequence time in seconds. Includes time allowed for final captions and effects. */
    public var seconds: Double = 0.0
        private set

    /** Positive finite clock multiplier applied to future tick intervals. One means real time. */
    public var speed: Double = 1.0
        set(value) {
            require(value.isFinite() && value > 0.0)
            if (value != field && result == null && shown) {
                guarded { cues?.freeze(seconds) }
                previous?.let { origin = it }
                offset = seconds
            }
            field = value
        }

    private var manualPause = false
    /** True during manual pauses and questions. */
    public val paused: Boolean
        get() = manualPause || awaitingInput

    /** Request the first frame at monotonic nanoseconds [now]. Later calls have no effect. */
    public fun start(now: Long) {
        if (requested == null) tick(now)
    }

    /** Hold the displayed frame. Preparation can still finish or time out. */
    public fun pause() {
        if (manualPause || result != null) return
        manualPause = true
        if (shown)
            guarded {
                cues?.freeze(seconds)
                audio?.frame(seconds, true)
            }
    }

    /** Resume from this frame. The first subsequent tick establishes the new time origin. */
    public fun resume() {
        if (!paused || result != null) return
        manualPause = false
        previous = null
    }

    /** Release the view with [Result.INTERRUPTED], including during preparation. */
    public fun stop(): Unit = close()

    /** Null until termination. Use [completion] to observe the final outcome after cleanup. */
    public var result: Result? = null
        private set

    /**
     * Prepare or advance using a monotonic timestamp in nanoseconds. Preparation times out after
     * five seconds. Exceptions propagate after cleanup.
     */
    public fun tick(now: Long) {
        if (result != null) return
        if (!shown) {
            val pos = prepareFrame(now) ?: return
            begin(now, pos)
            return
        }
        guarded {
            if (!attached()) return
            if (awaitingInput) {
                if (dialogue?.waiting(now) == false) {
                    previous = now
                    origin = now
                    offset = seconds
                    if (result == null && bridge == null) audio?.frame(seconds, paused)
                }
                if (result == null) environment()
                return
            }
            if (paused) {
                environment()
                return
            }
            val last = previous
            previous = now
            if (last == null) {
                origin = now
                offset = seconds
                audio?.frame(seconds, paused)
                return
            }
            // Sample from a fixed origin until the rate changes. Adding fractional tick
            // lengths repeatedly can put the clock just short of an exact cue boundary.
            require(now - last >= 0) { "Playback clock moved backwards" }
            bridge?.let {
                join(it, (now - last) / 1e9 * speed, now)
                return
            }
            val candidate = offset + ((now - origin) / 1e9) * speed
            val elapsed = dialogue?.limit(candidate) ?: candidate
            require(elapsed.isFinite())
            seconds = elapsed
            var cut = cues?.advance(elapsed, speed != 1.0) ?: false
            timeline?.advanceTo(elapsed) {
                cut = cut || it.cut
                dispatch(it)
            }
            if (result != null) return
            dialogue?.frame(elapsed, now, actors)
            if (result != null) return
            val carry = graph?.scenes?.get(currentScene)?.automatic?.keepAudio == true
            if (bridge == null)
                audio?.frame(
                    if (carry && elapsed >= duration && duration > 0) Math.nextDown(duration)
                    else elapsed,
                    paused,
                )
            if (awaitingInput) cues?.freeze(elapsed)
            displayed = position(elapsed)
            if (cut) view.cut(displayed) else view.move(displayed)
            environment()
            view.advance(elapsed.coerceIn(0.0, duration))
            if (
                !awaitingInput &&
                    bridge == null &&
                    (cues?.finished(elapsed) ?: (elapsed >= duration))
            ) {
                val link = graph?.scenes?.get(currentScene)?.automatic
                if (link == null) finish(Result.COMPLETED) else queue(link)
            }
        }
    }

    @JvmSynthetic
    internal fun checkAttachment() {
        guarded { attached() }
    }

    private fun attached(): Boolean {
        if (view !is BoundCameraView || view.attached()) return true
        stop()
        return false
    }

    // Group playback separates terrain readiness from camera attachment so the fastest viewer
    // cannot consume the first cue while another viewer is still waiting for chunks.
    @JvmSynthetic
    internal fun prepareFrame(now: Long): Pos? = guarded {
        if (result != null || !attached()) return@guarded null
        val first = requested ?: now.also { requested = it }
        if (now - first >= 5_000_000_000L) {
            finish(Result.FAILED)
            return@guarded null
        }
        position(0.0).takeIf { view.prepare(it) }
    }

    @JvmSynthetic
    internal fun begin(now: Long, pos: Pos) {
        guarded {
            if (result != null || !attached()) return
            view.show(pos)
            shown = true
            openScene(now, pos)
        }
    }

    private fun openScene(now: Long, pos: Pos) {
        displayed = pos
        dialogue?.frame(0.0, now, actors)
        if (result != null) return
        origin = now
        previous = now
        environment()
        cues?.advance(0.0, paused || speed != 1.0)
        visuals = visualFactory?.open(checkNotNull(plan))
        if (visuals != null) {
            displayed = position(0.0)
            if (displayed != pos) view.cut(displayed)
        } else {
            actors?.render(
                0.0,
                Vec3(pos.x() - anchor.x(), pos.y() - anchor.y(), pos.z() - anchor.z()),
                dialogue?.speaker,
            )
        }
        val previousAudio = audio
        val incoming = audioFactory?.open(checkNotNull(plan))
        audio = incoming
        previousAudio.use { outgoing ->
            check(incoming == null || incoming.plan === plan)
            if (incoming != null) outgoing?.handoff(incoming)
        }
        audio?.frame(0.0, paused)
        timeline?.advanceTo(0.0, ::dispatch)
    }

    private inline fun <T> guarded(action: () -> T): T {
        try {
            return action()
        } catch (e: Exception) {
            try {
                finish(Result.FAILED)
            } catch (cleanup: Exception) {
                if (cleanup !== e) e.addSuppressed(cleanup)
            }
            throw e
        }
    }

    private fun position(time: Double): Pos {
        val active = plan
        if (active != null)
            check(active.stage.actors.isEmpty() || actors != null) {
                "Bind an actor provider before playing a cast"
            }
        val raw = active?.sample(time, aim, actors) ?: sample(time, aim)
        val pose = visuals?.render(time, raw) ?: raw
        if (shown) actors?.render(time.coerceIn(0.0, duration), pose.position, dialogue?.speaker)
        val p = pose.position
        val target = pose.lookAt
        return Pos(p.x + anchor.x(), p.y + anchor.y(), p.z + anchor.z())
            .withDirection(Vec(target.x - p.x, target.y - p.y, target.z - p.z))
    }

    private fun finish(reason: Result) {
        if (result != null) return
        result = reason
        manualPause = false
        try {
            try {
                dialogue?.stop(
                    when {
                        reason == Result.SKIPPED -> ReplyKind.SKIPPED
                        reason == Result.INTERRUPTED &&
                            view is BoundCameraView &&
                            !view.attached() -> ReplyKind.DISCONNECTED
                        else -> ReplyKind.CANCELLED
                    }
                )
            } finally {
                visuals.use { audio.use { actors.use { view.close() } } }
            }
        } catch (failure: Exception) {
            result = Result.FAILED
            throw failure
        } finally {
            finished.complete(checkNotNull(result))
        }
    }

    /** End immediately with [Result.SKIPPED] without firing remaining cues. */
    public fun skip(): Unit = finish(Result.SKIPPED)

    /** Interrupt an active or pending playback. Repeated calls have no effect. */
    override fun close(): Unit = finish(Result.INTERRUPTED)
}

/** Private packet-only camera. The host must close it before handing off camera ownership. */
public class DisplayCamera
@JvmOverloads
constructor(
    private val player: Player,
    private val terrain: Terrain,
    private val presentation: Presentation = Presentation(),
    private val timeline: EffectTimeline? = null,
) : BoundCameraView {
    private val world = player.instance

    /** Check connection and instance identity before using the original terrain provider. */
    override fun attached(): Boolean = player.isOnline && world != null && player.instance === world

    /** Host-owned chunk visibility for one viewer. Release any retained chunks on close. */
    public interface Terrain : AutoCloseable {
        /** True when the viewer can see terrain at the given world position. */
        public fun ready(position: Pos): Boolean
    }

    private val id = Entity.generateId()
    private var visible = false

    /** Ask the terrain provider whether the first frame is ready. */
    override fun prepare(position: Pos): Boolean = terrain.ready(position)

    /** Enter presentation mode and attach the viewer to a private display entity. */
    override fun show(position: Pos) {
        visible = true
        presentation.enter(player)
        advance(0.0)
        player.sendPacket(
            SpawnEntityPacket(
                id,
                UUID.randomUUID(),
                EntityType.BLOCK_DISPLAY,
                position,
                position.yaw(),
                0,
                Vec.ZERO,
            )
        )
        interpolation(2)
        player.sendPacket(CameraPacket(id))
    }

    private var lastEffects = presentation.baseEffects
    private var touchedEffects = false

    /** Sample the optional effect timeline at [seconds] and send changed passes. */
    override fun advance(seconds: Double) {
        if (!visible || timeline == null) return
        applyEffects(presentation.effectsAt(timeline, seconds))
    }

    @JvmSynthetic
    internal fun cueEffects(names: List<String>) {
        applyEffects(
            (presentation.baseEffects +
                    names.map { net.kyori.adventure.key.Key.key("cinematic", it) })
                .distinct()
        )
    }

    private fun applyEffects(next: List<net.kyori.adventure.key.Key>) {
        if (next != lastEffects) {
            player.sendPacket(
                net.minestom.server.network.packet.server.common.PostEffectsPacket(next)
            )
            lastEffects = next
            touchedEffects = true
        }
    }

    private fun interpolation(ticks: Int) {
        player.sendPacket(
            EntityMetaDataPacket(
                id,
                mapOf(
                    MetadataDef.Display.POSITION_ROTATION_INTERPOLATION_DURATION.index() to
                        Metadata.VarInt(ticks)
                ),
            )
        )
    }

    private var resumeInterpolation = false

    /** Disable interpolation for the jump and restore it on the next move. */
    override fun cut(position: Pos) {
        interpolation(0)
        resumeInterpolation = false
        move(position)
        resumeInterpolation = true
    }

    /** Send the next absolute pose. Throws if its terrain is unavailable. */
    override fun move(position: Pos) {
        if (resumeInterpolation) {
            interpolation(2)
            resumeInterpolation = false
        }
        check(terrain.ready(position)) { "Camera terrain unavailable" }
        player.sendPacket(
            EntityPositionSyncPacket(
                id,
                PositionPath.Linear(position),
                position.yaw(),
                position.pitch(),
                position.yaw(),
                false,
            )
        )
    }

    /**
     * Detach the camera, restore the presentation and release terrain even if the viewer
     * disconnected.
     */
    override fun close() {
        try {
            if (visible) {
                visible = false
                try {
                    if (player.isOnline) {
                        player.stopSpectating()
                        player.sendPacket(DestroyEntitiesPacket(id))
                    }
                } finally {
                    presentation.leave(player, touchedEffects)
                }
            }
        } finally {
            terrain.close()
        }
    }
}
