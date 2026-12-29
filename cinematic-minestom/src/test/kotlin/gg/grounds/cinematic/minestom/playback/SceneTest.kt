package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.scene.Cinematic
import gg.grounds.cinematic.scene.Cue
import gg.grounds.cinematic.scene.Environment
import gg.grounds.cinematic.scene.SceneCue
import gg.grounds.cinematic.scene.Sky
import gg.grounds.cinematic.story.*
import kotlin.test.*
import net.minestom.server.coordinate.Vec

class SceneTest {
    private val focus = Vec3(0.0, 0.0, 10.0)
    private val draft =
        CameraDraft(
            listOf(
                CameraNode(
                    Point(Vec3(0.0, 0.0, 0.0), focus),
                    cue = Cue(scene = SceneCue(23000, Sky.CLEAR, 2.0, 0.8, "host:first")),
                ),
                CameraNode(
                    Point(Vec3(5.0, 0.0, 0.0), focus),
                    cue = Cue(scene = SceneCue(1000, Sky.THUNDER, event = "host:last")),
                ),
            )
        )
    private val plan = draft.compile()
    private val a = PlaybackTest.View()
    private val b = PlaybackTest.View()
    private val first = Playback(plan, Vec.ZERO, a)
    private val second = Playback(plan, Vec.ZERO, b)

    @Test
    fun formatsPreserveAndValidateScenes() {
        val json = draft.toJson()
        assertTrue(json.contains("\"version\": 5"))
        assertEquals(draft.nodes, CameraDraft.fromJson(json).nodes)
        val sequence = draft.cinematic("flight").toJson()
        assertTrue(sequence.contains("\"version\": 4"))
        assertEquals(sequence, Cinematic.fromJson(sequence).toJson())
        assertFailsWith<IllegalArgumentException> {
            Cinematic.fromJson(sequence.replace("\"version\": 4", "\"version\": 3"))
        }
        assertFailsWith<IllegalArgumentException> {
            CameraDraft.fromJson(json.replace("host:first", "/op player"))
        }
        assertFailsWith<IllegalArgumentException> { SceneCue(shake = Double.NaN) }
        assertFailsWith<IllegalArgumentException> { SceneCue(timeOfDay = 24000) }
        assertFailsWith<IllegalArgumentException> { SceneCue(shake = 1.0, shakeSeconds = 0.0) }
    }

    @Test
    fun deterministicShakeKeepsPositionAndSettles() {
        val clean = draft.flight!!
        assertEquals(clean.sample(0.0), plan.sample(0.0))
        assertEquals(clean.sample(0.8), plan.sample(0.8))
        val pose = plan.sample(0.4)
        assertEquals(clean.sample(0.4).position, pose.position)
        assertNotEquals(clean.sample(0.4).lookAt, pose.lookAt)
        assertEquals(pose, draft.compile().sample(0.4))
    }

    @Test
    fun skyAdvancesThroughMidnightAndFreezesWhilePaused() {
        val states = mutableListOf<Environment>()
        val camera =
            object : SceneView, CameraView by a {
                override fun environment(state: Environment) {
                    states += state
                }
            }
        val run = Playback(plan, Vec.ZERO, camera)
        run.tick(0)
        run.tick(500_000_000)
        run.pause()
        run.tick(2_000_000_000)
        assertEquals(listOf(23000.0, 0.0, 0.0), states.map { it.timeOfDay })
        assertEquals(0.5f, states.last().thunder)
        assertEquals(0.5f, states.last().rain)
        assertNull(plan.environment(-1.0).rain)
        run.stop()
    }

    @Test
    fun boundaryMarkersFireOnceInOrderAndStopInsideCallbackIsSafe() {
        val sequence =
            Cinematic(List(3) { draft.cinematic("flight").shots.single() }).compile { draft.path!! }
        val run = Playback(sequence, Vec.ZERO, a)
        val seen = mutableListOf<String>()
        run.onEvent = SceneEventListener { name, arrival ->
            seen += "$name/${arrival.shot}"
            if (arrival.shot == 1) run.stop()
        }
        run.start(0)
        run.tick(4_000_000_000)
        run.tick(5_000_000_000)
        assertEquals(listOf("host:first/0", "host:last/0", "host:first/1"), seen)
        assertEquals(Result.INTERRUPTED, run.result)
        assertEquals(1, a.closes)
        assertEquals(1, a.frames.size)
    }

    @Test
    fun markerFailureClosesTheViewBeforeNotifyingCompletion() {
        val arrivals = mutableListOf<Int>()
        val run = Playback(plan, Vec.ZERO, a) { arrivals += it.point }
        val completed = run.completion.thenApply { it to a.closes }
        run.onEvent = SceneEventListener { _, _ -> error("marker failed") }
        val failure = assertFailsWith<IllegalStateException> { run.tick(0) }
        assertEquals("marker failed", failure.message)
        run.close()
        assertEquals(listOf(0), arrivals)
        assertEquals(Result.FAILED to 1, completed.toCompletableFuture().join())
        assertEquals(1, a.closes)
    }

    @Test
    fun barrierAndPlaybackControlsShareOneClock() {
        val group = PlaybackGroup(listOf(first, second))
        b.ready = false
        group.tick(0)
        assertTrue(a.frames.isEmpty())
        b.ready = true
        group.tick(1_000_000_000)
        group.speed = 0.5
        group.tick(2_000_000_000)
        group.pause()
        group.tick(4_000_000_000)
        group.resume()
        group.tick(5_000_000_000)
        assertEquals(0.5, first.seconds)
        assertEquals(a.frames, b.frames)
        group.tick(6_000_000_000)
        assertTrue(group.finished)
        assertEquals(Result.COMPLETED, second.result)
        assertEquals(a.frames, b.frames)
    }

    @Test
    fun slowViewerTimesOutWithoutPenalizingReadyViewer() {
        val group = PlaybackGroup(listOf(first, second))
        a.ready = false
        group.tick(0)
        group.tick(5_000_000_000)
        assertEquals(Result.FAILED, first.result)
        assertEquals(1, b.frames.size)
        group.skip()
        assertEquals(Result.SKIPPED, second.result)
        assertTrue(group.finished)
    }

    @Test
    fun viewerFailureDoesNotDropAnotherViewersFrame() {
        val group = PlaybackGroup(listOf(first, second))
        group.tick(0)
        a.fail = true
        assertFailsWith<IllegalStateException> { group.tick(500_000_000) }
        assertEquals(Result.FAILED, first.result)
        assertEquals(0.5, second.seconds)
        group.tick(1_000_000_000)
        assertEquals(Result.COMPLETED, second.result)
    }

    @Test
    fun disconnectDuringBarrierReleasesOnlyDepartedViewer() {
        var connected = true
        val bound =
            object : BoundCameraView, CameraView by a {
                override fun attached() = connected
            }
        val viewer = Playback(plan, Vec.ZERO, bound)
        val group = PlaybackGroup(listOf(viewer, second))
        b.ready = false
        group.tick(0)
        connected = false
        b.ready = true
        group.tick(1)
        assertEquals(Result.INTERRUPTED, viewer.result)
        assertEquals(1, b.frames.size)
        group.close()
        assertTrue(group.finished)
    }

    @Test
    fun rejectsDuplicateAndUnrelatedPlaybacks() {
        assertFailsWith<IllegalArgumentException> { PlaybackGroup(listOf(first, first)) }
        assertFailsWith<IllegalArgumentException> {
            PlaybackGroup(listOf(first, Playback(draft.compile(), Vec.ZERO, b)))
        }
        first.tick(0)
        assertFailsWith<IllegalArgumentException> { PlaybackGroup(listOf(first, second)) }
    }

    @Test
    fun finalShakeCanFinishAfterMotionWithoutFreezingTheAim() {
        val nodes = draft.nodes.toMutableList()
        nodes[1] = nodes[1].copy(cue = Cue(scene = SceneCue(shake = 1.5, shakeSeconds = 0.5)))
        val extended = CameraDraft(nodes).compile()
        assertEquals(1.5, extended.duration)
        val last = draft.flight!!.sample(1.0)
        assertNotEquals(last.lookAt, extended.sample(1.25).lookAt)
        assertEquals(last, extended.sample(1.5))
        assertEquals(last, extended.sample(3.0))
    }

    @Test
    fun environmentPolicyAppliesEvenWhenNextChapterHasNoCues() {
        for (keep in listOf(true, false)) {
            val states = mutableListOf<Environment>()
            val camera =
                object : SceneView, CameraView by PlaybackTest.View() {
                    override fun environment(state: Environment) {
                        states += state
                    }
                }
            val next = CameraDraft(draft.nodes.map { CameraNode(it.point) }).compile()
            val scene =
                StoryScene(plan, branches = mapOf("go" to StoryLink("two", keepEnvironment = keep)))
            val run =
                Playback(plan, Vec.ZERO, camera)
                    .bindStory(StoryGraph("one", mapOf("one" to scene, "two" to StoryScene(next))))
            run.start(0)
            run.choose("go")
            run.tick(1)
            assertEquals(if (keep) 23000.0 else null, states.last().timeOfDay)
            assertEquals(if (keep) 0f else null, states.last().rain)
            run.close()
        }
    }
}
