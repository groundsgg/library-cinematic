package gg.grounds.cinematic.minestom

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
    private val underlyingEffects: () -> List<Key> = { emptyList() },
) {
    private val packet = if (effects.isEmpty()) null else PostEffectsPacket(effects)

    internal fun enter(player: Player) {
        if (cleanView) mode(player, GameMode.SPECTATOR)
        if (packet != null) player.sendPacket(packet)
    }

    internal fun leave(player: Player) {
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
        if (packet != null) player.sendPacket(PostEffectsPacket(underlyingEffects()))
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
