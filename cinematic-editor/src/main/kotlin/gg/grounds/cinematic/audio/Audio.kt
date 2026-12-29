package gg.grounds.cinematic.audio

import gg.grounds.cinematic.core.Vec3
import gg.grounds.cinematic.scene.CompiledCinematic
import gg.grounds.cinematic.scene.PreviewClock
import java.util.Locale
import kotlin.math.floor

/** Independent sound categories. Speech attenuates only music and ambience. */
public enum class AudioBus {
    /** Score. */
    MUSIC,
    /** Background sound. */
    AMBIENCE,
    /** Localized voice. */
    SPEECH,
    /** One-shot or repeating action sound. */
    EFFECT,
}

/**
 * A scene-time interval [start, end). Overlap two clips with opposite ramps for a crossfade.
 *
 * @property asset Logical sound ID passed to the host catalog.
 * @property bus Mixing category.
 * @property start First active second.
 * @property end Exclusive stop time in seconds.
 * @property position Fixed scene-space origin, or listener-relative when both origins are absent.
 * @property actor Role whose feet provide the origin.
 * @property period Repeat interval in seconds. Null plays once.
 * @property offset Initial offset into the sound, in seconds.
 * @property volume Linear gain.
 * @property fadeIn Seconds from silence to nominal gain.
 * @property fadeOut Seconds from nominal gain to silence.
 */
public data class AudioClip(
    val asset: String,
    val bus: AudioBus,
    val start: Double,
    val end: Double,
    val position: Vec3? = null,
    val actor: String? = null,
    val period: Double? = null,
    val offset: Double = 0.0,
    val volume: Double = 1.0,
    val fadeIn: Double = 0.0,
    val fadeOut: Double = 0.0,
) {
    init {
        require(asset.isNotBlank() && start >= 0 && end.isFinite() && end > start)
        require(position == null || actor == null)
        require(
            offset.isFinite() &&
                offset >= 0 &&
                (period == null || period.isFinite() && period > offset && period >= 0.001)
        )
        require(
            volume in 0.0..1.0 && fadeIn >= 0 && fadeOut >= 0 && fadeIn + fadeOut <= end - start
        )
    }
}

/**
 * Optional controls supported by a renderer.
 *
 * @property seek Start at an arbitrary offset.
 * @property gain Change volume during playback, including fades and ducking.
 * @property spatial Move the source while playing.
 */
public data class AudioCapabilities(
    val seek: Boolean = false,
    val gain: Boolean = false,
    val spatial: Boolean = false,
)

/**
 * Resolved sound for one viewer.
 *
 * @property key Playable namespaced event from the catalog.
 * @property bus Output category.
 * @property offset Seconds into this iteration.
 * @property volume Effective gain.
 * @property position Scene-space origin or null for listener-relative playback.
 */
public data class AudioFrame(
    val key: String,
    val bus: AudioBus,
    val offset: Double,
    val volume: Double,
    val position: Vec3?,
)

/** One owned sound. Close stops it. */
public interface AudioVoice : AutoCloseable {
    /** Apply live gain or movement. Offset describes time and does not request another start. */
    public fun update(frame: AudioFrame) {}
}

/** Viewer-local output. Roll back partial acquisition if start throws. */
public interface AudioRenderer {
    /** Stable controls for the lifetime of a track. */
    public val capabilities: AudioCapabilities

    /** Play a single iteration. */
    public fun start(frame: AudioFrame): AudioVoice
}

/**
 * One viewer and scene. The catalog resolves logical IDs using the viewer locale and confirmed pack
 * availability. Return null for missing assets. Only resolved speech triggers ducking. Pause stops
 * voices. Resume and seek rebuild only active intervals. Late frames skip missed repetitions.
 * Without seek support an active interval restarts at zero. Without live gain, ramps and ducking
 * are disabled. Use prepared segments for exact stock-client edits. Close at every scene
 * transition, skip or disconnect. A renderer failure closes all voices.
 *
 * @property plan Scene supplying role trajectories.
 */
public class AudioTrack
@JvmOverloads
constructor(
    public val plan: CompiledCinematic,
    clips: List<AudioClip>,
    locale: Locale,
    catalog: AudioResolver,
    private val renderer: AudioRenderer,
    private val duck: Double = 0.35,
) : AutoCloseable {
    private val roles = plan.stage.actors.associateBy { it.id }
    private val entries = clips.mapNotNull { clip ->
        require(clip.actor == null || clip.actor in roles)
        catalog.resolve(clip.asset, locale)?.takeIf { it.isNotBlank() }?.let { clip to it }
    }

    private data class Playing(val cycle: Double, val voice: AudioVoice, val initial: AudioFrame)

    private val playing = mutableMapOf<Int, Playing>()
    private var last = 0.0
    private var wraps = 0L
    private var closed = false

    init {
        require(duck in 0.0..1.0)
    }

    /** Follow editor loops and silent scrubbing. */
    public fun preview(clock: PreviewClock) {
        val wrapped = wraps != clock.wraps
        wraps = clock.wraps
        frame(clock.seconds, clock.paused, wrapped)
    }

    /** Sample absolute scene time. Set [seek] on a forward discontinuity or a loop wrap. */
    public fun frame(seconds: Double, paused: Boolean = false, seek: Boolean = false) {
        check(!closed)
        require(seconds.isFinite() && seconds >= 0)
        try {
            if (paused || seek || seconds < last) stopAll()
            last = seconds
            if (paused) return
            val caps = renderer.capabilities
            val speech = entries.any { (clip, _) ->
                clip.bus == AudioBus.SPEECH &&
                    clip.volume > 0 &&
                    seconds >= clip.start &&
                    seconds < clip.end
            }
            for ((index, entry) in entries.withIndex()) {
                val (clip, key) = entry
                val elapsed = seconds - clip.start
                val time = elapsed + clip.offset
                val cycle = clip.period?.let { floor(time / it) } ?: 0.0
                val active = elapsed >= 0 && seconds < clip.end && clip.volume > 0
                val old = playing[index]
                if (old != null && (!active || old.cycle != cycle))
                    playing.remove(index)!!.voice.close()
                if (!active) continue
                val voice = playing[index]
                if (voice != null && !caps.gain && !caps.spatial) continue
                var gain = clip.volume
                if (caps.gain) {
                    if (clip.fadeIn > 0) gain *= (elapsed / clip.fadeIn).coerceAtMost(1.0)
                    if (clip.fadeOut > 0)
                        gain *= ((clip.end - seconds) / clip.fadeOut).coerceAtMost(1.0)
                    if (speech && (clip.bus == AudioBus.MUSIC || clip.bus == AudioBus.AMBIENCE))
                        gain *= duck
                }
                val pos =
                    if (voice != null && !caps.spatial) voice.initial.position
                    else
                        clip.actor?.let { roles.getValue(it).root(seconds).position }
                            ?: clip.position
                val offset = if (caps.seek) clip.period?.let { time % it } ?: time else 0.0
                val frame = AudioFrame(key, clip.bus, offset, gain, pos)
                if (voice != null) voice.voice.update(frame)
                else playing[index] = Playing(cycle, renderer.start(frame), frame)
            }
        } catch (e: Exception) {
            try {
                close()
            } catch (cleanup: Exception) {
                if (cleanup !== e) e.addSuppressed(cleanup)
            }
            throw e
        }
    }

    /**
     * Transfer matching active voices to a fresh chapter on the same viewer. Each opening interval
     * claims at most one voice with identical asset, bus, source and resolved event. Close all
     * remaining voices. The receiver owns transferred voices even if cleanup fails.
     */
    public fun handoff(next: AudioTrack) {
        check(!closed && next !== this && !next.closed && next.playing.isEmpty())
        for ((index, entry) in next.entries.withIndex()) {
            val (clip, key) = entry
            if (clip.start != 0.0 || clip.volume == 0.0) continue
            val match =
                playing.keys.firstOrNull { i ->
                    val (old, event) = entries[i]
                    event == key &&
                        old.asset == clip.asset &&
                        old.bus == clip.bus &&
                        old.actor == clip.actor &&
                        old.position == clip.position &&
                        old.period == clip.period
                } ?: continue
            next.playing[index] = playing.remove(match)!!.copy(cycle = 0.0)
        }
        close()
    }

    private fun stopAll() {
        val voices = playing.values.toList()
        playing.clear()
        var failure: Exception? = null
        for (item in voices.asReversed()) try {
            item.voice.close()
        } catch (e: Exception) {
            if (failure == null) failure = e else if (failure !== e) failure.addSuppressed(e)
        }
        failure?.let { throw it }
    }

    /** Release every active sound exactly once. */
    override fun close() {
        if (!closed) {
            closed = true
            stopAll()
        }
    }
}

/**
 * Catalog for a single viewer. Resolve BCP 47 tags from most specific to language, then the default
 * event. Only return keys from [available], including confirmed pack events. Use canonical language
 * tags as variant keys.
 */
public class AudioCatalog(
    defaults: Map<String, String>,
    variants: Map<String, Map<String, String>>,
    available: Set<String>,
) : AudioResolver {
    private val base = defaults.toMap()
    private val localized = variants.mapValues { it.value.toMap() }
    private val keys = available.toSet()

    /** Return the first playable event or null to leave this interval silent. */
    override fun resolve(id: String, locale: Locale): String? {
        val choices = localized[id]
        return listOfNotNull(
                choices?.get(locale.toLanguageTag()),
                choices?.get(locale.language),
                base[id],
            )
            .firstOrNull { it in keys }
    }
}

/** Resolves viewer-local sound keys during track construction without starting a voice. */
public fun interface AudioResolver {
    /** Return a playable event key or null for a silent interval. */
    public fun resolve(id: String, locale: Locale): String?
}
