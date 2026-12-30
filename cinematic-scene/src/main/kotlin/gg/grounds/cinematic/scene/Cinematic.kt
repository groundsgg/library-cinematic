package gg.grounds.cinematic.scene

import gg.grounds.cinematic.actor.AnchorLookup
import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.actor.coordinate
import gg.grounds.cinematic.actor.distance
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.validation.SceneError
import gg.grounds.cinematic.validation.assetId
import gg.grounds.cinematic.validation.failScene
import java.util.Collections
import java.util.function.Function

/**
 * One step in a stored camera path.
 *
 * @property point Eye and target within ±30 million blocks, with a hold up to 600 seconds.
 * @property outgoing Motion at 0.1–100 blocks per second. Fixed durations are unsupported in stored
 *   paths.
 */
public data class PathPoint(val point: Point, val outgoing: Leg = Leg()) {
    init {
        require(outgoing.speed in 0.1..100.0 && outgoing.seconds == null)
        require(point.holdSeconds <= 600)
        for (v in listOf(point.position, point.lookAt)) require(
            listOf(v.x, v.y, v.z).all { kotlin.math.abs(it) <= 30_000_000 }
        )
    }
}

/** Motion shared by shots, built from 2–128 ordered [points]. */
public class CameraPath(points: List<PathPoint>) {
    /** Read-only copy of the path in traversal order. */
    public val points: List<PathPoint> = Collections.unmodifiableList(points.toList())
    /** Precomputed arc lengths and timings reused across playbacks. */
    public val flight: Flight

    init {
        require(points.size in 2..128)
        flight = Flight(points.map { it.point }, points.dropLast(1).map { it.outgoing })
    }

    /** Serializes motion and cuts as a version 1 camera path. */
    public fun toJson(): String = AssetJson.path(this)

    /** Camera path decoding. */
    public companion object {
        /** Validates a camera path document and builds its flight. */
        @JvmStatic public fun fromJson(json: String): CameraPath = AssetJson.readPath(json)
    }
}

/**
 * A single use of a reusable path.
 *
 * @property path Asset ID without extension or directory.
 * @param cues Arrival events by zero-based point index.
 * @property pan Optional shot-local orientation override.
 */
public class Shot
@JvmOverloads
constructor(
    public val path: String,
    cues: Map<Int, Cue> = emptyMap(),
    public val pan: Pan? = null,
) {
    /** Events sorted by zero-based index. JSON stores these as one-based numbers. */
    public val cues: Map<Int, Cue> = Collections.unmodifiableMap(cues.toSortedMap())

    init {
        require(assetId.matches(path))
        require(pan == null || pan.keys.size <= 128)
        require(cues.keys.all { it in 0..127 })
    }
}

/** Sequence definition containing 1–128 shots in playback order. */
public class Cinematic
@JvmOverloads
constructor(
    shots: List<Shot>,
    /** Sequence-wide actor tracks. */
    public val stage: Stage = Stage(),
) {
    /** Snapshot of references and shot-specific presentation. */
    public val shots: List<Shot> = Collections.unmodifiableList(shots.toList())

    init {
        require(shots.size in 1..128)
    }

    /**
     * Resolves each distinct path ID once and precomputes cuts and arrival times.
     *
     * @param resolve Maps a path ID to motion. Resolver exceptions propagate to the caller.
     * @throws IllegalArgumentException for a cue outside its path or a pan longer than its shot.
     */
    public fun compile(resolve: Function<String, CameraPath>): CompiledCinematic {
        val paths = mutableMapOf<String, CameraPath>()
        val clips = shots.mapIndexed { index, shot ->
            val path = paths.getOrPut(shot.path) { resolve.apply(shot.path) }
            if (shot.pan != null && shot.pan.keys.last().seconds > path.flight.duration)
                failScene(
                    SceneError.INVALID_TIME,
                    "$.shots[$index].pan.keys[${shot.pan.keys.lastIndex}].seconds",
                    "Pan exceeds path duration",
                )
            if (shot.cues.keys.any { it !in path.points.indices })
                failScene(
                    SceneError.UNKNOWN_REFERENCE,
                    "$.shots[$index].cues",
                    "Cue outside path ${shot.path}",
                )
            path
        }
        return CompiledCinematic(shots, clips, stage)
    }

    /** Serializes the shots and references without embedding the paths. */
    public fun toJson(): String = AssetJson.sequence(this)

    /** Sequence decoding. */
    public companion object {
        /** Parses the sequence. Call [Cinematic.compile] to validate referenced assets. */
        @JvmStatic public fun fromJson(json: String): Cinematic = AssetJson.readSequence(json)
    }
}

/**
 * A point reached on the absolute sequence clock.
 *
 * @property seconds Elapsed time before the hold.
 * @property shot Zero-based shot index.
 * @property point Zero-based index within that shot.
 * @property cut Snap to this pose without client interpolation.
 * @property cue Event to apply, empty for an unannotated point.
 */
public data class Arrival(
    val seconds: Double,
    val shot: Int,
    val point: Int,
    val cut: Boolean,
    val cue: Cue,
)

/**
 * Immutable playback plan. At a join the new shot owns the pose. Both boundary arrivals are emitted
 * in order so the incoming shot can override the outgoing cue.
 */
public class CompiledCinematic
internal constructor(
    shots: List<Shot>,
    private val paths: List<CameraPath>,
    /** Validated actor tracks. */
    public val stage: Stage,
    private val placement: ScenePlacement? = null,
) {
    private val authored = shots.toList()

    @JvmSynthetic
    /** Place the compiled camera and use the supplied transformed stage. */
    public fun placed(next: Stage, transform: ScenePlacement): CompiledCinematic {
        val combined = placement?.then(transform) ?: transform
        for (path in paths.distinct()) for (node in path.points) {
            val p = node.point
            // Validate destination coordinates while retaining the original arc-length tables.
            val eye = combined.point(p.position)
            val aim = combined.point(p.lookAt)
            require(coordinate(eye) && coordinate(aim) && distance(eye, aim) > 1e-9) {
                "Invalid camera placement"
            }
        }
        return CompiledCinematic(authored, paths, next, combined)
    }

    private val pans = shots.map { it.pan }
    private val starts = DoubleArray(paths.size)
    /** Camera time in seconds including the last shake, excluding caption and overlay tails. */
    public val duration: Double
    /** Immutable arrival events in timeline order, including both sides of each cut. */
    public val arrivals: List<Arrival>
    private val scene: SceneTrack
    /** True when at least one sky or time key is present. */
    public val hasEnvironment: Boolean
        get() = scene.hasEnvironment

    /** Sample the viewer environment at sequence time in seconds without firing markers. */
    public fun environment(seconds: Double): Environment = scene.environment(seconds)

    init {
        var offset = 0.0
        arrivals = buildList {
            paths.forEachIndexed { i, path ->
                starts[i] = offset
                path.flight.arrivals.forEachIndexed { index, time ->
                    val cut = if (index == 0) i > 0 else path.points[index - 1].outgoing.cut
                    add(Arrival(offset + time, i, index, cut, shots[i].cues[index] ?: Cue()))
                }
                val end = offset + path.flight.duration
                require(end.isFinite() && end > offset)
                offset = end
            }
        }
        stage.validate(offset)
        scene = SceneTrack(arrivals)
        duration = maxOf(offset, scene.shakeEnd)
    }

    /** Samples the recorded shot and pan, clamping time to the available poses. */
    public fun sample(seconds: Double): Pose = sample(seconds, null)

    /**
     * Samples with a viewer-specific [aim] using global elapsed seconds. The recorded pan uses
     * shot-local time.
     */
    public fun sample(seconds: Double, aim: Aim?): Pose = sample(seconds, aim, null)

    /** Apply authored tracking before shake. A supplied viewer aim overrides authored focus. */
    public fun sample(seconds: Double, aim: Aim?, lookup: AnchorLookup?): Pose {
        require(seconds.isFinite())
        // At a shared boundary the incoming shot owns the pose. The timeline still delivers
        // both arrivals so the outgoing shot cannot lose its final cue.
        val found = starts.binarySearch(seconds)
        val index = if (found >= 0) found else (found.inv() - 1).coerceAtLeast(0)
        val pan = pans[index]
        val time = seconds.coerceIn(0.0, duration)
        val raw = paths[index].flight.sample(seconds - starts[index], pan)
        // Transform the recorded pan and path together before resolving destination-space anchors.
        val recorded = placement?.pose(raw) ?: raw
        val tracked = stage.look("camera", time, recorded, lookup)
        val target = aim?.target(time, tracked.position)
        val pose =
            if (target == null || distance(target, tracked.position) <= 1e-9) tracked
            else Pose(tracked.position, target)
        return scene.shake(pose, time)
    }

    /** Creates an independent event cursor. Use one per viewer and playback. */
    public fun timeline(): Timeline = Timeline(this)
}
