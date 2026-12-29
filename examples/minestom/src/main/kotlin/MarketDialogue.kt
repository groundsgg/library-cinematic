import gg.grounds.cinematic.core.Vec3
import gg.grounds.cinematic.editor.*
import java.util.Locale
import java.util.UUID
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.*
import net.minestom.server.network.packet.server.play.*
import net.minestom.server.network.packet.server.play.data.PositionPath

/** One viewer's sample adapter. Commands are fixed by the host, never read from a translation. */
class MarketDialogue(private val player: Player) : DialoguePort {
    private var question: DialoguePrompt? = null

    fun answer(id: String) {
        question?.answer(id)
    }

    fun cancel() {
        question?.cancel()
    }

    fun track(plan: CompiledCinematic, onReply: (DialogueResult) -> Unit): DialogueTrack {
        val german =
            mapOf(
                "place" to "Marktplatz",
                "intro" to "Die Wache kommt aus dem Tor.",
                "welcome" to "Willkommen auf dem Markt!",
                "where" to "Wohin möchtest du gehen?",
                "gate" to "Zum Tor",
                "square" to "Zum Platz",
            )
        val lines =
            listOf(
                DialogueLine(.7, LineText("place", "Market square"), DialogueMode.SUBTITLE, 1.3),
                DialogueLine(
                    2.1,
                    LineText("intro", "The guard steps through the gate."),
                    DialogueMode.NARRATOR,
                    2.4,
                ),
                DialogueLine(
                    5.0,
                    LineText("welcome", "Welcome to the market!"),
                    DialogueMode.SPATIAL,
                    1.8,
                    "guard",
                ),
                DialogueLine(
                    7.0,
                    LineText("where", "Where would you like to go?"),
                    DialogueMode.INTERACTIVE,
                    30.0,
                    "guard",
                    listOf(LineText("gate", "To the gate"), LineText("square", "To the square")),
                ),
            )
        return DialogueTrack(
            plan,
            lines,
            { player.locale ?: Locale.ENGLISH },
            { locale, id -> if (locale.language == "de") german[id] else null },
            this,
            onReply,
        )
    }

    override fun open(prompt: DialoguePrompt): DialoguePanel {
        val text = Component.text(prompt.text)
        val mode = prompt.line.mode
        // Chat remains readable if a label is occluded or the action bar is hidden.
        var message = if (prompt.choices.isEmpty()) text else text.appendNewline()
        for ((id, label) in prompt.choices) {
            val command = if (id == "gate") "/gate" else "/square"
            message =
                message.append(
                    Component.text("  [$label · $command]", NamedTextColor.AQUA)
                        .clickEvent(ClickEvent.runCommand(command))
                )
        }
        player.sendMessage(message)
        if (mode == DialogueMode.SUBTITLE) player.sendActionBar(text)
        val id = if (mode == DialogueMode.SPATIAL) Entity.generateId() else null
        fun pos(v: Vec3) = Pos(v.x, v.y + .65, v.z)
        if (id != null) {
            player.sendPacket(
                SpawnEntityPacket(
                    id,
                    UUID.randomUUID(),
                    EntityType.TEXT_DISPLAY,
                    pos(checkNotNull(prompt.head)),
                    0f,
                    0,
                    Vec.ZERO,
                )
            )
            try {
                player.sendPacket(
                    EntityMetaDataPacket(
                        id,
                        mapOf(
                            MetadataDef.TextDisplay.TEXT.index() to Metadata.Component(text),
                            MetadataDef.Display.BILLBOARD_CONSTRAINTS.index() to Metadata.Byte(3),
                        ),
                    )
                )
            } catch (e: Exception) {
                player.sendPacket(DestroyEntitiesPacket(id))
                throw e
            }
        }
        if (mode == DialogueMode.INTERACTIVE) question = prompt
        return object : DialoguePanel {
            override fun move(head: Vec3?) {
                if (id != null && head != null)
                    player.sendPacket(
                        EntityPositionSyncPacket(
                            id,
                            PositionPath.Linear(pos(head)),
                            0f,
                            0f,
                            0f,
                            false,
                        )
                    )
            }

            override fun close() {
                if (question === prompt) question = null
                if (!player.isOnline) return
                if (id != null) player.sendPacket(DestroyEntitiesPacket(id))
                if (mode == DialogueMode.SUBTITLE) player.sendActionBar(Component.empty())
            }
        }
    }
}
