package gg.grounds.cinematic.minestom

import gg.grounds.cinematic.editor.CueOutput
import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound
import net.kyori.adventure.text.Component
import net.minestom.server.entity.Player

internal class SequenceCamera(private val player: Player, private val camera: DisplayCamera) :
    BoundCameraView by camera, CueOutput {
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
                if (captioned) player.sendActionBar(Component.empty())
                sounds.forEach { player.stopSound(it.asStop()) }
            }
        } finally {
            camera.close()
        }
    }
}
