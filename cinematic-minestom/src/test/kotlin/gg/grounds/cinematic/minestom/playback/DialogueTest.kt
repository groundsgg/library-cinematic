package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.actor.Waypoint
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.dialogue.DialogueLine
import gg.grounds.cinematic.dialogue.DialogueMode
import gg.grounds.cinematic.dialogue.DialoguePanel
import gg.grounds.cinematic.dialogue.DialoguePrompt
import gg.grounds.cinematic.dialogue.DialogueResult
import gg.grounds.cinematic.dialogue.DialogueTrack
import gg.grounds.cinematic.dialogue.LineText
import gg.grounds.cinematic.dialogue.ReplyKind
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import java.util.Locale
import kotlin.test.*
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec

class DialogueTest {
    val a = Vec3(0.0, 65.0, 0.0)
    val b = Vec3(4.0, 65.0, 0.0)
    val plan = CameraDraft(listOf(CameraNode(Point(a, b, 3.0)), CameraNode(Point(b, a)))).compile()
    var online = true
    var returned = 0
    var closed = 0
    val replies = mutableListOf<DialogueResult>()
    lateinit var question: DialoguePrompt

    private fun playback(at: Double = 1.0): Playback {
        val view =
            object : BoundCameraView {
                override fun attached() = online

                override fun prepare(position: Pos) = true

                override fun show(position: Pos) {}

                override fun move(position: Pos) {}

                override fun close() {
                    closed++
                }
            }
        val line =
            DialogueLine(
                at,
                LineText("question", "Where?"),
                DialogueMode.INTERACTIVE,
                5.0,
                choices = listOf(LineText("gate", "Gate")),
            )
        val track =
            DialogueTrack(
                plan,
                listOf(line),
                { Locale.GERMAN },
                { locale, key ->
                    if (locale == Locale.GERMAN && key == "question") "Wohin?" else null
                },
                { q ->
                    question = q
                    object : DialoguePanel {
                        override fun close() {
                            returned++
                        }
                    }
                },
                { replies += it },
            )
        return Playback(plan, Vec.ZERO, view).bindDialogue(track)
    }

    @Test
    fun delayedFrameAndAnswer() {
        val p = playback()
        p.tick(0)
        p.tick(9_000_000_000)
        assertTrue(p.paused)
        assertEquals(1.0, p.seconds)
        assertEquals("Wohin?", question.text)
        assertEquals("Gate", question.choices["gate"])
        assertFalse(question.answer("other"))
        p.resume()
        assertTrue(p.paused)
        assertTrue(question.answer("gate"))
        assertFalse(question.cancel())
        p.tick(10_000_000_000)
        assertEquals(0, closed)
        assertFalse(p.paused)
        p.tick(10_500_000_000)
        assertEquals(1.5, p.seconds)
        assertEquals("gate", replies.single().answer)
        p.close()
        assertEquals(1, returned)
        assertEquals(1, closed)
    }

    @Test
    fun allExitPathsInvalidatePrompts() {
        for (reason in
            listOf(
                ReplyKind.CANCELLED,
                ReplyKind.SKIPPED,
                ReplyKind.TIMEOUT,
                ReplyKind.DISCONNECTED,
            )) {
            val test = DialogueTest()
            val p = test.playback(0.0)
            p.tick(0)
            when (reason) {
                ReplyKind.SKIPPED -> p.skip()
                ReplyKind.CANCELLED -> test.question.cancel()
                ReplyKind.DISCONNECTED -> test.online = false
                else -> Unit
            }
            p.tick(if (reason == ReplyKind.TIMEOUT) 5_000_000_000L else 1L)
            p.close()
            p.close()
            assertFalse(test.question.answer("gate"))
            assertEquals(reason, test.replies.single().kind)
            assertNull(test.replies.single().answer)
            assertEquals(1, test.returned)
            assertEquals(1, test.closed)
        }
    }

    @Test
    fun changingLanguageAndMovingSpeakerUseViewerLocalState() {
        val actor = Actor("guard", "guard", listOf(Waypoint(a), Waypoint(b)))
        val stage = Stage(listOf(actor))
        val scene =
            CameraDraft(
                    listOf(CameraNode(Point(a, b, 3.0)), CameraNode(Point(b, a))),
                    stage = stage,
                )
                .compile()
        val text = LineText("line", "Hello")
        val lines =
            listOf(
                DialogueLine(0.0, text, DialogueMode.NARRATOR, 1.0),
                DialogueLine(1.0, text, DialogueMode.SPATIAL, 2.0, "guard"),
            )
        var locale = Locale.ENGLISH
        val shown = mutableListOf<String>()
        val heads = mutableListOf<Vec3>()
        val track =
            DialogueTrack(
                scene,
                lines,
                { locale },
                { language, _ -> if (language == Locale.GERMAN) "Hallo" else null },
                { q ->
                    shown += requireNotNull(q.text)
                    object : DialoguePanel {
                        override fun move(head: Vec3?) {
                            head?.let { heads += it }
                        }

                        override fun close() {
                            returned++
                        }
                    }
                },
                { error("Unexpected answer") },
            )
        track.frame(0.0, 0, null)
        locale = Locale.GERMAN
        track.frame(1.0, 1000000000, null)
        track.frame(1.5, 1500000000, null)
        assertEquals(listOf("Hello", "Hallo"), shown)
        assertTrue(heads.last().x > heads.first().x)
        track.close()
        assertEquals(2, returned)
    }
}
