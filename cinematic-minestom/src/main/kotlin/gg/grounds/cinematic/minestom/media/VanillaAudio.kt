package gg.grounds.cinematic.minestom.media

import gg.grounds.cinematic.audio.AudioBus
import gg.grounds.cinematic.audio.AudioCapabilities
import gg.grounds.cinematic.audio.AudioFrame
import gg.grounds.cinematic.audio.AudioRenderer
import gg.grounds.cinematic.audio.AudioVoice
import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.Player

/**
 * Stock client adapter. Use unique event keys per overlapping voice and reserve them for this
 * viewer. Minecraft stops all instances of a key in its category. Positions are sampled at onset.
 * There is no live gain, sample seeking or time stretching. Use short prepared segments when
 * following actors or changing playback rate. Supply only events available on the client.
 */
public class VanillaAudio(private val player: Player, private val anchor: Vec) : AudioRenderer {
    /** Only start and stop are available on a stock client. */
    override val capabilities: AudioCapabilities = AudioCapabilities()

    /** Start at the listener or the anchored world position. */
    override fun start(frame: AudioFrame): AudioVoice {
        val category =
            when (frame.bus) {
                AudioBus.MUSIC -> Sound.Source.MUSIC
                AudioBus.AMBIENCE -> Sound.Source.AMBIENT
                AudioBus.SPEECH -> Sound.Source.VOICE
                AudioBus.EFFECT -> Sound.Source.PLAYER
            }
        val sound = Sound.sound(Key.key(frame.key), category, frame.volume.toFloat(), 1f)
        val p = frame.position
        if (p == null) player.playSound(sound, Sound.Emitter.self())
        else player.playSound(sound, p.x + anchor.x(), p.y + anchor.y(), p.z + anchor.z())
        return object : AudioVoice {
            override fun close() {
                if (player.isOnline) player.stopSound(sound.asStop())
            }
        }
    }
}
