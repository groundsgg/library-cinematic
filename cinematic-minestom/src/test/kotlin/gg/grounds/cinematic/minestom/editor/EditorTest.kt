package gg.grounds.cinematic.minestom.editor

import gg.grounds.cinematic.asset.CinematicFiles
import gg.grounds.cinematic.asset.DraftFiles
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.Cue
import gg.grounds.cinematic.scene.CueSound
import gg.grounds.cinematic.scene.Grade
import gg.grounds.cinematic.scene.Timeline
import gg.grounds.cinematic.scene.Transition
import java.nio.file.Path
import kotlin.test.*
import org.junit.jupiter.api.io.TempDir

class EditorTest {
    @TempDir lateinit var root: Path
    private val session by lazy { EditorSession(DraftFiles(root)) }

    private fun edit(command: String, x: Double = 0.0) {
        session.edit(command.split(" ")) { Point(Vec3(x, 0.0, 0.0), Vec3(x, 0.0, 5.0)) }
    }

    @Test
    fun sharedTargetIsAtomicAndSurvivesPlaybackAndStorage() {
        for (i in 0..3) edit("add", i.toDouble())
        edit("hold 2 1")
        edit("select 2")
        val before = session.draft
        val target = Vec3(4.0, 2.0, 1.0)
        session.aim(1..2, target)
        val after = session.draft
        assertEquals(1, session.selected)
        assertEquals(before.nodes.first(), after.nodes.first())
        assertEquals(before.nodes.last(), after.nodes.last())
        val flight = requireNotNull(after.flight)
        assertEquals(before.flight!!.duration, flight.duration)
        assertEquals(target, flight.sample(flight.arrivals[2] - 0.1).lookAt)
        assertEquals(after.nodes, CameraDraft.fromJson(after.toJson()).nodes)
        for (range in listOf(2..1, -1..1, 0..4, 0..3)) {
            assertFailsWith<IllegalArgumentException> {
                session.aim(range, before.nodes.last().point.position)
            }
            assertSame(after, session.draft)
        }
        session.aim(1..2, target)
        edit("undo")
        assertEquals(before.nodes, session.draft.nodes)
    }

    @Test
    fun timelineFollowsEditsAndCutsWithoutSkippingCues() {
        for (i in 0..3) edit("add", i * 5.0)
        val cue = Cue("Hello", CueSound.WIND, Grade.NOIR, Transition.BARS_IN)
        session.timeline(1, cue, true)
        edit("speed 1 10")
        edit("hold 2 0.25")
        edit("save test")
        edit("load test")
        assertEquals(cue, session.draft.nodes[1].cue)
        val flight = requireNotNull(session.draft.flight)
        assertEquals(listOf(0.0, 0.5, 1.75, 2.75), flight.arrivals)
        assertEquals(5.0, flight.sample(1.749).position.x)
        assertEquals(10.0, flight.sample(1.75).position.x)
        flight.segments(0.025) { a, b -> assertTrue(b.x <= 5.0 || a.x >= 10.0) }
        val fired = mutableListOf<Int>()
        val timeline = Timeline(session.draft)
        for (t in listOf(0.0, 0.0, 2.1, 3.0, 3.0)) timeline.advance(t) { i, _ -> fired.add(i) }
        assertEquals(listOf(0, 1, 2, 3), fired)
        edit("insert 1", -5.0)
        assertEquals(cue, session.draft.nodes[2].cue)
        session.timeline(2, Cue(), false)
        edit("undo")
        assertEquals(cue, session.draft.nodes[2].cue)
        session.properties(2, 5.0, 0.1, Easing.SMOOTHSTEP, false)
        assertFalse(session.draft.nodes[2].outgoing.cut)
        assertEquals(cue, session.draft.nodes[2].cue)
        edit("undo")
        assertTrue(session.draft.nodes[2].outgoing.cut)
        assertFailsWith<IllegalArgumentException> { Cue("x".repeat(65)) }
    }

    @Test
    fun timingAndPoseSurviveRoundTrip() {
        edit("add")
        edit("add", 10.0)
        edit("insert 2", 3.0)
        edit("hold 2 1")
        edit("move 2", 4.0)
        edit("speed 1 2")
        edit("ease 1 smooth")
        val expected = session.draft
        val expectedFlight = requireNotNull(expected.flight)
        assertEquals(4.2, expectedFlight.duration, 1e-6)
        assertEquals(0.625, expectedFlight.sample(0.5).position.x, 1e-4)
        edit("save bridge")
        edit("clear")
        edit("load bridge")
        assertEquals(expected.nodes, session.draft.nodes)
        for (i in 0..84) assertEquals(
            expectedFlight.sample(i / 20.0),
            session.draft.flight!!.sample(i / 20.0),
        )
        edit("delete 2")
        assertEquals(2, session.draft.nodes.size)
        edit("undo")
        assertEquals(expected.nodes, session.draft.nodes)
    }

    @Test
    fun rejectedChangesLeaveDraftAndUndoIntact() {
        edit("add")
        edit("add", 5.0)
        val before = session.draft
        root.resolve("bad.json").toFile().writeText("{")
        for (command in
            listOf(
                "add",
                "load bad",
                "save ../escape",
                "speed 1 NaN",
                "hold 2 -1",
                "ease 1 x",
                "move 0",
                "delete 3",
                "insert 8",
            )) {
            assertFailsWith<IllegalArgumentException> { edit(command, 5.0) }
            assertSame(before, session.draft)
        }
        edit("undo")
        assertEquals(1, session.draft.nodes.size)
    }

    @Test
    fun rejectsUnknownSchemaAndInvalidPositions() {
        edit("add")
        val json = session.draft.toJson()
        for (bad in
            listOf(
                json.replace("\"version\": 1", "\"version\": 2"),
                json.replace("0.0", "1e999"),
                "null",
            )) {
            assertFailsWith<IllegalArgumentException> { CameraDraft.fromJson(bad) }
        }
    }

    @Test
    fun changingTheTargetDoesNotMoveTheCamera() {
        edit("add", 1.0)
        edit("add", 5.0)
        edit("select 1")
        edit("target 1", 8.0)
        val point = session.draft.nodes.first().point
        assertEquals(Vec3(1.0, 0.0, 0.0), point.position)
        assertEquals(Vec3(8.0, 0.0, 0.0), point.lookAt)
        assertFailsWith<IllegalArgumentException> { edit("target 1", 1.0) }
        edit("overview")
        edit("undo")
        assertEquals(Vec3(1.0, 0.0, 5.0), session.draft.nodes.first().point.lookAt)
    }

    @Test
    fun propertiesAreOneUndoableEdit() {
        edit("add")
        edit("add", 4.0)
        val before = session.draft
        assertFailsWith<IllegalArgumentException> {
            session.properties(0, 0.0, 2.0, Easing.SMOOTHSTEP)
        }
        assertSame(before, session.draft)
        session.properties(0, 2.0, 1.5, Easing.SMOOTHSTEP)
        assertEquals(3.5, session.draft.flight!!.duration)
        assertEquals(Easing.SMOOTHSTEP, session.draft.nodes.first().outgoing.easing)
        edit("undo")
        assertSame(before, session.draft)
    }

    @Test
    fun panEditsSurviveTimingUndoAndExport() {
        edit("add")
        edit("add", 5.0)
        edit("select 2")
        edit("pan end")
        edit("pan 0")
        session.recordPan(PanKey(1.0, 90.0, 0.0), Easing.CONSTANT)
        assertEquals(1, session.selected)
        assertEquals(2, session.draft.pan!!.keys.size)
        assertFailsWith<IllegalArgumentException> { edit("pan 2") }
        edit("speed 1 2.5")
        assertEquals(2.0, session.draft.pan!!.keys.last().seconds)
        session.timeline(0, Cue("Pan"), false)
        edit("save test")
        edit("pan remove 1")
        assertEquals(1, session.draft.pan!!.keys.size)
        edit("undo")
        assertEquals(2, session.draft.pan!!.keys.size)
        edit("pan clear")
        assertNull(session.draft.pan)
        edit("load test")
        assertEquals(Easing.CONSTANT, session.draft.pan!!.easing)
        assertEquals("Pan", session.draft.nodes.first().cue.caption)
        val assets = CinematicFiles(root)
        assets.export("test", session.draft)
        assertEquals(4.0, assets.load("test").sample(2.0).lookAt.x, 1e-8)
        edit("delete 1")
        assertNull(session.draft.pan)
    }
}
