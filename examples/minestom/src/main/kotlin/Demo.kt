import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.minestom.*
import java.util.concurrent.ConcurrentHashMap
import net.minestom.server.MinecraftServer
import net.minestom.server.command.builder.Command
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.Player
import net.minestom.server.event.entity.EntityDespawnEvent
import net.minestom.server.event.player.*
import net.minestom.server.instance.block.Block
import net.minestom.server.network.packet.server.play.*

// Dedicated demo world only: the player's body stays on the spawn platform.
private class Window(val player: Player) : DisplayCamera.Terrain {
    val world = player.instance!!
    private var center: Pair<Int, Int>? = null
    private var sent = emptySet<Pair<Int, Int>>()

    override fun ready(position: Pos): Boolean {
        val next = position.chunkX() to position.chunkZ()
        if (center == next) return true
        val radius = player.effectiveViewDistance()
        val visible = buildSet {
            for (x in next.first - radius..next.first + radius) for (z in
                next.second - radius..next.second + radius) add(x to z)
        }
        if (visible.any { (x, z) -> world.getChunk(x, z) == null }) return false
        player.sendPacket(UpdateViewPositionPacket(next.first, next.second))
        for ((x, z) in sent - visible) player.sendPacket(UnloadChunkPacket(x, z))
        for ((x, z) in visible - sent) player.sendPacket(world.getChunk(x, z)!!.fullDataPacket)
        center = next
        sent = visible
        return true
    }

    override fun close() {
        if (!player.isOnline || player.instance !== world || center == null) return
        val x = player.position.chunkX()
        val z = player.position.chunkZ()
        player.sendPacket(UpdateViewPositionPacket(x, z))
        for ((cx, cz) in sent) if (
            kotlin.math.abs(cx - x) > player.effectiveViewDistance() ||
                kotlin.math.abs(cz - z) > player.effectiveViewDistance()
        )
            player.sendPacket(UnloadChunkPacket(cx, cz))
        val r = player.effectiveViewDistance()
        for (cx in x - r..x + r) for (cz in z - r..z + r) world
            .getChunk(cx, cz)
            ?.let(player::sendChunk)
    }
}

private fun showcase(): EffectTimeline =
    EffectTimeline(
        EffectTrack(
            Effect.FADE,
            listOf(
                EffectKey(0.0, 1.0),
                EffectKey(3.0, 0.0),
                EffectKey(21.0, 0.0),
                EffectKey(23.5, 1.0),
            ),
        ),
        EffectTrack(
            Effect.LETTERBOX,
            listOf(
                EffectKey(0.0, 0.0),
                EffectKey(3.0, 1.0),
                EffectKey(21.0, 1.0),
                EffectKey(23.5, 0.0),
            ),
        ),
        EffectTrack(
            Effect.VIGNETTE,
            listOf(EffectKey(3.0, 0.0), EffectKey(8.0, 1.0), EffectKey(12.0, 0.0)),
        ),
        EffectTrack(
            Effect.BLOOM,
            listOf(EffectKey(12.0, 0.0), EffectKey(16.0, 1.0), EffectKey(21.0, 0.0)),
        ),
    )

fun main(args: Array<String>) {
    val server = MinecraftServer.init()
    val world = MinecraftServer.getInstanceManager().createInstanceContainer()
    world.setChunkSupplier({ instance, x, z ->
        net.minestom.server.instance.LightingChunk(instance, x, z)
    })
    world.setGenerator { unit ->
        val origin = unit.absoluteStart()
        val x = origin.blockX()
        val z = origin.blockZ()
        unit.modifier().fillHeight(62, 64, Block.STONE_BRICKS)
        unit
            .modifier()
            .fillHeight(64, 65, if ((x + z) % 32 == 0) Block.MOSS_BLOCK else Block.GRASS_BLOCK)
        for (y in 65..76) for (dx in 0..2) for (dz in 0..2) {
            unit
                .modifier()
                .setBlock(
                    x + 8 + dx,
                    y,
                    z + 8 + dz,
                    if (y == 76) Block.SEA_LANTERN
                    else if (x == 256 || x == 0) Block.GOLD_BLOCK else Block.CUT_COPPER,
                )
        }
    }
    world.viewDistance(7)
    for (x in -8..40) for (z in -8..8) world.loadChunk(x, z).join()
    val active = ConcurrentHashMap<Player, Playback>()
    val events = MinecraftServer.getGlobalEventHandler()
    val spawnSlot = java.util.concurrent.atomic.AtomicInteger()
    events.addListener(AsyncPlayerConfigurationEvent::class.java) {
        it.spawningInstance = world
        val offset = (spawnSlot.getAndIncrement() % 4) * 2.0
        it.player.respawnPoint = Pos(0.5 + offset, 65.0, 6.5 - offset, -45f, 0f)
    }
    fun start(
        player: Player,
        long: Boolean,
        effect: String? = null,
        timeline: EffectTimeline? = null,
    ) {
        if (player.instance !== world || !player.isOnline) return
        active.computeIfAbsent(player) {
            player.sendActionBar(net.kyori.adventure.text.Component.empty())
            Playback(
                if (long) DemoRoutes.longFlight() else DemoRoutes.corner(),
                if (long) Vec.ZERO else Vec(0.0, 71.5, 0.0),
                DisplayCamera(
                    player,
                    Window(player),
                    Presentation(
                        effects =
                            listOfNotNull(
                                effect?.let { net.kyori.adventure.key.Key.key("cinematic", it) }
                            )
                    ),
                    timeline = timeline,
                ),
            )
        }
    }
    fun command(name: String, action: (Player) -> Unit) {
        val cmd = Command(name)
        cmd.setDefaultExecutor { sender, _ -> if (sender is Player) action(sender) }
        MinecraftServer.getCommandManager().register(cmd)
    }
    command("cinema") { start(it, false, timeline = showcase()) }
    command("shortflight") { start(it, false) }
    for (effect in listOf("vignette", "noir", "warm")) command(effect) { start(it, false, effect) }
    command("longflight") { start(it, true) }
    command("skip") { active.remove(it)?.skip() }
    events.addListener(PlayerInputEvent::class.java) {
        if (it.hasPressedShiftKey()) active.remove(it.player)?.skip()
    }
    events.addListener(PlayerMoveEvent::class.java) {
        if (active.containsKey(it.player)) it.isCancelled = true
    }
    events.addListener(PlayerDisconnectEvent::class.java) { active.remove(it.player)?.close() }
    events.addListener(EntityDespawnEvent::class.java) {
        (it.entity as? Player)?.let { p -> active.remove(p)?.close() }
    }
    events.addListener(PlayerTickEvent::class.java) { event ->
        val p = event.player
        val playback = active[p] ?: return@addListener
        try {
            if (p.instance !== world) playback.close() else playback.tick(System.nanoTime())
        } finally {
            if (playback.result != null && active.remove(p, playback))
                p.sendActionBar(
                    net.kyori.adventure.text.Component.text("Your flight: ${playback.result}")
                )
        }
    }
    events.addListener(PlayerSpawnEvent::class.java) { event ->
        if (args.isEmpty())
            event.player.sendActionBar(
                net.kyori.adventure.text.Component.text(
                    "Use /shortflight or /longflight. Press Shift to skip."
                )
            )
        if (args.singleOrNull() in listOf("short", "long")) {
            event.player
                .scheduler()
                .buildTask(Runnable { start(event.player, args.single() == "long") })
                .delay(net.minestom.server.timer.TaskSchedule.seconds(6))
                .schedule()
        }
    }
    server.start("127.0.0.1", 25589)
}
