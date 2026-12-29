import gg.grounds.cinematic.actor.ActorSource
import gg.grounds.cinematic.asset.CinematicFiles
import gg.grounds.cinematic.asset.SceneStore
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.dialogue.ReplyKind
import gg.grounds.cinematic.minestom.editor.CameraEditor
import gg.grounds.cinematic.minestom.playback.DisplayCamera
import gg.grounds.cinematic.minestom.playback.Playback
import gg.grounds.cinematic.minestom.playback.Presentation
import gg.grounds.cinematic.story.DecisionEnd
import gg.grounds.cinematic.story.DecisionRule
import gg.grounds.cinematic.template.SceneActor
import gg.grounds.cinematic.template.TemplateBindings
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import net.minestom.server.MinecraftServer
import net.minestom.server.command.builder.Command
import net.minestom.server.command.builder.arguments.ArgumentType
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.Player
import net.minestom.server.event.entity.EntityDespawnEvent
import net.minestom.server.event.player.*
import net.minestom.server.instance.block.Block
import net.minestom.server.network.packet.server.play.*

// Dedicated demo world only: the player's body stays on the spawn platform.
internal class Window(val player: Player) : DisplayCamera.Terrain {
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
    val radius = 7
    world.viewDistance(radius)
    // Minestom adds one chunk to effectiveViewDistance. The market starts in chunk Z=2.
    val window = radius + 1
    for (x in -window..40) for (z in -window..(2 + window)) world.loadChunk(x, z).join()
    buildMarket(world)
    val active = ConcurrentHashMap<Player, Playback>()
    val events = MinecraftServer.getGlobalEventHandler()
    val spawnSlot = java.util.concurrent.atomic.AtomicInteger()
    events.addListener(AsyncPlayerConfigurationEvent::class.java) {
        it.spawningInstance = world
        val offset = (spawnSlot.getAndIncrement() % 4) * 2.0
        it.player.respawnPoint = Pos(0.5 + offset, 65.0, 6.5 - offset, -45f, 0f)
    }
    lateinit var team: TeamDemo
    fun start(
        player: Player,
        long: Boolean,
        effect: String? = null,
    ) {
        if (player.instance !== world || !player.isOnline || team.joined(player)) return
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
                ),
            )
        }
    }
    val editor =
        CameraEditor(
            java.nio.file.Path.of("cinematics"),
            { it.instance === world },
            { active.containsKey(it) || team.joined(it) },
        ) { player, flight ->
            active.computeIfAbsent(player) {
                Playback(flight, Vec.ZERO, DisplayCamera(player, Window(player)))
            }
        }
    editor.previewDraft =
        java.util.function.BiConsumer { player, draft ->
            active.computeIfAbsent(player) {
                Playback.sequence(draft.compile(), Vec.ZERO, player, Window(player))
            }
        }
    team = TeamDemo({ it.isOnline && it.instance === world && !active.containsKey(it) }, editor)
    MinecraftServer.getCommandManager().register(team)
    MinecraftServer.getCommandManager().register(editor)
    events.addListener(PlayerPacketEvent::class.java, editor::packet)
    events.addListener(PlayerCustomClickEvent::class.java, editor::click)
    fun command(name: String, action: (Player) -> Unit) {
        val cmd = Command(name)
        cmd.setDefaultExecutor { sender, _ -> if (sender is Player) action(sender) }
        MinecraftServer.getCommandManager().register(cmd)
    }
    val directory = Path.of(System.getProperty("cinematic.assets", "cinematics"))
    val assets = CinematicFiles(directory)
    val scenes = SceneStore(directory.resolve("scenes"))
    val sequence = Command("sequence")
    val name = ArgumentType.Word("id")
    val pack = ArgumentType.Literal("pack")
    sequence.setDefaultExecutor { sender, _ -> sender.sendMessage("Use /sequence <id> [pack].") }
    val conversations = ConcurrentHashMap<Player, MarketDialogue>()
    fun playSequence(
        p: Player,
        id: String,
        packed: Boolean,
        story: Boolean = false,
        previewPack: Boolean? = null,
    ) {
        if (p.instance !== world || !p.isOnline || active.containsKey(p) || team.joined(p)) return
        val document =
            if (story || previewPack != null) {
                val result = scenes.load(id)
                result.problem?.let {
                    p.sendMessage("Check your scene at ${it.path} (${it.code}).")
                    return
                }
                checkNotNull(result.document)
            } else null
        if (
            document != null &&
                document.chapters.values.any { chapter ->
                    chapter.rule != DecisionRule.INDIVIDUAL ||
                        chapter.branches.keys.any { it !in setOf("gate", "square") }
                }
        ) {
            p.sendMessage("Your scene requires different decision controls.")
            return
        }
        val bound = document?.let { scene ->
            val pivot = scene.template?.origin
            val question = scene.chapters.getValue(id).dialogue.lastOrNull()?.text
            if (pivot == null || question == null) {
                p.sendMessage("Check the template and question in your market scene.")
                return
            }
            try {
                scene.instantiate(
                    pivot,
                    0.0,
                    TemplateBindings()
                        .actor("host", SceneActor(ActorSource.MODEL, "guard"))
                        .text("question", question)
                        .position("door", pivot),
                )
            } catch (_: IllegalArgumentException) {
                p.sendMessage("Check the role and input names in your market template.")
                return
            }
        }
        val plan =
            bound?.chapters?.getValue(id)?.plan
                ?: try {
                    assets.load(id)
                } catch (_: IllegalArgumentException) {
                    p.sendMessage("Check the sequence name, paths and cue points.")
                    return
                } catch (_: IOException) {
                    p.sendMessage("Your sequence could not be read. Check the asset files.")
                    return
                }
        if (
            (bound?.graph?.scenes?.values?.map { it.plan } ?: listOf(plan)).any { part ->
                part.stage.actors.any { it.source != ActorSource.MODEL || it.reference != "guard" }
            }
        ) {
            p.sendMessage("Your sequence requires a different actor provider.")
            return
        }
        val registry = marketEffects(p, previewPack ?: packed)
        document?.checkVisuals(registry)?.let {
            p.sendMessage("Your client cannot render the effect at ${it.path}.")
            return
        }
        active.computeIfAbsent(p) {
            p.sendActionBar(net.kyori.adventure.text.Component.empty())
            Playback.sequence(plan, Vec.ZERO, p, Window(p), packed)
                .bindActors(
                    { role ->
                        require(role.source == ActorSource.MODEL && role.reference == "guard")
                        MarketGuard(p)
                    },
                    { _, _, _ ->
                        p.position.let {
                            gg.grounds.cinematic.core.Vec3(it.x(), it.y() + p.eyeHeight, it.z())
                        }
                    },
                )
                .also { playback ->
                    if (bound != null)
                        playback.bindVisuals {
                            bound.visuals.getValue(playback.currentScene ?: id).open(registry)
                        }
                    if (story && bound != null) {
                        val adapter = MarketDialogue(p)
                        fun track(chapter: String) =
                            adapter.track(
                                bound.graph.scenes.getValue(chapter).plan,
                                bound.chapters.getValue(chapter).dialogue,
                            ) { reply ->
                                if (reply.kind == ReplyKind.TIMEOUT)
                                    playback.decide(DecisionEnd.TIMEOUT)
                                else reply.answer?.let(playback::choose)
                            }
                        playback.bindStory(bound.graph, ::track)
                        playback.bindAudio {
                            marketSounds(
                                p,
                                it,
                                bound.chapters.getValue(playback.currentScene ?: id).audio,
                            )
                        }
                        playback.bindDialogue(track(id))
                        conversations[p] = adapter
                        playback.completion.whenComplete { _, _ ->
                            conversations.remove(p, adapter)
                        }
                    }
                }
        }
    }
    for (name in listOf("bakery", "smith")) command(name) { p ->
        if (p.instance === world && p.isOnline && !team.joined(p))
            active.computeIfAbsent(p) { MarketTemplate.play(p, Window(p), name == "bakery") }
    }
    command("story") { playSequence(it, "market", false, true) }
    command("effects") { playSequence(it, "market", false, previewPack = false) }
    command("effectspack") { playSequence(it, "market", false, previewPack = true) }
    command("gate") { conversations[it]?.answer("gate") }
    command("square") { conversations[it]?.answer("square") }
    command("cancel") { conversations[it]?.cancel() }
    sequence.addSyntax(
        { sender, ctx -> if (sender is Player) playSequence(sender, ctx.get(name), false) },
        name,
    )
    sequence.addSyntax(
        { sender, ctx -> if (sender is Player) playSequence(sender, ctx.get(name), true) },
        name,
        pack,
    )
    MinecraftServer.getCommandManager().register(sequence)
    command("cinema") { start(it, false, "showcase") }
    command("shortflight") { start(it, false) }
    for (effect in listOf("vignette", "noir", "warm")) command(effect) { start(it, false, effect) }
    command("longflight") { start(it, true) }
    command("pause") { active[it]?.pause() }
    command("resume") { active[it]?.resume() }
    command("slow") { active[it]?.speed = 0.5 }
    command("normal") { active[it]?.speed = 1.0 }
    command("fast") { active[it]?.speed = 2.0 }
    command("stopflight") { active.remove(it)?.stop() }
    command("skip") { if (team.watching(it)) team.leave(it) else active.remove(it)?.skip() }
    events.addListener(PlayerInputEvent::class.java) {
        if (it.hasPressedShiftKey()) {
            if (team.watching(it.player)) team.leave(it.player)
            else active.remove(it.player)?.skip()
        }
    }
    events.addListener(PlayerMoveEvent::class.java) {
        if (active.containsKey(it.player) || team.watching(it.player)) it.isCancelled = true
    }
    events.addListener(PlayerDisconnectEvent::class.java) {
        team.leave(it.player)
        editor.forget(it.player)
        active.remove(it.player)?.close()
    }
    events.addListener(EntityDespawnEvent::class.java) {
        (it.entity as? Player)?.let { p ->
            team.leave(p)
            editor.forget(p)
            active.remove(p)?.close()
        }
    }
    events.addListener(PlayerTickEvent::class.java) { event ->
        val p = event.player
        team.tick(p)
        editor.tick(p)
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
        event.player.isAllowFlying = true
        if (args.isEmpty()) editor.enter(event.player)
        if (args.isEmpty())
            event.player.sendActionBar(
                net.kyori.adventure.text.Component.text(
                    "Use /cine to edit or /cinema to watch. Press Shift to skip."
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
    server.start("127.0.0.1", System.getProperty("cinematic.port", "25589").toInt())
}
