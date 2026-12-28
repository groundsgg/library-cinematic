package gg.grounds.cinematic.editor

import gg.grounds.cinematic.core.*

open class RouteEditor(private val files: DraftFiles) {
    var draft = CameraDraft()
        private set

    private var previous: CameraDraft? = null

    var selected: Int? = null
        private set

    var visible = true
        private set

    var name: String? = null
        private set

    private var previousName: String? = null

    fun exists(name: String): Boolean = files.exists(name)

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

    /** Assign one fixed target to a zero-based inclusive range in a single undo step. */
    fun aim(range: IntRange, target: Vec3) {
        require(!range.isEmpty() && range.first >= 0 && range.last < draft.nodes.size)
        val nodes = draft.nodes.toMutableList()
        for (i in range) {
            val node = nodes[i]
            nodes[i] = node.copy(point = node.point.copy(lookAt = target))
        }
        if (nodes == draft.nodes) return
        val focus = selected
        replace(CameraDraft(nodes))
        selected = focus
    }

    fun timeline(index: Int, cue: Cue, cut: Boolean) {
        val nodes = draft.nodes.toMutableList()
        val node = requireNotNull(nodes.getOrNull(index))
        val next = node.copy(cue = cue, outgoing = node.outgoing.copy(cut = cut))
        if (next != node) {
            nodes[index] = next
            replace(CameraDraft(nodes))
        }
        selected = index
    }

    @JvmOverloads
    fun properties(index: Int, speed: Double, hold: Double, easing: Easing, cut: Boolean? = null) {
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
        if (nodes != draft.nodes) replace(CameraDraft(nodes))
        selected = index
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
