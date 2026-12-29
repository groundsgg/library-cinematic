package gg.grounds.cinematic.minestom.editor

import gg.grounds.cinematic.core.Easing
import java.io.IOException
import java.util.UUID
import net.kyori.adventure.key.Key
import net.kyori.adventure.nbt.CompoundBinaryTag
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor.*
import net.minestom.server.coordinate.Vec
import net.minestom.server.dialog.*
import net.minestom.server.entity.Player
import net.minestom.server.entity.PlayerHand
import net.minestom.server.event.player.PlayerCustomClickEvent
import net.minestom.server.event.player.PlayerPacketEvent
import net.minestom.server.item.ItemStack
import net.minestom.server.item.Material
import net.minestom.server.network.packet.client.play.*
import net.minestom.server.network.packet.server.play.*

private enum class Tool(val material: Material, val german: String, val english: String) {
    ADD(Material.AMETHYST_SHARD, "Punkt setzen", "Add point"),
    SELECT(Material.SPECTRAL_ARROW, "Punkt anvisieren", "Aim at a point"),
    MOVE(Material.STICK, "Hierher verschieben", "Move here"),
    TARGET(Material.TARGET, "Blickziel hier setzen", "Set target here"),
    SETTINGS(Material.BOOK, "Eigenschaften", "Properties"),
    PREVIOUS(Material.ARROW, "Zurück", "Previous"),
    NEXT(Material.TIPPED_ARROW, "Weiter", "Next"),
    PLAY(Material.LIME_DYE, "Vorschau", "Preview"),
    MENU(Material.COMPASS, "Editor-Menü", "Editor menu"),
}

internal class EditorTools(
    private val player: Player,
    private val session: EditorSession,
    private val play: Runnable,
    private val leave: Runnable,
) {
    private val original = player.heldSlot
    private val de = player.locale?.language == "de"

    private fun tr(german: String, english: String) = if (de) german else english

    private val tools =
        Tool.entries.map {
            ItemStack.of(it.material)
                .withCustomName(Component.text(tr(it.german, it.english), AQUA))
        }
    private val actions = mutableMapOf<Key, (CompoundBinaryTag) -> Unit>()
    private var lastSlot = -1
    private var hint = 0
    private var cooldown = 0
    private var resync = false

    fun refresh() {
        tools.forEachIndexed { i, item -> player.sendPacket(SetPlayerInventorySlotPacket(i, item)) }
        hint = 0
    }

    fun close() {
        if (!player.isOnline) return
        if (actions.isNotEmpty()) player.closeDialog()
        actions.clear()
        player.inventory.update(player)
        player.setHeldItemSlot(original)
        player.sendActionBar(Component.empty())
    }

    fun tick() {
        if (resync) {
            resync = false
            player.inventory.update(player)
            refresh()
        }
        if (cooldown > 0) cooldown--
        val slot = player.heldSlot.toInt()
        if (lastSlot == slot && --hint > 0) return
        lastSlot = slot
        hint = 30
        val tool = Tool.entries[slot]
        val focus = session.selected?.let { "#${it+1}" } ?: session.name ?: tr("Entwurf", "Draft")
        val n = session.draft.nodes.size
        val duration =
            "%.1f s"
                .format(
                    if (de) java.util.Locale.GERMAN else java.util.Locale.ROOT,
                    session.draft.flight?.duration ?: 0.0,
                )
        player.sendActionBar(
            Component.text(tr("Rechtsklick", "Right click"), YELLOW)
                .append(Component.text("  " + tr(tool.german, tool.english), WHITE))
                .append(Component.text("   •   $focus   •   $n   •   $duration", AQUA))
        )
    }

    fun packet(event: PlayerPacketEvent, playing: Boolean) {
        fun use(hand: PlayerHand, sequence: Int) {
            player.sendPacket(AcknowledgeBlockChangePacket(sequence))
            if (hand != PlayerHand.MAIN || playing || cooldown > 0) return
            cooldown = 6
            actions.clear()
            safely { activate(Tool.entries[player.heldSlot.toInt()]) }
        }
        when (val packet = event.packet) {
            is ClientUseItemPacket -> use(packet.hand(), packet.sequence())
            is ClientPlayerBlockPlacementPacket -> {
                resync = true
                use(packet.hand(), packet.sequence())
            }
            is ClientPlayerActionPacket -> {
                player.sendPacket(AcknowledgeBlockChangePacket(packet.sequence()))
                resync = true
            }
            is ClientClickWindowPacket,
            is ClientCreativeInventoryActionPacket,
            is ClientPlaceRecipePacket,
            is ClientPickItemFromBlockPacket,
            is ClientPickItemFromEntityPacket,
            is ClientSelectBundleItemPacket -> resync = true
            is ClientAttackPacket,
            is ClientInteractEntityPacket -> Unit
            else -> return
        }
        event.isCancelled = true
    }

    private fun message(text: String, error: Boolean = false) {
        hint = 42
        player.sendActionBar(Component.text(text, if (error) RED else AQUA))
    }

    private fun safely(action: () -> Unit) {
        try {
            action()
        } catch (e: IllegalArgumentException) {
            message(
                if (de) "Prüfe deine Auswahl und Eingaben."
                else e.message ?: "Check your selection and values.",
                true,
            )
        } catch (e: IOException) {
            message(tr("Dateizugriff fehlgeschlagen.", "File access failed."), true)
        }
    }

    private fun edit(op: String, vararg args: String) {
        val result = session.edit(listOf(op) + args) { player.capturePoint() }
        val count = session.draft.nodes.size
        message(
            if (!de)
                when (op) {
                    "select" -> "Point ${args.first()} selected"
                    else -> result
                }
            else
                when (op) {
                    "save" -> "Als ${session.name}.json gespeichert"
                    "load" -> "${session.name} geladen · $count Punkte"
                    "select" -> "Punkt ${args.first()} ausgewählt"
                    "hide" -> "Strecke ausgeblendet"
                    "show" -> "Strecke eingeblendet"
                    else -> "Deine Strecke · $count Punkte"
                }
        )
    }

    private fun aimed(): Int? {
        val eye = player.position.add(0.0, player.eyeHeight, 0.0)
        val ray = eye.direction()
        return session.draft.nodes
            .mapIndexedNotNull { i, node ->
                val p = node.point.position
                val v = Vec(p.x - eye.x(), p.y - eye.y(), p.z - eye.z())
                val along = v.x() * ray.x() + v.y() * ray.y() + v.z() * ray.z()
                if (along !in 0.1..48.0 || v.sub(ray.mul(along)).length() > 0.45 + along * 0.02)
                    null
                else i to along
            }
            .minByOrNull { it.second }
            ?.first
    }

    private fun activate(tool: Tool) {
        val count = session.draft.nodes.size
        val index = session.selected
        when (tool) {
            Tool.ADD -> edit("add")
            Tool.MENU -> menu()
            Tool.PLAY ->
                if (count < 2)
                    message(tr("Setze zuerst zwei Punkte.", "Add two points first."), true)
                else play.run()
            Tool.SELECT -> {
                val hit = aimed()
                if (hit == null)
                    message(tr("Visiere einen Würfel an.", "Aim at a point cube."), true)
                else edit("select", (hit + 1).toString())
            }
            Tool.NEXT,
            Tool.PREVIOUS -> {
                if (count == 0) {
                    message(tr("Setze zuerst einen Punkt.", "Add a point first."), true)
                    return
                }
                val next =
                    if (tool == Tool.NEXT) ((index ?: -1) + 1) % count
                    else ((index ?: 0) + count - 1) % count
                edit("select", (next + 1).toString())
            }
            else -> {
                val i = index ?: aimed() ?: if (count == 1) 0 else null
                if (i == null) {
                    message(
                        tr("Wähle mit 2, 6 oder 7 einen Punkt.", "Select a point with 2, 6 or 7."),
                        true,
                    )
                    return
                }
                when (tool) {
                    Tool.MOVE -> edit("move", (i + 1).toString())
                    Tool.TARGET -> edit("target", (i + 1).toString())
                    else -> properties(i)
                }
            }
        }
    }

    fun click(event: PlayerCustomClickEvent) {
        val action = actions[event.key] ?: return
        actions.clear()
        safely { action(event.payload as? CompoundBinaryTag ?: CompoundBinaryTag.empty()) }
    }

    private fun button(title: String, action: (CompoundBinaryTag) -> Unit): DialogActionButton {
        val key = Key.key("cinematic", UUID.randomUUID().toString())
        actions[key] = action
        return DialogActionButton(
            Component.text(title),
            null,
            145,
            DialogAction.DynamicCustom(key, null),
        )
    }

    private fun show(
        title: String,
        buttons: List<DialogActionButton>,
        inputs: List<DialogInput> = emptyList(),
    ) {
        val meta =
            DialogMetadata(
                Component.text(title, AQUA),
                null,
                true,
                false,
                DialogAfterAction.CLOSE,
                emptyList(),
                inputs,
            )
        player.showDialog(
            Dialog.MultiAction(
                meta,
                buttons,
                DialogActionButton(Component.text(tr("Schließen", "Close")), null, 145, null),
                2,
            )
        )
    }

    private fun field(id: String, label: String, value: String) =
        DialogInput.Text(id, 260, Component.text(label), true, value, 48, null)

    private fun menu() {
        val i = session.selected
        show(
            tr("Kamera", "Camera") + "  •  " + (session.name ?: tr("Entwurf", "Draft")),
            buildList {
                add(
                    button(tr("Speichern", "Save")) {
                        val name = it.getString("name")
                        if (!session.exists(name)) edit("save", name)
                        else
                            show(
                                "$name.json",
                                listOf(
                                    button(tr("Überschreiben", "Overwrite")) { edit("save", name) },
                                    button(tr("Zurück", "Back")) { menu() },
                                ),
                            )
                    }
                )
                add(button(tr("Laden", "Load")) { edit("load", it.getString("name")) })
                add(button(tr("Übersicht", "Overview")) { edit("overview") })
                add(
                    button(
                        if (session.visible) tr("Ausblenden", "Hide") else tr("Einblenden", "Show")
                    ) {
                        edit(if (session.visible) "hide" else "show")
                    }
                )
                add(button(tr("Rückgängig", "Undo")) { edit("undo") })
                add(button(tr("Neue Strecke", "New route")) { edit("clear") })
                if (i != null) {
                    add(
                        button(tr("Davor einfügen", "Insert before") + " #${i+1}") {
                            edit("insert", (i + 1).toString())
                        }
                    )
                    add(
                        button(tr("Löschen", "Delete") + " #${i+1}") {
                            edit("delete", (i + 1).toString())
                        }
                    )
                }
                add(button(tr("Editor verlassen", "Exit editor")) { leave.run() })
            },
            listOf(field("name", tr("Dateiname", "File name"), session.name ?: "intro")),
        )
    }

    private fun properties(i: Int) {
        val draft = session.draft
        val node = draft.nodes[i]
        val smooth = node.outgoing.easing == Easing.SMOOTHSTEP
        show(
            tr("Punkt", "Point") + " ${i+1}",
            listOf(
                button(tr("Übernehmen", "Apply")) { data ->
                    require(session.draft === draft)
                    fun number(key: String) = data.getString(key).replace(',', '.').toDouble()
                    val easing =
                        when (data.getString("ease")) {
                            "smooth" -> Easing.SMOOTHSTEP
                            "constant" -> Easing.CONSTANT
                            else -> throw IllegalArgumentException("Invalid easing")
                        }
                    session.properties(i, number("speed"), number("hold"), easing)
                    message(tr("Punkt aktualisiert", "Point updated"))
                },
                button(tr("Übersicht", "Overview")) { edit("overview") },
            ),
            listOf(
                field(
                    "speed",
                    tr("Tempo (Blöcke/s)", "Speed (blocks/s)"),
                    node.outgoing.speed.toString(),
                ),
                field("hold", tr("Halten (s)", "Hold (s)"), node.point.holdSeconds.toString()),
                DialogInput.SingleOption(
                    "ease",
                    260,
                    listOf(
                        DialogInput.SingleOption.Option(
                            "constant",
                            Component.text(tr("Konstant", "Constant")),
                            !smooth,
                        ),
                        DialogInput.SingleOption.Option(
                            "smooth",
                            Component.text(tr("Sanft", "Smooth")),
                            smooth,
                        ),
                    ),
                    Component.text(tr("Übergang", "Easing")),
                    true,
                ),
            ),
        )
    }
}
