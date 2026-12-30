package gg.grounds.cinematic.paper

import org.bukkit.entity.Entity
import org.bukkit.entity.Player

// Resolve both directions before spawning anything. Paper's spectator target API would move
// the real player and change server-side spectator state.
/**
 * Low-level client camera for a host that drives its own display, seeks or editor timeline. The
 * host owns the display and must close this perspective before removing it. Use [PaperCamera] for
 * automatic display management. Calls must run on the server thread.
 */
public class PaperPerspective(private val player: Player) : AutoCloseable {
    private var attached = false
    private var closed = false

    private fun Entity.handle() = javaClass.getMethod("getHandle").invoke(this)

    private val owner = player.handle()
    private val channel = owner.javaClass.getField("connection").get(owner)
    private val write =
        channel.javaClass.getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"))
    private val abilities = owner.javaClass.getMethod("onUpdateAbilities")
    private val camera =
        Class.forName("net.minecraft.network.protocol.game.ClientboundSetCameraPacket")
            .getConstructor(Class.forName("net.minecraft.world.entity.Entity"))
    private val event =
        Class.forName("net.minecraft.network.protocol.game.ClientboundGameEventPacket")
    private val gameMode = event.getField("CHANGE_GAME_MODE").get(null)
    private val update = event.getConstructor(gameMode.javaClass, java.lang.Float.TYPE)

    private fun mode(value: Float) {
        write.invoke(channel, update.newInstance(gameMode, value))
    }

    /** Attach once to a valid, tracked target. No server-side spectator teleport is performed. */
    public fun focus(target: Entity) {
        check(!closed && !attached && player.isOnline)
        require(target.isValid && target.world === player.world && target.isTrackedBy(player))
        val packet = camera.newInstance(target.handle())
        attached = true
        try {
            mode(3f)
            write.invoke(channel, packet)
        } catch (error: Exception) {
            try {
                close()
            } catch (cleanup: Exception) {
                error.addSuppressed(cleanup)
            }
            throw error
        }
    }

    /** Restore the current server game mode and camera once if the connection is still live. */
    @Suppress("DEPRECATION")
    override fun close() {
        if (closed) return
        closed = true
        if (!attached || !player.isOnline) return
        try {
            write.invoke(channel, camera.newInstance(owner))
        } finally {
            mode(player.gameMode.value.toFloat())
            abilities.invoke(owner)
        }
    }
}
