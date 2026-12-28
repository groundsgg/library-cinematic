package gg.grounds.cinematic.minestom

import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.editor.Arrival
import gg.grounds.cinematic.editor.CompiledCinematic
import gg.grounds.cinematic.editor.CueTrack
import gg.grounds.cinematic.editor.Timeline
import java.util.UUID
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.*
import net.minestom.server.network.packet.server.play.*
import net.minestom.server.network.packet.server.play.data.PositionPath

public enum class Result {
    COMPLETED,
    SKIPPED,
    INTERRUPTED,
    FAILED,
}

/** Host owns terrain visibility. Return false until the start position is prepared. */
public interface CameraView : AutoCloseable {
    public fun prepare(position: Pos): Boolean

    public fun show(position: Pos)

    public fun move(position: Pos)

    public fun cut(position: Pos): Unit = move(position)

    public fun advance(seconds: Double) {}
}

/** Single-use playback, driven from the player's tick. Supply monotonic nanoseconds. */
public class Playback
private constructor(
    private val duration: Double,
    private val sample: (Double, Aim?) -> Pose,
    private val timeline: Timeline?,
    private val onArrival: (Arrival) -> Unit,
    private val anchor: Vec,
    private val view: CameraView,
    private val cues: CueTrack? = null,
) : AutoCloseable {
    public constructor(
        flight: Flight,
        anchor: Vec,
        view: CameraView,
    ) : this(flight.duration, flight::sample, null, {}, anchor, view)

    @JvmOverloads
    public constructor(
        cinematic: CompiledCinematic,
        anchor: Vec,
        view: CameraView,
        onArrival: (Arrival) -> Unit = {},
    ) : this(
        cinematic.duration,
        cinematic::sample,
        cinematic.timeline(),
        onArrival,
        anchor,
        view,
    )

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
        ): Playback = Playback(plan.duration, plan::sample, null, {}, anchor, view, track)
    }

    /** Per-viewer target in flight coordinates, before the anchor offset. */
    public var aim: Aim? = null

    private var requested: Long? = null
    private var started: Long? = null
    public var result: Result? = null
        private set

    public fun tick(now: Long) {
        if (result != null) return
        try {
            val start = started
            if (start == null) {
                val first = requested ?: now.also { requested = it }
                if (now - first >= 5_000_000_000L) {
                    finish(Result.FAILED)
                    return
                }
                val pos = position(0.0)
                if (!view.prepare(pos)) return
                view.show(pos)
                started = now
                cues?.advance(0.0)
                timeline?.advanceTo(0.0, onArrival)
            } else {
                val elapsed = (now - start) / 1e9
                var cut = cues?.advance(elapsed) ?: false
                timeline?.advanceTo(elapsed) {
                    cut = cut || it.cut
                    onArrival(it)
                }
                if (result != null) return
                if (cut) view.cut(position(elapsed)) else view.move(position(elapsed))
                view.advance(elapsed.coerceIn(0.0, duration))
                if (cues?.finished(elapsed) ?: (elapsed >= duration)) finish(Result.COMPLETED)
            }
        } catch (e: Exception) {
            finish(Result.FAILED)
            throw e
        }
    }

    private fun position(time: Double): Pos {
        val pose = sample(time, aim)
        val p = pose.position
        val target = pose.lookAt
        return Pos(p.x + anchor.x(), p.y + anchor.y(), p.z + anchor.z())
            .withDirection(Vec(target.x - p.x, target.y - p.y, target.z - p.z))
    }

    private fun finish(reason: Result) {
        if (result != null) return
        result = reason
        view.close()
    }

    public fun skip(): Unit = finish(Result.SKIPPED)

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
) : CameraView {
    public interface Terrain : AutoCloseable {
        public fun ready(position: Pos): Boolean
    }

    private val id = Entity.generateId()
    private var visible = false

    override fun prepare(position: Pos): Boolean = terrain.ready(position)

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

    override fun cut(position: Pos) {
        interpolation(0)
        resumeInterpolation = false
        move(position)
        resumeInterpolation = true
    }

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
