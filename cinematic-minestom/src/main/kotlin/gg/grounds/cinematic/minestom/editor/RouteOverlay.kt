package gg.grounds.cinematic.minestom.editor

import gg.grounds.cinematic.core.Vec3
import gg.grounds.cinematic.editor.Beam
import gg.grounds.cinematic.editor.Kind
import gg.grounds.cinematic.editor.Label
import gg.grounds.cinematic.editor.Tint
import gg.grounds.cinematic.editor.routeGeometry
import gg.grounds.cinematic.scene.CameraDraft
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

private val up = Vec(0.0, 1.0, 0.0)

private class Piece(val center: Vec, val type: EntityType, val attributes: () -> Attributes) {
    fun spawn(player: Player, id: Int) {
        player.sendPacket(
            SpawnEntityPacket(
                id,
                UUID.randomUUID(),
                type,
                Pos(center.x(), center.y(), center.z()),
                0f,
                0,
                Vec.ZERO,
            )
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
@JvmSynthetic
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

private fun MutableList<Piece>.beam(a: Vec, b: Vec, width: Double, block: Block) {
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

/** Viewer-local camera route overlay. Keep one per viewer and clear it before detaching. */
public class RouteOverlay {
    private val spawned = mutableMapOf<Piece, Int>()
    private var pieces = listOf<Piece>()
    private var lastPosition: Pos? = null
    private var lastDraft: CameraDraft? = null
    private var lastSelection: Int? = null

    /** Remove the viewer’s private markers. */
    public fun clear(player: Player) {
        if (spawned.isNotEmpty() && player.isOnline)
            player.sendPacket(DestroyEntitiesPacket(spawned.values.toList()))
        spawned.clear()
        lastPosition = null
    }

    /** Render a draft with an optional zero-based selection. */
    public fun draw(player: Player, draft: CameraDraft, selected: Int?) {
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
        val locale = if (de) Locale.GERMAN else Locale.ROOT
        fun time(t: Double) = Component.text("%.1f s".format(locale, t), NamedTextColor.YELLOW)
        for (part in routeGeometry(draft, selected)) when (part) {
            is Beam ->
                beam(
                    part.a.vec(),
                    part.b.vec(),
                    part.width,
                    when (part.tint) {
                        Tint.DIAMOND_BLOCK -> Block.DIAMOND_BLOCK
                        Tint.GOLD_BLOCK -> Block.GOLD_BLOCK
                        Tint.LIME_CONCRETE -> Block.LIME_CONCRETE
                        Tint.RED_CONCRETE -> Block.RED_CONCRETE
                    },
                )
            is Label ->
                label(
                    part.center.vec(),
                    when (part.kind) {
                        Kind.START -> Component.text("${part.number} · Start")
                        Kind.END -> Component.text("${part.number} · " + if (de) "Ende" else "End")
                        Kind.POINT -> Component.text(part.number.toString())
                        Kind.TARGET -> Component.text(if (de) "Blickziel" else "Look target")
                        Kind.SELECTED -> {
                            val prefix = if (de) "Punkt" else "Point"
                            val heading =
                                Component.text("$prefix ${part.number}  •  ")
                                    .append(time(part.arrival))
                            if (part.number == 1) heading
                            else
                                heading
                                    .append(
                                        Component.text(if (de) "\nzum Punkt   " else "\nTravel   ")
                                    )
                                    .append(time(part.travel))
                        }
                    },
                )
        }
    }
}
