package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.core.Effect
import gg.grounds.cinematic.core.EffectTimeline
import java.util.function.Supplier
import kotlin.math.roundToInt
import net.kyori.adventure.key.Key
import net.minestom.server.entity.GameMode
import net.minestom.server.entity.Player
import net.minestom.server.network.packet.server.common.PostEffectsPacket
import net.minestom.server.network.packet.server.play.*

/**
 * Only use pack-specific effects after confirming that the viewer loaded the pack. Supply the
 * host's current underlying effect list for restoration.
 */
public class Presentation
@JvmOverloads
constructor(
    private val cleanView: Boolean = true,
    effects: List<Key> = emptyList(),
    private val underlyingEffects: Supplier<List<Key>> = Supplier { emptyList() },
) {
    private val packet = if (effects.isEmpty()) null else PostEffectsPacket(effects)

    @get:JvmSynthetic internal val baseEffects = packet?.postEffects() ?: emptyList()

    @JvmSynthetic
    internal fun effectsAt(timeline: EffectTimeline, seconds: Double): List<Key> = buildList {
        addAll(baseEffects)
        for (effect in Effect.entries) {
            val level = (timeline.sample(effect, seconds) * 20).roundToInt()
            if (level > 0) add(Key.key("cinematic", effect.name.lowercase() + "_" + level))
        }
    }

    @JvmSynthetic
    internal fun enter(player: Player) {
        if (cleanView) mode(player, GameMode.SPECTATOR)
        if (packet != null) player.sendPacket(packet)
    }

    @JvmSynthetic
    internal fun leave(player: Player, applied: Boolean) {
        if (!player.isOnline) return
        if (cleanView) {
            mode(player, player.gameMode)
            var flags = 0
            if (player.isInvulnerable)
                flags = flags or PlayerAbilitiesPacket.FLAG_INVULNERABLE.toInt()
            if (player.isFlying) flags = flags or PlayerAbilitiesPacket.FLAG_FLYING.toInt()
            if (player.isAllowFlying)
                flags = flags or PlayerAbilitiesPacket.FLAG_ALLOW_FLYING.toInt()
            if (player.isInstantBreak)
                flags = flags or PlayerAbilitiesPacket.FLAG_INSTANT_BREAK.toInt()
            player.sendPacket(
                PlayerAbilitiesPacket(flags.toByte(), player.flyingSpeed, player.fieldViewModifier)
            )
        }
        if (packet != null || applied) player.sendPacket(PostEffectsPacket(underlyingEffects.get()))
    }

    private fun mode(player: Player, mode: GameMode) {
        player.sendPacket(
            ChangeGameStatePacket(
                ChangeGameStatePacket.Reason.CHANGE_GAMEMODE,
                mode.ordinal.toFloat(),
            )
        )
        player.sendPacket(
            PlayerInfoUpdatePacket(
                PlayerInfoUpdatePacket.Action.UPDATE_GAME_MODE,
                PlayerInfoUpdatePacket.Entry(
                    player.uuid,
                    player.username,
                    emptyList(),
                    false,
                    0,
                    mode,
                    null,
                    null,
                    0,
                    false,
                ),
            )
        )
    }
}
