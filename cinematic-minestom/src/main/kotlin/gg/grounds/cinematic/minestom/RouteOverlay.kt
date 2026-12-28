package gg.grounds.cinematic.minestom

import gg.grounds.cinematic.core.Vec3
import java.util.Locale
import java.util.UUID
import kotlin.math.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.*
import net.minestom.server.entity.MetadataDef.Display
import net.minestom.server.instance.block.Block
import net.minestom.server.network.packet.server.play.*

private fun Vec3.vec() = Vec(x, y, z)

private typealias Attributes = Map<Int, Metadata.Entry<*>>

private val cyan = Block.DIAMOND_BLOCK
private val gold = Block.GOLD_BLOCK
private val up = Vec(0.0, 1.0, 0.0)

private class Piece(val center: Vec, val type: EntityType, val attributes: () -> Attributes) {
    fun spawn(player: Player, id: Int) {
        player.sendPacket(
            SpawnEntityPacket(id, UUID.randomUUID(), type, Pos(center), 0f, 0, Vec.ZERO)
        )
        player.sendPacket(
            EntityMetaDataPacket(
                id,
                attributes() + (Display.BRIGHTNESS_OVERRIDE.index() to Metadata.VarInt(0xf000f0)),
            )
        )
    }
}

// Rotate the local Z axis onto the segment, including vertical and reversed legs.
internal fun rotation(direction: Vec): FloatArray {
    val yaw = atan2(direction.x(), direction.z()) / 2
    val pitch = -asin(direction.y().coerceIn(-1.0, 1.0)) / 2
    return floatArrayOf(
        (cos(yaw) * sin(pitch)).toFloat(),
        (sin(yaw) * cos(pitch)).toFloat(),
        (-sin(yaw) * sin(pitch)).toFloat(),
        (cos(yaw) * cos(pitch)).toFloat(),
    )
}

private fun MutableList<Piece>.beam(a: Vec, b: Vec, width: Double, block: Block = cyan) {
    val delta = b.sub(a)
    val length = delta.length()
    if (length < 1e-7) return
    add(
        Piece(a.lerp(b, 0.5), EntityType.BLOCK_DISPLAY) {
            val axis = delta.normalize()
            val yaw = atan2(axis.x(), axis.z())
            val right = Vec(cos(yaw), 0.0, -sin(yaw))
            val vertical = axis.cross(right)
            val depth = length + width * 0.12
            val origin = axis.mul(depth).add(right.add(vertical).mul(width)).mul(-0.5)
            mapOf(
                MetadataDef.BlockDisplay.DISPLAYED_BLOCK_STATE.index() to
                    Metadata.BlockState(block),
                Display.TRANSLATION.index() to Metadata.Vector3(origin),
                Display.SCALE.index() to Metadata.Vector3(Vec(width, width, depth)),
                Display.ROTATION_LEFT.index() to Metadata.Quaternion(rotation(axis)),
            )
        }
    )
}

private fun MutableList<Piece>.cube(center: Vec, size: Double, block: Block) {
    val half = Vec(0.0, 0.0, size / 2)
    beam(center.sub(half), center.add(half), size, block)
}

private fun MutableList<Piece>.label(center: Vec, content: Component) {
    add(
        Piece(center.add(up.mul(0.32)), EntityType.TEXT_DISPLAY) {
            mapOf(
                MetadataDef.TextDisplay.TEXT.index() to Metadata.Component(content),
                MetadataDef.TextDisplay.BACKGROUND_COLOR.index() to
                    Metadata.VarInt(0xad0c1422.toInt()),
                Display.BILLBOARD_CONSTRAINTS.index() to Metadata.Byte(3),
                Display.SCALE.index() to Metadata.Vector3(Vec(1.28, 1.28, 1.28)),
            )
        }
    )
}

private fun MutableList<Piece>.focus(point: Vec, target: Vec, de: Boolean) {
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
    label(target, Component.text(if (de) "Blickziel" else "Look target"))
}

internal class RouteOverlay {
    private val spawned = mutableMapOf<Piece, Int>()
    private var pieces = listOf<Piece>()
    private var lastPosition: Pos? = null
    private var lastDraft: CameraDraft? = null
    private var lastSelection: Int? = null

    fun clear(player: Player) {
        if (spawned.isNotEmpty() && player.isOnline)
            player.sendPacket(DestroyEntitiesPacket(spawned.values.toList()))
        spawned.clear()
        lastPosition = null
    }

    fun draw(player: Player, draft: CameraDraft, selected: Int?) {
        val pos = player.position
        if (lastDraft !== draft || selected != lastSelection) {
            val next = geometry(draft, selected, player.locale?.language == "de")
            clear(player)
            pieces = next
            lastDraft = draft
            lastSelection = selected
        }
        if (lastPosition?.let { it.distanceSquared(pos) < 1.0 } == true) return
        lastPosition = pos
        val wanted =
            pieces
                .filter { pos.distanceSquared(it.center) < 48 * 48 }
                .let { nearby ->
                    if (nearby.size <= 384) nearby
                    else nearby.sortedBy { pos.distanceSquared(it.center) }.take(384)
                }
                .toSet()
        val gone = (spawned.keys - wanted).mapNotNull { spawned.remove(it) }
        if (gone.isNotEmpty()) player.sendPacket(DestroyEntitiesPacket(gone))
        for (piece in wanted) if (piece !in spawned) {
            val id = Entity.generateId()
            spawned[piece] = id
            piece.spawn(player, id)
        }
    }

    private fun geometry(draft: CameraDraft, selected: Int?, de: Boolean): List<Piece> = buildList {
        val flight = draft.flight
        val locale = if (de) Locale.GERMAN else Locale.ROOT
        fun time(t: Double) = "%.1f s".format(locale, t)
        for ((i, node) in draft.nodes.withIndex()) {
            val p = node.point.position.vec()
            val active = i == selected
            val end = i == draft.nodes.lastIndex
            cube(
                p,
                0.32,
                when {
                    active -> gold
                    i == 0 -> Block.LIME_CONCRETE
                    end -> Block.RED_CONCRETE
                    else -> cyan
                },
            )
            if (active) {
                val arrival = flight?.arrivals?.get(i) ?: 0.0
                val prefix = if (de) "Punkt" else "Point"
                val heading =
                    Component.text("$prefix ${i+1}  •  ")
                        .append(Component.text(time(arrival), NamedTextColor.YELLOW))
                val travel =
                    if (i == 0) 0.0
                    else arrival - flight!!.arrivals[i - 1] - draft.nodes[i - 1].point.holdSeconds
                label(
                    p,
                    if (i == 0) heading
                    else
                        heading
                            .append(Component.text(if (de) "\nzum Punkt   " else "\nTravel   "))
                            .append(Component.text(time(travel), NamedTextColor.YELLOW)),
                )
                focus(p, node.point.lookAt.vec(), de)
            } else if (selected == null) {
                val suffix =
                    when {
                        i == 0 -> " · Start"
                        end -> if (de) " · Ende" else " · End"
                        else -> ""
                    }
                label(p, Component.text("${i+1}$suffix"))
            }
        }
        val vertices = flight?.polyline(0.025).orEmpty()
        var distance = 0.0
        var next = if (selected == null) 2.0 else 1.0
        for ((a, b) in vertices.zipWithNext()) {
            val start = a.vec()
            val finish = b.vec()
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
                if (abs(axis.y()) > 0.95) Vec(1.0, 0.0, 0.0)
                else axis.cross(up).normalize().cross(axis)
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
}
