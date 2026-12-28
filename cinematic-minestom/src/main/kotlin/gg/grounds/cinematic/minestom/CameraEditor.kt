package gg.grounds.cinematic.minestom

import gg.grounds.cinematic.core.*
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.TextColor
import net.minestom.server.command.builder.Command
import net.minestom.server.command.builder.arguments.ArgumentType
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.Player
import net.minestom.server.network.packet.server.play.ParticlePacket
import net.minestom.server.particle.Particle

private fun Vec3.vec() = Vec(x, y, z)

private fun net.minestom.server.coordinate.Point.core() = Vec3(x(), y(), z())

private class Overlay(draft: CameraDraft) {
    private val markers = mutableListOf<ParticlePacket>()
    private val path = mutableListOf<ParticlePacket>()

    init {
        fun dot(pos: Vec, color: Int, size: Float) =
            ParticlePacket(
                Particle.DUST.withColor(TextColor.color(color)).withScale(size),
                pos,
                Vec.ZERO,
                0f,
                1,
            )
        for (node in draft.nodes) {
            val pos = node.point.position.vec()
            markers += dot(pos, 0xffbb33, 1.0f)
            val direction = node.point.lookAt.vec().sub(pos).normalize()
            for (i in 1..4) markers += dot(pos.add(direction.mul(i * 0.35)), 0xff62ac, 0.8f)
        }
        val vertices = draft.flight?.polyline(0.05).orEmpty()
        for ((a, b) in vertices.zipWithNext()) {
            val start = a.vec()
            val delta = b.vec().sub(start)
            val steps = ceil(delta.length() / 0.4).toInt().coerceAtLeast(1)
            require(path.size + steps <= 8192) { "Shorten your route to about 3,000 blocks." }
            for (i in 0 until steps) path +=
                dot(start.add(delta.mul(i.toDouble() / steps)), 0x38e8ff, 0.75f)
        }
    }

    fun draw(player: Player) {
        val pos = player.position
        var left = 256
        for (group in listOf(markers, path)) for (dot in group) {
            if (pos.distanceSquared(dot.x(), dot.y(), dot.z()) > 32 * 32) continue
            player.sendPacket(dot)
            if (--left == 0) return
        }
    }
}

internal class EditorSession(private val files: DraftFiles) {
    var draft = CameraDraft()
        private set

    private var previous: CameraDraft? = null
    private var overlay = Overlay(draft)
    private var visible = true
    private var ticks = 0

    fun tick(player: Player) {
        if (visible && ticks++ % 5 == 0) overlay.draw(player)
    }

    private fun replace(next: CameraDraft) {
        val preview = Overlay(next)
        previous = draft
        draft = next
        overlay = preview
        visible = true
    }

    fun edit(args: List<String>, capture: () -> Point): String {
        val op = args.first()
        val nodes = draft.nodes.toMutableList()
        fun arity(n: Int) {
            require(args.size == n + 1) { "Check /cine for command usage." }
        }
        fun index(insert: Boolean = false): Int {
            val number = args[1].toIntOrNull()
            require(number != null && number in 1..(nodes.size + if (insert) 1 else 0)) {
                "Choose an existing point with /cine list."
            }
            return number - 1
        }
        when (op) {
            "hide",
            "show" -> {
                arity(0)
                visible = op == "show"
                return if (visible) "Your route is visible." else "Your route is hidden."
            }
            "save" -> {
                arity(1)
                require(nodes.isNotEmpty()) { "Add your first point with /cine add." }
                files.save(args[1], draft)
                return "Saved your route as ${args[1]}.json."
            }
            "load" -> {
                arity(1)
                replace(files.load(args[1]))
            }
            "undo" -> {
                arity(0)
                replace(requireNotNull(previous) { "You have no edit to undo." })
            }
            "clear" -> {
                arity(0)
                replace(CameraDraft())
            }
            else -> {
                when (op) {
                    "add" -> {
                        arity(0)
                        nodes.add(CameraNode(capture()))
                    }
                    "insert" -> {
                        arity(1)
                        nodes.add(index(true), CameraNode(capture()))
                    }
                    "delete" -> {
                        arity(1)
                        nodes.removeAt(index())
                    }
                    "move",
                    "speed",
                    "ease",
                    "hold" -> {
                        arity(if (op == "move") 1 else 2)
                        val i = index()
                        val node = nodes[i]
                        nodes[i] =
                            when (op) {
                                "move" ->
                                    node.copy(
                                        point = capture().copy(holdSeconds = node.point.holdSeconds)
                                    )
                                "hold" ->
                                    node.copy(
                                        point = node.point.copy(holdSeconds = args[2].toDouble())
                                    )
                                "speed" ->
                                    node.copy(
                                        outgoing = node.outgoing.copy(speed = args[2].toDouble())
                                    )
                                else ->
                                    node.copy(
                                        outgoing =
                                            node.outgoing.copy(
                                                easing =
                                                    when (args[2]) {
                                                        "smooth" -> Easing.SMOOTHSTEP
                                                        "constant" -> Easing.CONSTANT
                                                        else ->
                                                            throw IllegalArgumentException(
                                                                "Choose smooth or constant."
                                                            )
                                                    }
                                            )
                                    )
                            }
                    }
                    else -> throw IllegalArgumentException("Use /cine to see your tools.")
                }
                replace(CameraDraft(nodes))
            }
        }
        val count = if (draft.nodes.size == 1) "1 point" else "${draft.nodes.size} points"
        return "Your route · $count · %.2f s"
            .format(java.util.Locale.ROOT, draft.flight?.duration ?: 0.0)
    }
}

/** Register this command once. The host supplies access control and owns playback. */
public class CameraEditor(
    private val directory: Path,
    private val allowed: (Player) -> Boolean,
    private val playing: (Player) -> Boolean,
    private val preview: (Player, Flight) -> Unit,
) : Command("cine") {
    private val sessions = ConcurrentHashMap<Player, EditorSession>()

    init {
        setCondition { sender, _ -> sender is Player && allowed(sender) }
        setDefaultExecutor { sender, _ -> if (sender is Player) help(sender) }
        val args = ArgumentType.StringArray("action")
        addSyntax(
            { sender, context ->
                if (sender is Player) executeEdit(sender, context.get(args).toList())
            },
            args,
        )
    }

    public fun tick(player: Player) {
        val session = sessions[player] ?: return
        if (!allowed(player)) forget(player) else if (!playing(player)) session.tick(player)
    }

    public fun forget(player: Player) {
        sessions.remove(player)
    }

    private fun help(player: Player) {
        player.sendMessage(
            Component.text("Camera   ", TextColor.color(0xffbb33)).let { title ->
                listOf("add", "list", "play", "undo", "hide", "show").fold(title) { line, op ->
                    line.append(
                        Component.text("[$op] ", TextColor.color(0x38e8ff))
                            .clickEvent(ClickEvent.runCommand("/cine $op"))
                    )
                }
            }
        )
        player.sendMessage(
            "/cine insert|move|delete <#> · clear\n/cine speed|hold <#> <value> · ease <#> smooth|constant\n/cine save|load <name> · Shift to skip"
        )
    }

    private fun executeEdit(player: Player, args: List<String>) {
        if (playing(player)) {
            player.sendMessage("Press Shift to stop your flight first.")
            return
        }
        val session =
            sessions.computeIfAbsent(player) {
                EditorSession(DraftFiles(directory.resolve(it.uuid.toString())))
            }
        try {
            when (args.firstOrNull()) {
                null,
                "help" -> help(player)
                "play" -> {
                    val flight =
                        requireNotNull(session.draft.flight) {
                            "Add at least two points with /cine add."
                        }
                    player.sendActionBar(Component.empty())
                    preview(player, flight)
                }
                "list" -> {
                    player.sendMessage("Your camera points · ${session.draft.nodes.size}")
                    session.draft.nodes.forEachIndexed { i, node ->
                        val v = node.point.position
                        player.sendMessage(
                            Component.text(
                                    "#${i+1}  %.1f  %.1f  %.1f   "
                                        .format(java.util.Locale.ROOT, v.x, v.y, v.z),
                                    TextColor.color(0xffbb33),
                                )
                                .append(
                                    Component.text(
                                        "${node.outgoing.speed} b/s · ${node.outgoing.easing.name.lowercase()} · hold ${node.point.holdSeconds}s",
                                        TextColor.color(0x38e8ff),
                                    )
                                )
                        )
                    }
                }
                else ->
                    player.sendActionBar(
                        Component.text(
                            session.edit(args) {
                                val eye = player.position.add(0.0, player.eyeHeight, 0.0)
                                Point(eye.core(), eye.add(eye.direction().mul(5.0)).core())
                            },
                            TextColor.color(0x38e8ff),
                        )
                    )
            }
        } catch (e: NumberFormatException) {
            player.sendMessage("Enter a number using a decimal point.")
        } catch (e: IllegalArgumentException) {
            player.sendMessage(
                Component.text(e.message ?: "Check your input.", TextColor.color(0xff8866))
            )
        } catch (e: IOException) {
            player.sendMessage("Could not read or write your route. Check file permissions.")
        }
    }
}
