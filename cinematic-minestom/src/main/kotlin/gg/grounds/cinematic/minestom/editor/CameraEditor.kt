package gg.grounds.cinematic.minestom.editor

import gg.grounds.cinematic.asset.DraftFiles
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.editor.RouteEditor
import gg.grounds.cinematic.scene.CameraDraft
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.function.BiConsumer
import java.util.function.Predicate
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.TextColor
import net.minestom.server.command.builder.Command
import net.minestom.server.command.builder.arguments.ArgumentType
import net.minestom.server.entity.Player
import net.minestom.server.event.player.PlayerCustomClickEvent
import net.minestom.server.event.player.PlayerPacketEvent

private fun net.minestom.server.coordinate.Point.core() = Vec3(x(), y(), z())

@JvmSynthetic
internal fun Player.capturePoint(): Point {
    val eye = position.add(0.0, eyeHeight, 0.0)
    return Point(eye.core(), eye.add(eye.direction().mul(5.0)).core())
}

internal class EditorSession(files: DraftFiles) : RouteEditor(files) {
    private val overlay = RouteOverlay()
    private var statusTicks = 0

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
}

/** Register this command once. The host supplies access control and owns playback. */
public class CameraEditor(
    private val directory: Path,
    private val allowed: Predicate<Player>,
    private val playing: Predicate<Player>,
    private val preview: BiConsumer<Player, Flight>,
) : Command("cine") {
    /** Optional full draft renderer for timed pans and cues. */
    public var previewDraft: BiConsumer<Player, CameraDraft>? = null

    private val sessions = ConcurrentHashMap<Player, EditorSession>()

    private val tools = ConcurrentHashMap<Player, EditorTools>()

    private fun session(player: Player) =
        sessions.computeIfAbsent(player) {
            EditorSession(DraftFiles(directory.resolve(it.uuid.toString())))
        }

    /** Show tools for an authorized, idle player with no inventory open. */
    public fun enter(player: Player) {
        if (!allowed.test(player) || playing.test(player) || player.openInventory != null) return
        tools
            .computeIfAbsent(player) {
                val session = session(it)
                session.edit(listOf("show")) { it.capturePoint() }
                EditorTools(it, session, { executeEdit(it, listOf("play")) }, { exit(it) })
            }
            .refresh()
    }

    /** Hide tools and the overlay while retaining the current draft. */
    public fun exit(player: Player) {
        tools.remove(player)?.close()
        sessions[player]?.let { session ->
            session.clearOverlay(player)
            session.edit(listOf("hide")) { player.capturePoint() }
        }
    }

    /** Forward player packets here to handle editor controls and recheck permissions. */
    public fun packet(event: PlayerPacketEvent) {
        val p = event.player
        val bar = tools[p] ?: return
        if (!allowed.test(p)) {
            forget(p)
            return
        }
        bar.packet(event, playing.test(p))
    }

    /** Forward custom clicks to the active editor while playback is idle. */
    public fun click(event: PlayerCustomClickEvent) {
        val p = event.player
        if (allowed.test(p) && !playing.test(p)) tools[p]?.click(event)
    }

    init {
        setCondition { sender, _ -> sender is Player && allowed.test(sender) }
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

    /** Refresh the overlay and tool state on the player tick. */
    public fun tick(player: Player) {
        val session = sessions[player] ?: return
        if (!allowed.test(player)) forget(player)
        else if (!playing.test(player)) {
            val bar = tools[player]
            session.tick(player, bar == null)
            bar?.tick()
        } else session.clearOverlay(player)
    }

    /**
     * Release the editor session on disconnect or permission loss. Save any required drafts first.
     */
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
        if (playing.test(player)) {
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
                    previewDraft?.accept(player, session.draft) ?: preview.accept(player, flight)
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
