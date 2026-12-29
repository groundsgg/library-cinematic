package gg.grounds.cinematic.editor

import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.FocusKey
import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.asset.DraftFiles
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.scene.Cue
import java.util.function.Supplier

/**
 * Mutable single-viewer editing session with bounded undo and redo. Serialize calls on the host
 * thread.
 */
public open class RouteEditor(private val files: DraftFiles) {
    /** Current immutable snapshot. Failed validation leaves it unchanged. */
    public var draft: CameraDraft = CameraDraft()
        private set

    private data class Snapshot(val draft: CameraDraft, val index: Int?)

    private val undo = ArrayDeque<Snapshot>()
    private val redo = ArrayDeque<Snapshot>()
    /** Hosts can display history actions only when available. */
    public val canUndo: Boolean
        get() = undo.isNotEmpty()

    /** True after undo until the next divergent edit. */
    public val canRedo: Boolean
        get() = redo.isNotEmpty()

    private fun history(from: ArrayDeque<Snapshot>, to: ArrayDeque<Snapshot>) {
        require(from.isNotEmpty())
        to.addLast(Snapshot(draft, selected))
        val snapshot = from.removeLast()
        draft = snapshot.draft
        selected = snapshot.index
        visible = true
    }

    /** Restore an independent copy. Loading another document always starts a fresh history. */
    public fun recover(snapshot: CameraDraft) {
        replace(snapshot, null, true)
    }

    /** Zero-based selected node or null for the route overview. */
    public var selected: Int? = null
        private set

    /** Whether the renderer should show route markers. */
    public var visible: Boolean = true
        private set

    /** Last loaded or saved ID, or null for an unnamed draft. */
    public var name: String? = null
        private set

    /** Checks the draft store for a validated file stem. */
    public fun exists(name: String): Boolean = files.exists(name)

    private fun replace(next: CameraDraft, nextName: String? = name, reset: Boolean = false) {
        val route = next.flight?.polyline(0.025).orEmpty()
        require(
            route.size <= 8192 &&
                route.zipWithNext().sumOf { (a, b) ->
                    kotlin.math.hypot(kotlin.math.hypot(a.x - b.x, a.y - b.y), a.z - b.z)
                } <= 3200
        ) {
            "Shorten your route."
        }
        if (reset) undo.clear()
        else {
            if (undo.size == 64) undo.removeFirst()
            undo.addLast(Snapshot(draft, selected))
        }
        redo.clear()
        name = nextName
        draft = next
        selected = null
        visible = true
    }

    /** Replace the complete cast and camera targets as one reversible edit. */
    public fun setStage(stage: Stage) {
        val focus = selected
        replace(CameraDraft(draft.nodes, draft.pan, stage))
        selected = focus
    }

    /**
     * Rename a role and all camera and head references atomically, preserving clip and path timing.
     */
    public fun renameActor(id: String, next: String) {
        val stage = draft.stage
        require(stage.actors.any { it.id == id })
        if (id == next) return
        fun rename(keys: List<FocusKey>) = keys.map {
            if (it.target == id) it.copy(target = next) else it
        }
        setStage(
            Stage(
                stage.actors.map { a ->
                    Actor(
                        if (a.id == id) next else a.id,
                        a.reference,
                        a.points,
                        a.source,
                        a.clips,
                        rename(a.gaze),
                    )
                },
                rename(stage.focus),
            )
        )
    }

    /** Assign one fixed target to a zero-based inclusive range in a single undo step. */
    public fun aim(range: IntRange, target: Vec3) {
        require(!range.isEmpty() && range.first >= 0 && range.last < draft.nodes.size)
        val nodes = draft.nodes.toMutableList()
        for (i in range) {
            val node = nodes[i]
            nodes[i] = node.copy(point = node.point.copy(lookAt = target))
        }
        if (nodes == draft.nodes) return
        val focus = selected
        replace(draft.withNodes(nodes))
        selected = focus
    }

    /**
     * Inserts [key] in time order or replaces the key at that time. The chosen [easing] applies to
     * the whole pan.
     */
    public fun recordPan(key: PanKey, easing: Easing = draft.pan?.easing ?: Easing.SMOOTHSTEP) {
        val keys = draft.pan?.keys.orEmpty().filterNot { it.seconds == key.seconds }
        setPan(Pan((keys + key).sortedBy { it.seconds }, easing))
    }

    /** Removes a zero-based key, clearing the pan when no keys remain. */
    public fun removePanKey(index: Int) {
        val pan = requireNotNull(draft.pan)
        require(index in pan.keys.indices)
        val keys = pan.keys.toMutableList()
        keys.removeAt(index)
        setPan(if (keys.isEmpty()) null else Pan(keys, pan.easing))
    }

    /** Replaces the complete pan as one undoable edit. Pass null to restore path targets. */
    public fun setPan(pan: Pan?) {
        if (pan?.keys == draft.pan?.keys && pan?.easing == draft.pan?.easing) return
        val focus = selected
        replace(CameraDraft(draft.nodes, pan, draft.stage))
        selected = focus
    }

    /** Assigns [cue] at the zero-based [index] and sets the outgoing [cut] flag. */
    public fun timeline(index: Int, cue: Cue, cut: Boolean) {
        val nodes = draft.nodes.toMutableList()
        val node = requireNotNull(nodes.getOrNull(index))
        val next = node.copy(cue = cue, outgoing = node.outgoing.copy(cut = cut))
        if (next != node) {
            nodes[index] = next
            replace(draft.withNodes(nodes))
        }
        selected = index
    }

    /**
     * Updates speed in blocks per second, hold in seconds and easing. A null cut leaves the current
     * mode unchanged.
     */
    @JvmOverloads
    public fun properties(
        index: Int,
        speed: Double,
        hold: Double,
        easing: Easing,
        cut: Boolean? = null,
    ) {
        val nodes = draft.nodes.toMutableList()
        val node = requireNotNull(nodes.getOrNull(index))
        nodes[index] =
            node.copy(
                point = node.point.copy(holdSeconds = hold),
                outgoing =
                    node.outgoing.copy(
                        speed = speed,
                        easing = easing,
                        cut = cut ?: node.outgoing.cut,
                    ),
            )
        if (nodes != draft.nodes) replace(draft.withNodes(nodes))
        selected = index
    }

    /**
     * Executes a tokenized editor command with one-based node numbers.
     *
     * @param args Command and arguments without the command prefix.
     * @param capture Supplies the current eye and look target when the command needs them.
     * @return Short English feedback for the demo host.
     * @throws IllegalArgumentException for invalid edits or unsupported commands.
     * @throws java.io.IOException for storage failures.
     */
    public fun edit(args: List<String>, capture: Supplier<Point>): String {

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
            "pan" -> {
                val duration = requireNotNull(draft.flight) { "Add at least two points." }.duration
                when (args.getOrNull(1)) {
                    "clear" -> {
                        arity(1)
                        setPan(null)
                    }
                    "remove" -> {
                        arity(2)
                        removePanKey(args[2].toInt() - 1)
                    }
                    else -> {
                        require(args.size in 2..3)
                        val seconds =
                            if (args[1] == "end") duration else args[1].replace(',', '.').toDouble()
                        require(seconds in 0.0..duration) { "Choose a time within your flight." }
                        val easing =
                            args.getOrNull(2)?.let { Easing.valueOf(it.uppercase()) }
                                ?: draft.pan?.easing
                                ?: Easing.SMOOTHSTEP
                        val point = capture.get()
                        val x = point.lookAt.x - point.position.x
                        val y = point.lookAt.y - point.position.y
                        val z = point.lookAt.z - point.position.z
                        recordPan(
                            PanKey(
                                seconds,
                                Math.toDegrees(kotlin.math.atan2(-x, z)),
                                Math.toDegrees(kotlin.math.atan2(-y, Math.hypot(x, z))),
                            ),
                            easing,
                        )
                    }
                }
                val count = draft.pan?.keys?.size ?: 0
                return if (count == 1) "Your pan · 1 key" else "Your pan · $count keys"
            }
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
                replace(files.load(args[1]), args[1], true)
            }
            "undo" -> {
                arity(0)
                history(undo, redo)
            }
            "redo" -> {
                arity(0)
                history(redo, undo)
            }
            "clear" -> {
                arity(0)
                replace(CameraDraft())
            }
            else -> {
                when (op) {
                    "add" -> {
                        arity(0)
                        nodes.add(CameraNode(capture.get()))
                    }
                    "insert" -> {
                        arity(1)
                        nodes.add(index(true), CameraNode(capture.get()))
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
                                    node.copy(
                                        point = node.point.copy(lookAt = capture.get().position)
                                    )
                                "move" ->
                                    node.copy(
                                        point =
                                            capture.get().copy(holdSeconds = node.point.holdSeconds)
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
                replace(draft.withNodes(nodes))
                selected = focus
            }
        }
        val count = if (draft.nodes.size == 1) "1 point" else "${draft.nodes.size} points"
        return "Your route · $count · %.2f s"
            .format(java.util.Locale.ROOT, draft.flight?.duration ?: 0.0)
    }
}
