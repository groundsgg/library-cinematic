import gg.grounds.cinematic.audio.AudioBus
import gg.grounds.cinematic.audio.AudioClip
import gg.grounds.cinematic.audio.AudioTrack
import gg.grounds.cinematic.core.Vec3
import gg.grounds.cinematic.dialogue.DialogueLine
import gg.grounds.cinematic.dialogue.DialogueMode
import gg.grounds.cinematic.dialogue.DialoguePanel
import gg.grounds.cinematic.dialogue.DialoguePort
import gg.grounds.cinematic.dialogue.DialoguePrompt
import gg.grounds.cinematic.dialogue.DialogueResult
import gg.grounds.cinematic.dialogue.DialogueTrack
import gg.grounds.cinematic.minestom.media.VanillaAudio
import gg.grounds.cinematic.scene.CompiledCinematic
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

    fun track(
        plan: CompiledCinematic,
        lines: List<DialogueLine>,
        onReply: (DialogueResult) -> Unit,
    ): DialogueTrack {
        val german =
            mapOf(
                "place" to "Marktplatz",
                "intro" to "Die Wache kommt aus dem Tor.",
                "welcome" to "Willkommen auf dem Markt!",
                "where" to "Wohin möchtest du gehen?",
                "gate" to "Zum Tor",
                "square" to "Zum Platz",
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

internal fun marketSounds(player: Player, plan: CompiledCinematic): AudioTrack =
    AudioTrack(
        plan,
        listOf(
            AudioClip("gate", AudioBus.EFFECT, 2.4, 3.3, position = Vec3(36.5, 65.0, 30.0)),
            AudioClip(
                "step",
                AudioBus.EFFECT,
                3.0,
                7.0,
                actor = "guard",
                period = 0.45,
                volume = 0.7,
            ),
        ),
        player.locale ?: Locale.ENGLISH,
        { id, _ ->
            when (id) {
                "gate" -> "minecraft:block.wooden_door.open"
                "step" -> "minecraft:block.stone.step"
                else -> null
            }
        },
        VanillaAudio(player, Vec.ZERO),
    )
