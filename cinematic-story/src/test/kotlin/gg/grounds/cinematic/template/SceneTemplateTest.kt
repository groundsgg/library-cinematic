package gg.grounds.cinematic.template

import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.ActorSource
import gg.grounds.cinematic.actor.FocusKey
import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.actor.Waypoint
import gg.grounds.cinematic.audio.AudioBus
import gg.grounds.cinematic.audio.AudioClip
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.dialogue.DialogueLine
import gg.grounds.cinematic.dialogue.DialogueMode
import gg.grounds.cinematic.dialogue.DialoguePanel
import gg.grounds.cinematic.dialogue.DialoguePrompt
import gg.grounds.cinematic.dialogue.DialogueTrack
import gg.grounds.cinematic.dialogue.LineText
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import kotlin.test.*

class SceneTemplateTest {
    private val origin = Vec3(10.0, 2.0, 10.0)
    private val end = Vec3(12.0, 2.0, 10.0)
    private val target = Vec3(50.0, 65.0, 50.0)
    private val actor =
        Actor(
            "host",
            "original",
            listOf(Waypoint(origin), Waypoint(end)),
            gaze =
                listOf(
                    FocusKey(0.0, "fixed", offset = end),
                    FocusKey(1.0, "camera", offset = Vec3(1.0, 0.0, 0.0)),
                ),
        )
    private val nodes =
        listOf(
            CameraNode(Point(Vec3(10.0, 4.0, 14.0), origin, 2.0)),
            CameraNode(Point(Vec3(12.0, 4.0, 14.0), end)),
        )
    private val source =
        CameraDraft(
                nodes,
                stage =
                    Stage(
                        listOf(actor),
                        listOf(FocusKey(1.0, "host", "feet", Vec3(0.0, 0.0, 1.0))),
                    ),
            )
            .compile()
    private val text = SceneSlot("text", LineText::class.java)
    private val loudness = SceneSlot("gain", Double::class.java) { it in 0.0..1.0 }
    private val location = SceneSlot("location", Vec3::class.java)
    private val template =
        SceneTemplate(
            source,
            origin,
            setOf("host"),
            listOf(text, loudness, location),
            { v -> listOf(DialogueLine(0.0, v[text], DialogueMode.SPATIAL, 1.0, "host")) },
            { v ->
                listOf(
                    AudioClip(
                        "fixed",
                        AudioBus.EFFECT,
                        0.0,
                        1.0,
                        position = v[location],
                        volume = v[loudness],
                    ),
                    AudioClip("voice", AudioBus.SPEECH, 0.0, 1.0, actor = "host"),
                )
            },
        )
    private val roles = mapOf("host" to SceneActor(ActorSource.MODEL, "baker"))
    private val values =
        mapOf("text" to LineText("bread", "Bread"), "gain" to .5, "location" to end)

    private fun near(expected: Vec3, actual: Vec3) =
        assertEquals(
            0.0,
            Math.hypot(
                Math.hypot(expected.x - actual.x, expected.y - actual.y),
                expected.z - actual.z,
            ),
            1e-8,
        )

    @Test
    fun independentBindingsAndRigidPlacement() {
        val first = template.instantiate(target, 90.0, roles, values)
        val second =
            template.instantiate(
                origin,
                -90.0,
                mapOf("host" to SceneActor(ActorSource.MODEL, "smith")),
                values + mapOf("text" to LineText("axe", "Axe"), "gain" to .8),
            )
        assertEquals("bread", first.dialogue.single().text?.id)
        assertEquals("axe", second.dialogue.single().text?.id)
        assertEquals(.5, first.audio.first().volume)
        assertEquals(.8, second.audio.first().volume)
        assertEquals("baker", first.plan.stage.actors.single().reference)
        assertEquals("smith", second.plan.stage.actors.single().reference)
        assertEquals("original", source.stage.actors.single().reference)
        assertEquals(source.duration, first.plan.duration)
        assertEquals(source.arrivals, first.plan.arrivals)
        near(Vec3(46.0, 67.0, 50.0), first.plan.sample(0.0).position)
        near(target, first.plan.sample(0.0).lookAt)
        near(Vec3(49.0, 65.0, 52.0), first.plan.sample(1.0).lookAt)
        near(Vec3(14.0, 4.0, 10.0), second.plan.sample(0.0).position)
        val host = first.plan.stage.actors.single()
        near(Vec3(50.0, 65.0, 51.0), host.root(.5).position)
        assertEquals(90.0, host.root(0.0).yaw)
        near(Vec3(50.0, 65.0, 52.0), host.gaze.first().offset)
        near(Vec3(0.0, 0.0, 1.0), host.gaze.last().offset)
        near(host.gaze.first().offset, first.audio.first().position!!)
        assertEquals("host", first.audio.last().actor)
        near(end, actor.gaze.first().offset)
        near(origin, source.sample(0.0).lookAt)
    }

    @Test
    fun panAndLiveLookupsUseDestinationSpace() {
        val pan = Pan(listOf(PanKey(0.0, 0.0, 0.0)))
        val plan =
            SceneTemplate(CameraDraft(nodes, pan).compile(), origin).instantiate(target, 90.0).plan
        near(Vec3(45.0, 67.0, 50.0), plan.sample(0.0).lookAt)
        val placed = template.instantiate(target, 90.0, roles, values)
        near(Vec3(49.0, 65.0, 50.0), placed.plan.sample(1.0, null) { _, _, _ -> target }.lookAt)
    }

    @Test
    fun invalidInputsFailBeforePlayback() {
        for (input in
            listOf(
                values - "gain",
                values + ("gain" to "loud"),
                values + ("gain" to 3.0),
                values + ("extra" to false),
            )) {
            assertFailsWith<IllegalArgumentException> {
                template.instantiate(target, 0.0, roles, input)
            }
        }
        assertFailsWith<IllegalArgumentException> { template.instantiate(target, inputs = values) }
        assertFailsWith<IllegalArgumentException> {
            template.instantiate(
                target,
                0.0,
                mapOf("host" to SceneActor(ActorSource.WORLD, "baker")),
                values,
            )
        }
        assertFailsWith<IllegalArgumentException> {
            template.instantiate(target, Double.NaN, roles, values)
        }
        assertFailsWith<IllegalArgumentException> {
            SceneTemplate(
                    source,
                    origin,
                    audio = { listOf(AudioClip("s", AudioBus.EFFECT, 0.0, 1.0, actor = "absent")) },
                )
                .instantiate(target)
        }
        assertFailsWith<IllegalArgumentException> {
            SceneTemplate(
                    source,
                    origin,
                    dialogue = {
                        listOf(
                            DialogueLine(
                                0.0,
                                LineText("x", "X"),
                                DialogueMode.SPATIAL,
                                1.0,
                                "absent",
                            )
                        )
                    },
                )
                .instantiate(target)
        }
    }

    @Test
    fun overlappingViewersKeepTheirOwnSpeakerAndCursor() {
        val left = template.instantiate(target, 90.0, roles, values)
        val right =
            template.instantiate(origin, -90.0, roles, values + ("text" to LineText("axe", "Axe")))
        val messages = mutableListOf<DialoguePrompt>()
        val released = mutableListOf<String>()
        fun track(scene: SceneInstance) =
            DialogueTrack(
                scene.plan,
                scene.dialogue,
                { java.util.Locale.ENGLISH },
                { _, _ -> null },
                { prompt ->
                    messages += prompt
                    object : DialoguePanel {
                        override fun close() {
                            released += requireNotNull(prompt.text)
                        }
                    }
                },
                {},
            )
        val one = track(left)
        val two = track(right)
        one.frame(0.0, 0, null)
        two.frame(.5, 0, null)
        near(Vec3(50.0, 66.62, 50.0), messages[0].head!!)
        near(Vec3(10.0, 3.62, 9.0), messages[1].head!!)
        one.close()
        assertEquals(listOf("Bread"), released)
        assertEquals("host", two.speaker)
        two.close()
        assertEquals(listOf("Bread", "Axe"), released)
    }
}
