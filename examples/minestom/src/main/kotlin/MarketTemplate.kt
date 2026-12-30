import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.ActorSource
import gg.grounds.cinematic.actor.FocusKey
import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.actor.Waypoint
import gg.grounds.cinematic.audio.AudioBus
import gg.grounds.cinematic.audio.AudioClip
import gg.grounds.cinematic.audio.AudioTrack
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.dialogue.DialogueLine
import gg.grounds.cinematic.dialogue.DialogueMode
import gg.grounds.cinematic.dialogue.DialogueTrack
import gg.grounds.cinematic.dialogue.LineText
import gg.grounds.cinematic.minestom.media.VanillaAudio
import gg.grounds.cinematic.minestom.playback.DisplayCamera
import gg.grounds.cinematic.minestom.playback.Playback
import gg.grounds.cinematic.npc.NpcActors
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.template.SceneActor
import gg.grounds.cinematic.template.SceneSlot
import gg.grounds.cinematic.template.SceneTemplate
import java.util.Locale
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.Player
import net.minestom.server.item.Material

/** Two vendors on opposite sides of the street share one close-up and conversation timeline. */
internal object MarketTemplate {
    private val reply = SceneSlot("reply", LineText::class.java)
    private val volume = SceneSlot("volume", Double::class.java) { it in 0.0..1.0 }
    private val zero = Vec3(0.0, 0.0, 0.0)
    private val head = Vec3(0.0, 1.65, 0.0)
    private val vendor =
        Actor(
            "vendor",
            "placeholder",
            listOf(Waypoint(zero)),
            gaze = listOf(FocusKey(0.0, "camera")),
        )
    private val draft =
        CameraDraft(
            listOf(
                CameraNode(
                    Point(Vec3(-1.4, 2.1, 4.7), head),
                    Leg(speed = .65, easing = Easing.SMOOTHSTEP),
                ),
                CameraNode(Point(Vec3(.35, 1.7, 3.3), head, 2.5)),
            ),
            stage = Stage(listOf(vendor)),
        )
    private val template =
        SceneTemplate(
            draft.compile(),
            zero,
            setOf("vendor"),
            listOf(reply, volume),
            dialogue = { values ->
                listOf(
                    DialogueLine(
                        .2,
                        LineText("offer", "What are you selling?"),
                        DialogueMode.SUBTITLE,
                        1.7,
                    ),
                    DialogueLine(2.0, values[reply], DialogueMode.SPATIAL, 3.0, "vendor"),
                )
            },
            audio = { values ->
                listOf(
                    AudioClip(
                        "trade",
                        AudioBus.EFFECT,
                        2.0,
                        3.0,
                        actor = "vendor",
                        volume = values[volume],
                    )
                )
            },
        )
    private val baker =
        template.instantiate(
            Vec3(33.7, 65.0, 34.5),
            -90.0,
            mapOf("vendor" to SceneActor(ActorSource.MODEL, "baker")),
            mapOf("reply" to LineText("bread", "Fresh bread for your journey!"), "volume" to .6),
        )
    private val smith =
        template.instantiate(
            Vec3(39.3, 65.0, 34.5),
            90.0,
            mapOf("vendor" to SceneActor(ActorSource.MODEL, "smith")),
            mapOf("reply" to LineText("tools", "I forged this axe for you."), "volume" to .8),
        )
    private val de =
        mapOf(
            "offer" to "Was verkaufst du?",
            "bread" to "Frisches Brot für deine Reise!",
            "tools" to "Diese Axt habe ich für dich geschmiedet.",
        )

    fun play(player: Player, terrain: DisplayCamera.Terrain, bakery: Boolean): Playback {
        val scene = if (bakery) baker else smith
        val locale = player.locale ?: Locale.ENGLISH
        val dialogue =
            DialogueTrack(
                scene.plan,
                scene.dialogue,
                { locale },
                { lang, key -> if (lang.language == "de") de[key] else null },
                MarketDialogue(player),
                {},
            )
        return Playback.sequence(scene.plan, Vec.ZERO, player, terrain)
            .bindDialogue(dialogue)
            .bindAudio {
                AudioTrack(
                    it,
                    scene.audio,
                    locale,
                    { _, _ -> "minecraft:entity.villager.yes" },
                    VanillaAudio(player, Vec.ZERO),
                )
            }
            .bindActors(
                NpcActors()
                    .provider({ role ->
                        MarketGuard(
                            player,
                            if (role.reference == "baker") Material.BREAD else Material.IRON_AXE,
                        )
                    })
            )
    }
}
