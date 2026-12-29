import gg.grounds.cinematic.core.EffectKey
import gg.grounds.cinematic.core.Pose
import gg.grounds.cinematic.visual.VisualChannel
import gg.grounds.cinematic.visual.VisualEffect
import gg.grounds.cinematic.visual.VisualLayer
import gg.grounds.cinematic.visual.VisualLease
import gg.grounds.cinematic.visual.VisualPreset
import gg.grounds.cinematic.visual.VisualRegistry
import gg.grounds.cinematic.visual.VisualSession
import kotlin.math.roundToInt
import net.kyori.adventure.key.Key
import net.minestom.server.entity.Player
import net.minestom.server.network.packet.server.common.PostEffectsPacket
import net.minestom.server.network.packet.server.play.ParticlePacket
import net.minestom.server.particle.Particle

private val edge = VisualEffect(VisualChannel.PACK, "cinematic:vignette")
private val sparks = VisualEffect(VisualChannel.PARTICLE, "demo:sparks")
private val entrance =
    VisualPreset(
        VisualLayer(
            edge,
            listOf(
                EffectKey(0.0, 0.0),
                EffectKey(2.0, 0.9),
                EffectKey(6.0, 0.9),
                EffectKey(9.0, 0.0),
            ),
            listOf(sparks),
        )
    )

/** The standalone preview owns an empty effect stack. Only opt in after loading the demo pack. */
internal fun marketEffects(player: Player, packed: Boolean): VisualSession {
    val registry = VisualRegistry(packed)
    registry.register(edge) {
        object : VisualLease {
            var last = 0

            fun set(level: Int) {
                if (last == level || !player.isOnline) return
                val keys =
                    if (level == 0) emptyList() else listOf(Key.key("cinematic", "vignette_$level"))
                player.sendPacket(PostEffectsPacket(keys))
                last = level
            }

            override fun render(seconds: Double, intensity: Double, pose: Pose): Pose {
                set((20 * intensity).roundToInt())
                return pose
            }

            override fun close() {
                set(0)
            }
        }
    }
    registry.register(sparks) {
        object : VisualLease {
            var previous = -1

            override fun render(seconds: Double, intensity: Double, pose: Pose): Pose {
                val step = (seconds * 5).toInt()
                if (step != previous && intensity > 0) {
                    player.sendPacket(
                        ParticlePacket(
                            Particle.END_ROD,
                            36.5,
                            66.6,
                            31.0,
                            1.3f,
                            .6f,
                            .2f,
                            .01f,
                            (intensity * 6).roundToInt().coerceAtLeast(1),
                        )
                    )
                }
                previous = step
                return pose
            }

            override fun close() {}
        }
    }
    return entrance.open(registry)
}
