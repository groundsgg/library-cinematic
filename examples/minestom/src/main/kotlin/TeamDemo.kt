import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.editor.StudioConflict
import gg.grounds.cinematic.editor.StudioFiles
import gg.grounds.cinematic.editor.StudioSession
import gg.grounds.cinematic.editor.StudioSnapshot
import gg.grounds.cinematic.minestom.editor.CameraEditor
import gg.grounds.cinematic.minestom.editor.RouteOverlay
import gg.grounds.cinematic.minestom.playback.DisplayCamera
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import java.nio.file.Path
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.minestom.server.command.builder.Command
import net.minestom.server.command.builder.arguments.ArgumentType
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.Player

/**
 * Trusted demo world. Only immutable snapshots cross from the storage worker to the viewer tick.
 */
internal class TeamDemo(
    private val available: (Player) -> Boolean,
    private val editor: CameraEditor,
) : Command("team") {
    private val worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().factory())
    private val studio =
        StudioFiles(Path.of(System.getProperty("cinematic.workspace", "studio"))).shared("demo")
    private val members = ConcurrentHashMap<Player, Member>()
    private val seed =
        CameraDraft(
            listOf(Vec3(1.7, 67.0, 15.0), Vec3(5.3, 67.0, 12.7), Vec3(7.0, 67.0, 8.4)).map { eye ->
                CameraNode(
                    Point(eye, Vec3(0.5, 66.0, 6.5)),
                    Leg(speed = 1.5, easing = Easing.SMOOTHSTEP),
                )
            }
        )

    init {
        setDefaultExecutor { sender, _ -> if (sender is Player) handle(sender, listOf("join")) }
        val args = ArgumentType.StringArray("action")
        addSyntax(
            { sender, ctx -> if (sender is Player) handle(sender, ctx.get(args).toList()) },
            args,
        )
    }

    fun joined(p: Player) = members.containsKey(p)

    fun watching(p: Player) = members[p]?.camera != null

    fun leave(p: Player) {
        val m = members.remove(p) ?: return
        worker.execute { m.session?.close() }
        try {
            m.overlay.clear(p)
        } finally {
            m.detach()
        }
    }

    private fun handle(p: Player, args: List<String>) {
        val op = args.first()
        if (op == "leave") {
            leave(p)
            if (available(p)) editor.enter(p)
            return
        }
        if (!available(p)) return
        val de = p.locale?.language == "de"
        if (op == "join") {
            if (!joined(p)) {
                editor.exit(p)
                val member = Member(p, de)
                members[p] = member
                member.submit { member.session = studio.join(p.uuid, seed) }
            }
            fun row(vararg buttons: Pair<String, String>) {
                p.sendMessage(
                    buttons.fold(Component.empty()) { text, (label, cmd) ->
                        text.append(
                            Component.text("[$label] ", NamedTextColor.AQUA)
                                .clickEvent(ClickEvent.runCommand("/team $cmd"))
                        )
                    }
                )
            }
            row(
                "1" to "take 1",
                "2" to "take 2",
                "3" to "take 3",
                "↑" to "up",
                "↓" to "down",
                (if (de) "Hierher" else "Move here") to "move",
                (if (de) "Freigeben" else "Release") to "release",
            )
            row(
                (if (de) "Vorschau" else "Play") to "play",
                "Pause" to "pause",
                (if (de) "Weiter" else "Resume") to "resume",
                "Stop" to "stop",
            )
            row(
                (if (de) "Rückgängig" else "Undo") to "undo",
                (if (de) "Verlauf" else "History") to "history",
                (if (de) "Verlassen" else "Leave") to "leave",
            )
            return
        }
        val m = members[p]
        val view = m?.snapshot
        if (m == null || view == null) {
            p.sendMessage("/team")
            return
        }
        val revision = view.revision
        val selected = view.presence[p.uuid]
        if (
            op == "take" &&
                args.getOrNull(1)?.toIntOrNull()?.let {
                    it - 1 in view.presence.values && it - 1 != selected
                } == true
        ) {
            p.sendMessage(
                if (de) "Dieser Punkt ist belegt. Wähle einen freien Punkt."
                else "This point is taken. Choose a free point."
            )
            return
        }
        val eye = p.position.add(0.0, p.eyeHeight, 0.0)
        val look = eye.add(eye.direction().mul(5.0))
        m.submit {
            val session = checkNotNull(m.session)
            val param = args.getOrNull(1)
            when (op) {
                "take" -> session.select(revision, requireNotNull(param).toInt() - 1)
                "release" -> session.select(revision, null)
                "up",
                "down",
                "move" -> {
                    val index = requireNotNull(selected)
                    val node = view.draft.nodes[index]
                    val at = node.point.position
                    val point =
                        if (op == "move")
                            node.point.copy(
                                position = Vec3(eye.x(), eye.y(), eye.z()),
                                lookAt = Vec3(look.x(), look.y(), look.z()),
                            )
                        else
                            node.point.copy(
                                position = at.copy(y = at.y + if (op == "up") 1 else -1)
                            )
                    session.edit(revision, index, node.copy(point = point))
                }
                "undo" -> session.undo(revision)
                "restore" -> session.restore(revision, requireNotNull(param).toLong())
                "history" ->
                    m.messages.add(
                        session.history(limit = 8).joinToString(" · ") { r ->
                            val who =
                                if (r.author == p.uuid) if (de) "du" else "you"
                                else r.author.toString().take(6)
                            "r${r.number} $who " + (r.point?.let { "#${it+1}" } ?: "")
                        }
                    )
                "play" -> session.preview(revision, 0.0, System.currentTimeMillis() + 500)
                "pause" ->
                    session.preview(
                        revision,
                        requireNotNull(view.preview).seconds(System.currentTimeMillis()),
                        null,
                    )
                "seek" -> session.preview(revision, requireNotNull(param).toDouble(), null)
                "resume" ->
                    session.preview(
                        revision,
                        requireNotNull(view.preview).seconds(System.currentTimeMillis()),
                        System.currentTimeMillis() + 500,
                    )
                "stop" -> session.stop(revision)
                else -> m.messages.add("/team")
            }
        }
    }

    private inner class Member(val player: Player, val de: Boolean) {
        var session: StudioSession? = null
        @Volatile var snapshot: StudioSnapshot? = null
        @Volatile var failed = false
        val busy = AtomicBoolean()
        val messages = ConcurrentLinkedQueue<String>()
        val overlay = RouteOverlay()
        var camera: DisplayCamera? = null
        var ticks = 0

        fun detach() {
            val old = camera
            camera = null
            old?.close()
        }

        fun submit(action: () -> Unit) {
            if (!busy.compareAndSet(false, true)) {
                messages.add(
                    if (de) "Bitte versuche es gleich erneut." else "Please try again shortly."
                )
                return
            }
            worker.execute {
                try {
                    try {
                        action()
                    } catch (e: StudioConflict) {
                        messages.add(
                            if (de) "Konflikt. Prüfe die Belegung und die aktuelle Revision."
                            else "Conflict. Check ownership and the current revision."
                        )
                    } catch (e: IllegalArgumentException) {
                        messages.add(
                            if (de) "Prüfe deine Auswahl und Eingabe mit /team."
                            else "Check your selection and input with /team."
                        )
                    }
                    snapshot = checkNotNull(session).poll()
                } catch (e: Exception) {
                    failed = true
                } finally {
                    busy.set(false)
                }
            }
        }
    }

    fun tick(p: Player) {
        val m = members[p] ?: return
        while (true) p.sendMessage(m.messages.poll() ?: break)
        if (m.failed || !available(p)) {
            leave(p)
            p.sendMessage(
                if (m.de) "Deine Sitzung wurde beendet. Mit /team kannst du neu beitreten."
                else "Your session ended. Use /team to rejoin."
            )
            return
        }
        val state = m.snapshot ?: return
        if (++m.ticks % 4 == 0 && !m.busy.get()) m.submit {}
        val preview = state.preview
        if (preview == null) {
            m.detach()
            val index = state.presence[p.uuid]
            m.overlay.draw(p, state.draft, index)
            if (m.ticks % 10 == 1) {
                val points =
                    state.presence.values
                        .filterNotNull()
                        .sorted()
                        .joinToString(",") { (it + 1).toString() }
                        .ifEmpty { "–" }
                val own = index?.plus(1)?.toString() ?: "–"
                val info =
                    if (m.de) "Dein Punkt $own · Belegt $points"
                    else "Your point $own · Taken $points"
                p.sendActionBar(
                    Component.text("Team ${state.presence.size} · r${state.revision} · $info")
                )
            }
            return
        }
        m.overlay.clear(p)
        try {
            val pose =
                checkNotNull(state.draft.flight)
                    .sample(preview.seconds(System.currentTimeMillis()), state.draft.pan)
            val a = pose.position
            val b = pose.lookAt
            val pos = Pos(a.x, a.y, a.z).withDirection(Vec(b.x - a.x, b.y - a.y, b.z - a.z))
            val camera = m.camera
            if (camera == null) {
                val next = DisplayCamera(p, Window(p))
                m.camera = next
                check(next.prepare(pos))
                next.show(pos)
            } else camera.move(pos)
        } catch (e: Exception) {
            leave(p)
            p.sendMessage(
                if (m.de) "Deine Vorschau wurde beendet. Prüfe die Kamerapunkte."
                else "Your preview ended. Check your camera points."
            )
        }
    }
}
