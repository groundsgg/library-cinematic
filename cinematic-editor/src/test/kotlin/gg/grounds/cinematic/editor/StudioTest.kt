package gg.grounds.cinematic.editor

import gg.grounds.cinematic.asset.DraftFiles
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.scene.Cue
import gg.grounds.cinematic.scene.CueOutput
import gg.grounds.cinematic.scene.CueSound
import gg.grounds.cinematic.scene.CueTrack
import gg.grounds.cinematic.scene.PreviewClock
import gg.grounds.cinematic.scene.SceneCue
import java.nio.file.Files
import java.util.UUID
import kotlin.test.*

class StudioTest {
    private val eye = Vec3(0.0, 0.0, 0.0)
    private val end = Vec3(0.0, 10.0, 0.0)
    private val draft =
        CameraDraft(listOf(CameraNode(Point(eye, end, 5.0)), CameraNode(Point(end, eye))))

    @Test
    fun loopStepAndRateKeepAnAbsoluteClock() {
        val clock = PreviewClock(draft.compile())
        clock.loop(1.0, 3.0)
        clock.speed = 2.0
        assertEquals(1.0, clock.tick(0))
        assertEquals(1.5, clock.tick(2250000000L))
        assertEquals(1L, clock.wraps)
        clock.step(-1)
        assertEquals(1.45, clock.tick(8000000000L), 1e-6)
        clock.seek(0.0)
        assertNull(clock.range)
        clock.resume()
        assertEquals(0.0, clock.tick(9000000000L))
        assertFailsWith<IllegalArgumentException> { clock.speed = Double.NaN }
        assertFailsWith<IllegalArgumentException> { clock.loop(2.0, 1.0) }
        assertFailsWith<IllegalArgumentException> { clock.seek(-1.0) }
    }

    @Test
    fun verticalGuideAndIndependentGaze() {
        assertEquals(8, frustum(eye, end).size)
        assertTrue(routeGeometry(draft, 0, false, false).isEmpty())
        assertTrue(
            routeGeometry(draft, 0, false, true).filterIsInstance<Label>().single().kind ==
                Kind.TARGET
        )
        assertTrue(
            routeGeometry(draft, 0, true, false).none { it is Label && it.kind == Kind.TARGET }
        )
    }

    @Test
    fun exclusiveClaimsAndAtomicRecovery() {
        val root = Files.createTempDirectory("studio")
        try {
            val workspace = StudioFiles(root)
            val other = StudioFiles(root)
            val owner = UUID.randomUUID()
            requireNotNull(workspace.claim("market")).use {
                assertNull(other.claim("market"))
                workspace.checkpoint(owner, draft)
                Files.writeString(root.resolve("draft-interrupted.tmp"), "{")
                assertEquals(draft.toJson(), other.recover(owner).toJson())
                assertFailsWith<IllegalArgumentException> { other.recover(UUID.randomUUID()) }
            }
            requireNotNull(other.claim("market")).close()
            assertFailsWith<IllegalArgumentException> { workspace.claim("../bad") }
            workspace.discard(owner)
            assertFailsWith<IllegalArgumentException> { other.recover(owner) }
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun historyBranchesAndDocumentBoundaries() {
        val root = Files.createTempDirectory("history")
        try {
            val editor = RouteEditor(DraftFiles(root))
            editor.recover(draft)
            fun run(op: String) = editor.edit(op.split(" ")) { error("unexpected") }
            run("save market")
            run("delete 2")
            run("clear")
            run("undo")
            run("undo")
            assertSame(draft, editor.draft)
            run("redo")
            assertEquals(1, editor.draft.nodes.size)
            run("clear")
            assertFalse(editor.canRedo)
            run("load market")
            assertFalse(editor.canUndo)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun repeatedScrubbingNeverEmitsOneShots() {
        val sounds = mutableListOf<String>()
        val output =
            object : CueOutput {
                override fun sound(key: String) {
                    sounds += key
                }

                override fun effects(names: List<String>) {}

                override fun caption(text: String) {}
            }
        val cue =
            Cue(caption = "Hi", sound = CueSound.CLICK, scene = SceneCue(event = "studio:marker"))
        val plan = CameraDraft(draft.nodes.map { it.copy(cue = cue) }).compile()
        val track = CueTrack(plan, output)
        repeat(5) {
            track.seek(plan.duration)
            assertEquals("Hi", track.captionAt(plan.duration))
            track.seek(0.0)
            track.advance(0.0)
        }
        assertTrue(sounds.isEmpty())
        track.advance(plan.duration)
        assertEquals(1, sounds.size)
    }
}
