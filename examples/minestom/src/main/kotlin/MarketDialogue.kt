import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.actor.Waypoint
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
import gg.grounds.cinematic.dialogue.LineText
import gg.grounds.cinematic.minestom.media.VanillaAudio
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.scene.CompiledCinematic
import gg.grounds.cinematic.story.JoinMode
import gg.grounds.cinematic.story.StoryGraph
import gg.grounds.cinematic.story.StoryLink
import gg.grounds.cinematic.story.StoryScene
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

internal fun marketStory(entry: CompiledCinematic): StoryGraph {
    val guard = Actor("guard", "guard", listOf(Waypoint(Vec3(36.5, 65.0, 34.5))))
    fun ending(start: Vec3, end: Vec3, focus: Vec3, speed: Double): StoryScene {
        val nodes =
            listOf(
                CameraNode(
                    gg.grounds.cinematic.core.Point(start, focus),
                    gg.grounds.cinematic.core.Leg(speed = speed),
                ),
                CameraNode(gg.grounds.cinematic.core.Point(end, focus)),
            )
        return StoryScene(CameraDraft(nodes, stage = Stage(listOf(guard))).compile())
    }
    val routes =
        mapOf(
            "gate" to StoryLink("gate", JoinMode.TRAVEL, 1.5, setOf("guard")),
            "square" to StoryLink("square", keepActors = setOf("guard")),
        )
    return StoryGraph(
        "market",
        mapOf(
            "market" to StoryScene(entry, branches = routes),
            "gate" to
                ending(Vec3(38.0, 67.0, 36.0), Vec3(36.5, 66.8, 31.0), Vec3(36.5, 67.0, 28.0), 1.3),
            "square" to
                ending(Vec3(30.0, 72.0, 40.0), Vec3(40.0, 70.0, 41.0), Vec3(36.5, 65.0, 35.0), 2.5),
        ),
    )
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
