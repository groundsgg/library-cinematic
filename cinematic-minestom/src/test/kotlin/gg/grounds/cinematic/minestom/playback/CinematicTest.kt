package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.asset.CinematicFiles
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.Arrival
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.scene.CameraPath
import gg.grounds.cinematic.scene.Cinematic
import gg.grounds.cinematic.scene.Cue
import gg.grounds.cinematic.scene.Shot
import java.nio.file.*
import kotlin.test.*
import net.minestom.server.coordinate.Vec
import org.junit.jupiter.api.io.TempDir

class CinematicTest {
    private fun node(x: Double, caption: String = "") =
        CameraNode(Point(Vec3(x, 65.0, 0.0), Vec3(0.0, 65.0, 5.0)), cue = Cue(caption))

    private val draft = CameraDraft(listOf(node(0.0), node(5.0, "end")))
    private val path = requireNotNull(draft.path)

    @Test
    fun hardCutPreservesBothEventsAndIndependentCursors() {
        val shots =
            listOf(
                Shot("a", mapOf(1 to Cue("end"))),
                Shot("b", mapOf(0 to Cue("start"))),
                Shot("a"),
            )
        val resolved = mutableListOf<String>()
        val plan =
            Cinematic.fromJson(Cinematic(shots).toJson()).compile {
                resolved.add(it)
                if (it == "a") path else CameraDraft(listOf(node(10.0), node(15.0))).path!!
            }
        assertEquals(listOf("a", "b"), resolved)
        assertEquals(3.0, plan.duration, 1e-8)
        assertEquals(10.0, plan.sample(1.0).position.x)
        val events = mutableListOf<Arrival>()
        val view = PlaybackTest.View()
        val playback = Playback(plan, Vec.ZERO, view) { events.add(it) }
        playback.tick(0)
        playback.tick(1_000_000_000L)
        playback.tick(1_000_000_000L)
        assertEquals(listOf("", "end", "start"), events.map { it.cue.caption })
        assertEquals(1, view.cuts)
        playback.tick(4_000_000_000L)
        assertEquals(2, view.cuts)
        assertEquals(6, events.size)
        val replay = mutableListOf<Arrival>()
        plan.timeline().advanceTo(3.0) { replay.add(it) }
        assertEquals(events, replay)
    }

    @Test
    fun exportsAreSeparateAndWorldLocal(@TempDir root: Path) {
        val files = CinematicFiles(root)
        files.export("intro", CameraDraft.fromJson(draft.toJson()))
        val json = Files.readString(root.resolve("paths/intro.json"))
        assertFalse("caption" in json)
        assertEquals(path.points, CameraPath.fromJson(json).points)
        assertFailsWith<java.nio.file.FileAlreadyExistsException> { files.export("intro", draft) }
        val plan = files.load("intro")
        Files.delete(root.resolve("paths/intro.json"))
        assertFailsWith<IllegalArgumentException> { files.load("intro") }
        assertFailsWith<IllegalArgumentException> { files.load("../intro") }
        Files.createSymbolicLink(
            root.resolve("paths/intro.json"),
            root.resolve("sequences/intro.json"),
        )
        assertFailsWith<IllegalArgumentException> { files.load("intro") }
        var caption = ""
        plan.timeline().advance(2.0) { _, cue -> caption = cue.caption }
        assertEquals("end", caption)
    }

    @Test
    fun rejectsBadReferences() {
        assertFailsWith<IllegalArgumentException> { Shot("../bad") }
        assertFailsWith<IllegalArgumentException> {
            Cinematic(listOf(Shot("a", mapOf(2 to Cue())))).compile { path }
        }
        val event = """{"point":1,"caption":"","sound":"NONE","grade":"KEEP","transition":"NONE"}"""
        for (events in
            listOf("$event,$event", event.replace("1", "0"), event.replace("1", "1.5"))) {
            assertFailsWith<IllegalArgumentException> {
                Cinematic.fromJson(
                    """{"type":"cinematic","version":1,"shots":[{"path":"a","cues":[$events]}]}"""
                )
            }
        }
    }

    @Test
    fun panIsLocalToEachShotAndLiveFocusIsPerViewer() {
        val pan = Pan(listOf(PanKey(0.0, 0.0, 0.0), PanKey(1.0, 90.0, 0.0)))
        val shot = Shot("a", pan = pan)
        val json = Cinematic(listOf(shot, shot)).toJson()
        val plan = Cinematic.fromJson(json).compile { path }
        assertEquals(plan.sample(0.25), plan.sample(1.25))
        assertEquals(plan.sample(1.25), plan.sample(1.25) { _, _ -> null })
        assertEquals(1.25, plan.sample(1.25) { t, _ -> Vec3(t, 0.0, 0.0) }.lookAt.x)
        val view = PlaybackTest.View()
        val playback = Playback(plan, Vec.ZERO, view)
        playback.aim = Aim { _, _ -> Vec3(1.0, 65.0, 0.0) }
        playback.tick(0)
        assertEquals(-90f, view.frames.first().yaw(), 0.001f)
        assertEquals(1.0, plan.sample(0.0).lookAt.z, 1e-8)
        playback.close()
        assertFailsWith<IllegalArgumentException> {
            Cinematic.fromJson(json.replace("\"version\": 2", "\"version\": 1"))
        }
        assertFailsWith<IllegalArgumentException> {
            Cinematic(listOf(Shot("a", pan = Pan(listOf(PanKey(2.0, 1.0, 1.0)))))).compile { path }
        }
    }
}
