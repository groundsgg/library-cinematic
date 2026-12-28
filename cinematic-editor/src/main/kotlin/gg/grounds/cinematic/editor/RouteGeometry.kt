package gg.grounds.cinematic.editor

import gg.grounds.cinematic.core.Vec3 as Vec
import kotlin.math.*

enum class Tint {
    DIAMOND_BLOCK,
    GOLD_BLOCK,
    LIME_CONCRETE,
    RED_CONCRETE,
}

enum class Kind {
    START,
    END,
    POINT,
    SELECTED,
    TARGET,
}

sealed interface RoutePart {
    val center: Vec
}

class Beam(val a: Vec, val b: Vec, val width: Double, val tint: Tint) : RoutePart {
    override val center = a.lerp(b, 0.5)
}

class Label(
    override val center: Vec,
    val kind: Kind,
    val number: Int = 0,
    val arrival: Double = 0.0,
    val travel: Double = 0.0,
) : RoutePart

private val cyan = Tint.DIAMOND_BLOCK
private val gold = Tint.GOLD_BLOCK
private val up = Vec(0.0, 1.0, 0.0)

private fun Vec.add(o: Vec) = Vec(x + o.x, y + o.y, z + o.z)

private fun Vec.sub(o: Vec) = Vec(x - o.x, y - o.y, z - o.z)

private fun Vec.mul(t: Double) = Vec(x * t, y * t, z * t)

private fun Vec.cross(o: Vec) = Vec(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)

private fun Vec.distance(o: Vec) = hypot(hypot(x - o.x, y - o.y), z - o.z)

private fun Vec.normalize() = mul(1.0 / hypot(hypot(x, y), z))

private fun Vec.lerp(o: Vec, t: Double) = add(o.sub(this).mul(t))

private fun MutableList<RoutePart>.beam(a: Vec, b: Vec, width: Double, block: Tint = cyan) {
    add(Beam(a, b, width, block))
}

private fun MutableList<RoutePart>.cube(center: Vec, size: Double, block: Tint) {
    val half = Vec(0.0, 0.0, size / 2)
    beam(center.sub(half), center.add(half), size, block)
}

private fun MutableList<RoutePart>.focus(point: Vec, target: Vec) {
    val axes = listOf(Vec(1.0, 0.0, 0.0), up, Vec(0.0, 0.0, 1.0))
    for (i in axes.indices) for (u in listOf(-0.24, 0.24)) for (v in listOf(-0.24, 0.24)) {
        val mid = point.add(axes[(i + 1) % 3].mul(u)).add(axes[(i + 2) % 3].mul(v))
        val offset = axes[i].mul(0.24)
        beam(mid.sub(offset), mid.add(offset), 0.026, gold)
    }
    val count = ceil(point.distance(target) / 0.42).toInt().coerceIn(1, 80)
    for (i in 0 until count) beam(
        point.lerp(target, i.toDouble() / count),
        point.lerp(target, (i + 0.58) / count),
        0.060,
        gold,
    )
    cube(target, 0.19, gold)
    add(Label(target, Kind.TARGET))
}

fun routeGeometry(draft: CameraDraft, selected: Int?): List<RoutePart> = buildList {
    val flight = draft.flight

    for ((i, node) in draft.nodes.withIndex()) {
        val p = node.point.position
        val active = i == selected
        val end = i == draft.nodes.lastIndex
        cube(
            p,
            0.32,
            when {
                active -> gold
                i == 0 -> Tint.LIME_CONCRETE
                end -> Tint.RED_CONCRETE
                else -> cyan
            },
        )
        if (active) {
            val arrival = flight?.arrivals?.get(i) ?: 0.0
            val travel =
                if (i == 0) 0.0
                else arrival - flight!!.arrivals[i - 1] - draft.nodes[i - 1].point.holdSeconds
            add(Label(p, Kind.SELECTED, i + 1, arrival, travel))
            focus(p, node.point.lookAt)
        } else if (selected == null) {
            add(
                Label(
                    p,
                    when {
                        i == 0 -> Kind.START
                        end -> Kind.END
                        else -> Kind.POINT
                    },
                    i + 1,
                )
            )
        }
    }
    val vertices = flight?.polyline(0.025).orEmpty()
    var distance = 0.0
    var next = if (selected == null) 2.0 else 1.0
    for ((a, b) in vertices.zipWithNext()) {
        val start = a
        val finish = b
        val length = start.distance(finish)
        if (length < 1e-7) continue
        val parts = ceil(length / 4).toInt()
        for (i in 0 until parts) beam(
            start.lerp(finish, i.toDouble() / parts),
            start.lerp(finish, (i + 1.0) / parts),
            0.073,
        )
        val axis = finish.sub(start).normalize()
        val side =
            if (abs(axis.y) > 0.95) Vec(1.0, 0.0, 0.0) else axis.cross(up).normalize().cross(axis)
        while (next < distance + length) {
            val center = start.add(axis.mul(next - distance))
            if (selected == null) {
                for (n in -1..1) {
                    val tip = center.add(axis.mul(n * 0.22))
                    for (sign in listOf(-1, 1)) beam(
                        tip,
                        tip.sub(axis.mul(0.145)).add(side.mul(0.145 * sign)),
                        0.055,
                    )
                }
            } else beam(center.sub(side.mul(0.145)), center.add(side.mul(0.145)), 0.046)
            next += if (selected == null) 7.0 else 1.5
        }
        distance += length
    }
}
