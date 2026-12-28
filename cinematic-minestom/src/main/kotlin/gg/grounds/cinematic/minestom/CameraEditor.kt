package gg.grounds.cinematic.minestom

import gg.grounds.cinematic.core.*
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.TextColor
import net.minestom.server.command.builder.Command
import net.minestom.server.command.builder.arguments.ArgumentType
import net.minestom.server.entity.Player
import net.minestom.server.event.player.PlayerCustomClickEvent
import net.minestom.server.event.player.PlayerPacketEvent

private fun net.minestom.server.coordinate.Point.core() = Vec3(x(), y(), z())

internal fun Player.capturePoint(): Point {
    val eye = position.add(0.0, eyeHeight, 0.0)
    return Point(eye.core(), eye.add(eye.direction().mul(5.0)).core())
}

internal class EditorSession(private val files: DraftFiles) {
    var draft = CameraDraft()
        private set

    private var previous: CameraDraft? = null
    private val overlay = RouteOverlay()
    var selected: Int? = null
        private set

    var visible = true
        private set

    var name: String? = null
        private set

    private var previousName: String? = null
    private var statusTicks = 0

    fun exists(name: String): Boolean = files.exists(name)

    fun clearOverlay(player: Player) = overlay.clear(player)

    fun tick(player: Player, showStatus: Boolean) {
        if (!visible || draft.nodes.isEmpty()) {
            clearOverlay(player)
            return
        }
        overlay.draw(player, draft, selected)
        if (showStatus && ++statusTicks >= 40) {
            statusTicks = 0
            val de = player.locale?.language == "de"
            val count = draft.nodes.size
            val unit =
                if (de) {
                    if (count == 1) "Punkt" else "Punkte"
                } else if (count == 1) "point" else "points"
            val title = name ?: if (de) "Entwurf" else "Draft"
            val duration =
                "%.1f s"
                    .format(
                        if (de) java.util.Locale.GERMAN else java.util.Locale.ROOT,
                        draft.flight?.duration ?: 0.0,
                    )
            val text =
                selected?.let {
                    "/cine move ${it+1}   •   /cine target ${it+1}   •   /cine overview"
                } ?: "$title   •   $count $unit   •   $duration"
            player.sendActionBar(Component.text(text))
        }
    }

    private fun replace(next: CameraDraft, nextName: String? = name) {
        val route = next.flight?.polyline(0.025).orEmpty()
        require(
            route.size <= 8192 &&
                route.zipWithNext().sumOf { (a, b) ->
                    kotlin.math.hypot(kotlin.math.hypot(a.x - b.x, a.y - b.y), a.z - b.z)
                } <= 3200
        ) {
            "Shorten your route."
        }
        previousName = name
        name = nextName
        previous = draft
        draft = next
        selected = null
        visible = true
    }

    fun properties(index: Int, speed: Double, hold: Double, easing: Easing) {
        val nodes = draft.nodes.toMutableList()
        val node = requireNotNull(nodes.getOrNull(index))
        nodes[index] =
            node.copy(
                point = node.point.copy(holdSeconds = hold),
                outgoing = node.outgoing.copy(speed = speed, easing = easing),
            )
        replace(CameraDraft(nodes))
        selected = index
    }

    fun edit(args: List<String>, capture: () -> Point): String {
        statusTicks = 0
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
            "select" -> {
                arity(1)
                val number = index() + 1
                selected = number - 1
                visible = true
                return "Point $number · /cine move $number · /cine overview"
            }
            "overview" -> {
                arity(0)
                selected = null
                visible = true
                return "Your route · ${nodes.size} points"
            }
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
                name = args[1]
                return "Saved your route as ${args[1]}.json."
            }
            "load" -> {
                arity(1)
                replace(files.load(args[1]), args[1])
            }
            "undo" -> {
                arity(0)
                replace(requireNotNull(previous) { "You have no edit to undo." }, previousName)
            }
            "clear" -> {
                arity(0)
                replace(CameraDraft(), null)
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
                    "target",
                    "move",
                    "speed",
                    "ease",
                    "hold" -> {
                        arity(if (op == "move" || op == "target") 1 else 2)
                        val i = index()
                        val node = nodes[i]
                        nodes[i] =
                            when (op) {
                                "target" ->
                                    node.copy(point = node.point.copy(lookAt = capture().position))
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
                val focus =
                    if (op in listOf("move", "target", "speed", "ease", "hold")) index() else null
                replace(CameraDraft(nodes))
                selected = focus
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

    private val tools = ConcurrentHashMap<Player, EditorTools>()

    private fun session(player: Player) =
        sessions.computeIfAbsent(player) {
            EditorSession(DraftFiles(directory.resolve(it.uuid.toString())))
        }

    public fun enter(player: Player) {
        if (!allowed(player) || playing(player) || player.openInventory != null) return
        tools
            .computeIfAbsent(player) {
                val session = session(it)
                session.edit(listOf("show")) { it.capturePoint() }
                EditorTools(it, session, { executeEdit(it, listOf("play")) }, { exit(it) })
            }
            .refresh()
    }

    public fun exit(player: Player) {
        tools.remove(player)?.close()
        sessions[player]?.let { session ->
            session.clearOverlay(player)
            session.edit(listOf("hide")) { player.capturePoint() }
        }
    }

    public fun packet(event: PlayerPacketEvent) {
        val p = event.player
        val bar = tools[p] ?: return
        if (!allowed(p)) {
            forget(p)
            return
        }
        bar.packet(event, playing(p))
    }

    public fun click(event: PlayerCustomClickEvent) {
        val p = event.player
        if (allowed(p) && !playing(p)) tools[p]?.click(event)
    }

    init {
        setCondition { sender, _ -> sender is Player && allowed(sender) }
        setDefaultExecutor { sender, _ ->
            if (sender is Player) {
                if (sender !in tools.keys) enter(sender) else help(sender)
            }
        }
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
        if (!allowed(player)) forget(player)
        else if (!playing(player)) {
            val bar = tools[player]
            session.tick(player, bar == null)
            bar?.tick()
        } else session.clearOverlay(player)
    }

    public fun forget(player: Player) {
        tools.remove(player)?.close()
        sessions.remove(player)?.clearOverlay(player)
    }

    private fun help(player: Player) {
        player.sendMessage(
            Component.text("Camera   ", TextColor.color(0xffbb33)).let { title ->
                listOf("add", "list", "play", "undo", "overview", "hide", "show").fold(title) {
                    line,
                    op ->
                    line.append(
                        Component.text("[$op] ", TextColor.color(0x38e8ff))
                            .clickEvent(ClickEvent.runCommand("/cine $op"))
                    )
                }
            }
        )
        player.sendMessage(
            "/cine tools · /cine exit\n/cine select|insert|move|target|delete <#> · clear\n/cine speed|hold <#> <value> · ease <#> smooth|constant\n/cine save|load <name> · Shift to skip"
        )
    }

    private fun executeEdit(player: Player, args: List<String>) {
        if (playing(player)) {
            player.sendMessage("Press Shift to stop your flight first.")
            return
        }
        val session = session(player)
        try {
            when (args.firstOrNull()) {
                null,
                "help" -> help(player)
                "tools" -> enter(player)
                "exit" -> exit(player)
                "play" -> {
                    val flight =
                        requireNotNull(session.draft.flight) {
                            "Add at least two points with /cine add."
                        }
                    session.clearOverlay(player)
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
                                .clickEvent(ClickEvent.runCommand("/cine select ${i+1}"))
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
                            session.edit(args) { player.capturePoint() },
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
