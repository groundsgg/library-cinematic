package gg.grounds.cinematic.editor

import gg.grounds.cinematic.core.*
import java.util.Collections

internal val assetId = Regex("[a-z0-9_-]{1,48}")

/** Spatial data and outgoing camera motion only. */
data class PathPoint(val point: Point, val outgoing: Leg = Leg()) {
    init {
        require(outgoing.speed in 0.1..100.0 && outgoing.seconds == null)
        require(point.holdSeconds <= 600)
        for (v in listOf(point.position, point.lookAt)) require(
            listOf(v.x, v.y, v.z).all { kotlin.math.abs(it) <= 30_000_000 }
        )
    }
}

class CameraPath(points: List<PathPoint>) {
    val points: List<PathPoint> = Collections.unmodifiableList(points.toList())
    val flight: Flight

    init {
        require(points.size in 2..128)
        flight = Flight(points.map { it.point }, points.dropLast(1).map { it.outgoing })
    }

    fun toJson(): String = AssetJson.path(this)

    companion object {
        @JvmStatic fun fromJson(json: String): CameraPath = AssetJson.readPath(json)
    }
}

/** A path can occur multiple times with different cues. Point indices are zero-based. */
class Shot
@JvmOverloads
constructor(val path: String, cues: Map<Int, Cue> = emptyMap(), val pan: Pan? = null) {
    val cues: Map<Int, Cue> = Collections.unmodifiableMap(cues.toSortedMap())

    init {
        require(assetId.matches(path))
        require(pan == null || pan.keys.size <= 128)
        require(cues.keys.all { it in 0..127 })
    }
}

class Cinematic(shots: List<Shot>) {
    val shots: List<Shot> = Collections.unmodifiableList(shots.toList())

    init {
        require(shots.size in 1..128)
    }

    fun compile(resolve: (String) -> CameraPath): CompiledCinematic {
        val paths = mutableMapOf<String, CameraPath>()
        val clips = shots.map { shot ->
            val path = paths.getOrPut(shot.path) { resolve(shot.path) }
            require(shot.pan == null || shot.pan.keys.last().seconds <= path.flight.duration) {
                "Pan exceeds path duration"
            }
            require(shot.cues.keys.all { it in path.points.indices }) {
                "Cue outside path ${shot.path}"
            }
            path
        }
        return CompiledCinematic(shots, clips)
    }

    fun toJson(): String = AssetJson.sequence(this)

    companion object {
        @JvmStatic fun fromJson(json: String): Cinematic = AssetJson.readSequence(json)
    }
}

data class Arrival(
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
class CompiledCinematic
internal constructor(shots: List<Shot>, private val paths: List<CameraPath>) {
    private val pans = shots.map { it.pan }
    private val starts = DoubleArray(paths.size)
    val duration: Double
    internal val arrivals: List<Arrival>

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
        duration = offset
    }

    fun sample(seconds: Double): Pose = sample(seconds, null)

    fun sample(seconds: Double, aim: Aim?): Pose {
        require(seconds.isFinite())
        val found = starts.binarySearch(seconds)
        val index = if (found >= 0) found else (found.inv() - 1).coerceAtLeast(0)
        val pan = pans[index]
        val focus =
            if (aim == null) pan
            else
                Aim { local, position ->
                    aim.target(seconds.coerceIn(0.0, duration), position)?.takeUnless {
                        it == position
                    } ?: pan?.target(local, position)
                }
        return paths[index].flight.sample(seconds - starts[index], focus)
    }

    fun timeline() = Timeline(this)
}
