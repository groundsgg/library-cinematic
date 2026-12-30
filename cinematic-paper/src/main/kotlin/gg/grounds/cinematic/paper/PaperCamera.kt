package gg.grounds.cinematic.paper

import gg.grounds.cinematic.core.Pose
import gg.grounds.cinematic.scene.CompiledCinematic
import java.util.UUID
import org.bukkit.*
import org.bukkit.entity.*
import org.bukkit.event.*
import org.bukkit.event.player.*
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.plugin.Plugin
import org.bukkit.scheduler.BukkitTask
import org.bukkit.util.Vector

/** Frame source on the server thread. Time starts when the client tracks the camera. */
public fun interface CameraFeed {
    /** Return the next pose, or null to finish. The first call supplies the spawn position. */
    public fun sample(seconds: Double): Pose?
}

/** One viewer's camera. The terminal state becomes visible before cleanup callbacks run. */
public enum class CameraEnd {
    COMPLETED,
    CANCELLED,
    DISCONNECTED,
    UNAVAILABLE,
    FAILED,
}

/** Cancel on the server thread. Repeated close calls have no effect. */
public interface CameraSession : AutoCloseable {
    /** Null until the session ends. */
    public val result: CameraEnd?
}

internal interface Lens : AutoCloseable {
    fun ready(): Boolean

    fun move(pose: Pose): Boolean
}

internal class Session(
    private val first: Pose,
    private val feed: CameraFeed,
    private val lens: Lens,
    private val release: () -> Unit,
) : CameraSession {
    override var result: CameraEnd? = null
        private set

    private var start: Long? = null
    private var waits = 0

    fun tick(now: Long) {
        if (result != null) return
        try {
            if (!lens.ready()) {
                if (start != null || ++waits >= 40) end(CameraEnd.UNAVAILABLE)
                return
            }
            val origin = start
            val frame =
                if (origin == null) {
                    start = now
                    first
                } else feed.sample((now - origin) / 1e9)
            if (result != null) return
            if (frame == null) end(CameraEnd.COMPLETED)
            else if (!lens.move(frame)) end(CameraEnd.UNAVAILABLE)
        } catch (failure: Exception) {
            try {
                end(CameraEnd.FAILED)
            } catch (cleanup: Exception) {
                failure.addSuppressed(cleanup)
            }
            throw failure
        }
    }

    fun end(reason: CameraEnd) {
        if (result != null) return
        result = reason
        try {
            release()
        } finally {
            lens.close()
        }
    }

    override fun close() = end(CameraEnd.CANCELLED)
}

/**
 * Viewer-private camera driver for Mojang-mapped Paper. Create once per plugin and close on the
 * main thread. A replacement cancels the previous flight. No server game mode or player position is
 * changed. The route must stay in the viewer's tracked terrain.
 */
public class PaperCamera(private val plugin: Plugin) : Listener, AutoCloseable {
    private val sessions = mutableMapOf<UUID, Session>()
    private var closed = false

    init {
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    /** Play a single camera plan. Use a custom feed for authored branches or actor anchors. */
    public fun play(player: Player, plan: CompiledCinematic): CameraSession {
        var complete = false
        return play(
            player,
            CameraFeed { seconds ->
                if (complete) null
                else {
                    complete = seconds >= plan.duration
                    plan.sample(seconds.coerceAtMost(plan.duration))
                }
            },
        )
    }

    /** Open a private display. Reject missing connections and unavailable spawn terrain. */
    public fun play(player: Player, feed: CameraFeed): CameraSession {
        check(!closed && player.isOnline && Bukkit.isPrimaryThread())
        val id = player.uniqueId
        val initial = requireNotNull(feed.sample(0.0))
        sessions[id]?.close()
        val lens = DisplayLens(plugin, player, initial)
        var task: BukkitTask? = null
        val session =
            Session(initial, feed, lens) {
                sessions.remove(id)
                task?.cancel()
            }
        sessions[id] = session
        try {
            task =
                plugin.server.scheduler.runTaskTimer(
                    plugin,
                    Runnable { session.tick(System.nanoTime()) },
                    1L,
                    1L,
                )
        } catch (failure: Exception) {
            session.end(CameraEnd.FAILED)
            throw failure
        }
        return session
    }

    /** Release the connection's display before a new login. */
    @EventHandler
    public fun quit(event: PlayerQuitEvent) {
        sessions[event.player.uniqueId]?.end(CameraEnd.DISCONNECTED)
    }

    /** The next dimension does not track displays in the previous one. */
    @EventHandler
    public fun changeWorld(event: PlayerChangedWorldEvent) {
        sessions[event.player.uniqueId]?.close()
    }

    /** Remove active views before the owning plugin unloads. */
    @EventHandler
    public fun disable(event: PluginDisableEvent) {
        if (event.plugin === plugin) close()
    }

    /** Cancel every remaining session, unregister listeners and reject future plays. */
    override fun close() {
        if (closed) return
        closed = true
        HandlerList.unregisterAll(this)
        var failure: Exception? = null
        for (session in sessions.values.toList()) try {
            session.close()
        } catch (error: Exception) {
            if (failure == null) failure = error else failure.addSuppressed(error)
        }
        failure?.let { throw it }
    }
}

private class DisplayLens(plugin: Plugin, private val viewer: Player, first: Pose) : Lens {
    private val world = viewer.world

    private fun location(pose: Pose): Location {
        val p = pose.position
        val to = pose.lookAt
        return Location(world, p.x, p.y, p.z)
            .setDirection(Vector(to.x - p.x, to.y - p.y, to.z - p.z))
    }

    private fun sent(at: Location) =
        viewer.isChunkSent(Chunk.getChunkKey(at.blockX shr 4, at.blockZ shr 4))

    private val packets = PaperPerspective(viewer)
    private val display: BlockDisplay
    private var attached = false

    init {
        val spawn = location(first)
        require(sent(spawn)) { "Camera start is outside the viewer's sent chunks" }
        display =
            world.spawn(spawn, BlockDisplay::class.java) {
                it.isVisibleByDefault = false
                it.isPersistent = false
                it.teleportDuration = 1
            }
        try {
            viewer.showEntity(plugin, display)
        } catch (error: Exception) {
            display.remove()
            throw error
        }
    }

    override fun ready() =
        viewer.isOnline && viewer.world === world && display.isValid && display.isTrackedBy(viewer)

    override fun move(pose: Pose): Boolean {
        val target = location(pose)
        if (!sent(target)) return false
        if (!attached) {
            attached = true
            packets.focus(display)
        }
        return display.teleport(target)
    }

    override fun close() {
        try {
            packets.close()
        } finally {
            display.remove()
        }
    }
}
