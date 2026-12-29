package gg.grounds.cinematic.minestom

import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.editor.ActorProvider
import gg.grounds.cinematic.editor.ActorSession
import gg.grounds.cinematic.editor.AnchorLookup
import gg.grounds.cinematic.editor.Arrival
import gg.grounds.cinematic.editor.CompiledCinematic
import gg.grounds.cinematic.editor.CueTrack
import gg.grounds.cinematic.editor.DialogueTrack
import gg.grounds.cinematic.editor.Environment
import gg.grounds.cinematic.editor.ReplyKind
import gg.grounds.cinematic.editor.Timeline
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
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

/** Single-use playback, driven from the player's tick. Supply monotonic nanoseconds. */
public class Playback
private constructor(
    internal val source: Any,
    private val duration: Double,
    private val sample: (Double, Aim?) -> Pose,
    private val timeline: Timeline?,
    private val onArrival: (Arrival) -> Unit,
    private val anchor: Vec,
    private val view: CameraView,
    private val cues: CueTrack? = null,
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
        onArrival: (Arrival) -> Unit = {},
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

        internal fun withCues(
            plan: CompiledCinematic,
            anchor: Vec,
            view: CameraView,
            track: CueTrack,
        ): Playback =
            Playback(plan, plan.duration, plan::sample, plan.timeline(), {}, anchor, view, track)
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
     * tick.
     */
    public var onEvent: ((String, Arrival) -> Unit)? = null

    private fun dispatch(arrival: Arrival) {
        if (result != null) return
        onArrival(arrival)
        if (result == null) arrival.cue.scene?.event?.let { onEvent?.invoke(it, arrival) }
    }

    private fun environment() {
        if (view is SceneView && source is CompiledCinematic && source.hasEnvironment)
            view.environment(source.environment(seconds))
    }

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
        if (shown) guarded { cues?.freeze(seconds) }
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
                return
            }
            // Sample from a fixed origin until the rate changes. Adding fractional tick
            // lengths repeatedly can put the clock just short of an exact cue boundary.
            require(now - last >= 0) { "Playback clock moved backwards" }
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
            if (awaitingInput) cues?.freeze(elapsed)
            if (cut) view.cut(position(elapsed)) else view.move(position(elapsed))
            environment()
            view.advance(elapsed.coerceIn(0.0, duration))
            if (!awaitingInput && (cues?.finished(elapsed) ?: (elapsed >= duration)))
                finish(Result.COMPLETED)
        }
    }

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
    internal fun prepareFrame(now: Long): Pos? = guarded {
        if (result != null || !attached()) return@guarded null
        val first = requested ?: now.also { requested = it }
        if (now - first >= 5_000_000_000L) {
            finish(Result.FAILED)
            return@guarded null
        }
        position(0.0).takeIf { view.prepare(it) }
    }

    internal fun begin(now: Long, pos: Pos) {
        guarded {
            if (result != null || !attached()) return
            view.show(pos)
            shown = true
            dialogue?.frame(0.0, now, actors)
            if (result != null) return
            actors?.render(
                0.0,
                Vec3(pos.x() - anchor.x(), pos.y() - anchor.y(), pos.z() - anchor.z()),
                dialogue?.speaker,
            )
            origin = now
            previous = now
            environment()
            cues?.advance(0.0, paused || speed != 1.0)
            timeline?.advanceTo(0.0, ::dispatch)
        }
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
        if (source is CompiledCinematic)
            check(source.stage.actors.isEmpty() || actors != null) {
                "Bind an actor provider before playing a cast"
            }
        val pose =
            if (source is CompiledCinematic) source.sample(time, aim, actors) else sample(time, aim)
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
                actors.use { view.close() }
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
