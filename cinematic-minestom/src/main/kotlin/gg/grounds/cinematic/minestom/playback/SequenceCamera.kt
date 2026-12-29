package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.scene.CueOutput
import gg.grounds.cinematic.scene.Environment
import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound
import net.kyori.adventure.text.Component
import net.minestom.server.entity.Player
import net.minestom.server.instance.Weather
import net.minestom.server.network.packet.server.play.SetTimePacket

internal class SequenceCamera(private val player: Player, private val camera: DisplayCamera) :
    BoundCameraView by camera, CueOutput, SceneView {
    private var clockOwned = false
    private var weatherOwned = false

    override fun environment(state: Environment) {
        val world = player.instance ?: return
        // Preserve the server game age and other dimension clocks. The client should hold
        // this exact frame until the next sample, including when playback is paused.
        if (state.timeOfDay == null && clockOwned) {
            player.sendPacket(world.createTimePacket())
            clockOwned = false
        }
        if (state.rain == null && weatherOwned) {
            player.sendPackets(world.weather.createWeatherPackets())
            weatherOwned = false
        }
        state.timeOfDay?.let { time ->
            val base = world.createTimePacket()
            val clock = world.defaultClock()?.clock() ?: return@let
            val ticks = time.toLong()
            val frame =
                SetTimePacket.ClockState(
                    ticks,
                    (time - ticks).toFloat().coerceAtMost(0.99999994f),
                    0f,
                )
            clockOwned = true
            player.sendPacket(SetTimePacket(base.gameTime(), base.clocks() + (clock to frame)))
        }
        state.rain?.let { rain ->
            weatherOwned = true
            player.sendPackets(Weather(rain, checkNotNull(state.thunder)).createWeatherPackets())
        }
    }

    private var captioned = false
    private val sounds = mutableSetOf<Sound>()

    override fun caption(text: String) {
        captioned = true
        player.sendActionBar(Component.text(text))
    }

    override fun sound(key: String) {
        val sound = Sound.sound(Key.key("minecraft", key), Sound.Source.PLAYER, 0.65f, 1f)
        sounds.add(sound)
        player.playSound(sound, Sound.Emitter.self())
    }

    override fun effects(names: List<String>) = camera.cueEffects(names)

    override fun close() {
        try {
            if (player.isOnline) {
                // Restore current world state, since it can change during a long shot.
                player.instance?.let { world ->
                    if (clockOwned) player.sendPacket(world.createTimePacket())
                    if (weatherOwned) player.sendPackets(world.weather.createWeatherPackets())
                }
                if (captioned) player.sendActionBar(Component.empty())
                sounds.forEach { player.stopSound(it.asStop()) }
            }
        } finally {
            camera.close()
        }
    }
}
