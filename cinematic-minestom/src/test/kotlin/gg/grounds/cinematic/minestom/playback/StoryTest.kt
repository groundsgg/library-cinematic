package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.ActorBinding
import gg.grounds.cinematic.actor.ClipPose
import gg.grounds.cinematic.actor.RootPose
import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.actor.Waypoint
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.dialogue.DialogueLine
import gg.grounds.cinematic.dialogue.DialogueMode
import gg.grounds.cinematic.dialogue.DialoguePanel
import gg.grounds.cinematic.dialogue.DialogueTrack
import gg.grounds.cinematic.dialogue.LineText
import gg.grounds.cinematic.dialogue.ReplyKind
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.scene.CompiledCinematic
import gg.grounds.cinematic.scene.CueOutput
import gg.grounds.cinematic.scene.CueTrack
import gg.grounds.cinematic.story.DecisionEnd
import gg.grounds.cinematic.story.DecisionRound
import gg.grounds.cinematic.story.DecisionRule
import gg.grounds.cinematic.story.JoinMode
import gg.grounds.cinematic.story.StoryGraph
import gg.grounds.cinematic.story.StoryLink
import gg.grounds.cinematic.story.StoryScene
import kotlin.test.*
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec

class StoryTest : CameraView, CueOutput {
    val outcomes = mutableListOf<Pair<DecisionEnd, String?>>()
    val participants = setOf("a", "b", "c")
    val options = setOf("left", "right")

    private fun round(
        rule: DecisionRule = DecisionRule.MAJORITY,
        ids: Set<String> = participants,
        leader: String? = null,
    ) =
        DecisionRound(rule, ids, options, 10, leader) { reason, answer ->
            outcomes += reason to answer
        }

    @Test
    fun ballotsAreFinalAndDisconnectRemovesVotes() {
        val r = round()
        assertFalse(r.vote("x", "left", 0))
        assertFalse(r.vote("a", "missing", 0))
        assertTrue(r.vote("a", "left", 0))
        assertFalse(r.vote("a", "right", 1))
        r.disconnect("a", 2)
        r.vote("b", "right", 3)
        assertTrue(outcomes.isEmpty())
        r.vote("c", "left", 4)
        r.cancel()
        r.tick(10)
        assertEquals(listOf<Pair<DecisionEnd, String?>>(DecisionEnd.NO_MAJORITY to null), outcomes)
        val majority = round()
        majority.vote("a", "right", 0)
        majority.vote("b", "right", 1)
        assertFalse(majority.vote("c", "left", 2))
        assertEquals(DecisionEnd.SELECTED to "right", outcomes.last())
    }

    @Test
    fun authorityDeadlineAndSkip() {
        val leader = round(DecisionRule.LEADER, leader = "a")
        assertFalse(leader.vote("b", "right", 0))
        leader.disconnect("a", 1)
        leader.tick(20)
        round(DecisionRule.LEADER, leader = "b").vote("b", "left", 1)
        val single = round(DecisionRule.INDIVIDUAL, setOf("a"))
        assertFalse(single.vote("a", "right", 10))
        round(DecisionRule.INDIVIDUAL, setOf("a")).vote("a", "right", 9)
        round().cancel()
        assertEquals(
            listOf(
                DecisionEnd.DISCONNECTED to null,
                DecisionEnd.SELECTED to "left",
                DecisionEnd.TIMEOUT to null,
                DecisionEnd.SELECTED to "right",
                DecisionEnd.CANCELLED to null,
            ),
            outcomes,
        )
    }

    var shows = 0
    var closes = 0
    var cuts = 0
    var x = 0.0
    var passes = listOf<String>()

    override fun show(position: Pos) {
        shows++
    }

    override fun prepare(position: Pos) = true

    override fun move(position: Pos) {
        x = position.x()
    }

    override fun cut(position: Pos) {
        cuts++
        move(position)
    }

    override fun close() {
        closes++
    }

    override fun effects(names: List<String>) {
        passes = names
    }

    override fun caption(text: String) {}

    override fun sound(key: String) {}

    private fun plan(x: Double, stage: Stage = Stage()): CompiledCinematic {
        val a = Vec3(x, 0.0, 0.0)
        val b = Vec3(x + 5, 0.0, 0.0)
        return CameraDraft(listOf(CameraNode(Point(a, b)), CameraNode(Point(b, a))), stage = stage)
            .compile()
    }

    private val first = plan(0.0)

    private fun graph(mode: JoinMode) =
        StoryGraph(
            "one",
            mapOf(
                "one" to StoryScene(first, branches = mapOf("left" to StoryLink("two", mode))),
                "two" to StoryScene(plan(10.0)),
            ),
        )

    private fun start(mode: JoinMode, packed: Boolean = false): Playback {
        val p =
            Playback.withCues(first, Vec.ZERO, this, CueTrack(first, this, packed))
                .bindStory(graph(mode))
        p.start(0)
        assertFalse(p.choose("unknown"))
        assertTrue(p.choose("left"))
        assertFalse(p.choose("left"))
        return p
    }

    @Test
    fun travelHoldsTargetClockAndUsesOneCamera() {
        val p = start(JoinMode.TRAVEL)
        p.tick(500000000)
        assertEquals(5.0, x)
        p.pause()
        p.tick(2000000000)
        p.resume()
        p.tick(3000000000)
        p.tick(3500000000)
        assertEquals(10.0, x)
        assertEquals(0.0, p.seconds)
        p.tick(5000000000)
        assertEquals(Result.COMPLETED, p.result)
        assertEquals(1, shows)
        assertEquals(1, closes)
        assertEquals(0, cuts)
    }

    @Test
    fun fadeSwitchesAtBlackAndRestoresPasses() {
        val p = start(JoinMode.FADE, true)
        p.tick(250000000)
        assertEquals(listOf("fade_10"), passes)
        assertEquals("one", p.currentScene)
        p.tick(500000000)
        assertEquals(listOf("fade_20"), passes)
        assertEquals("two", p.currentScene)
        p.tick(1000000000)
        assertTrue(passes.isEmpty())
        assertEquals(1, cuts)
        p.close()
    }

    @Test
    fun unpackedFadeCutsAndSkipDiscardsPendingChoice() {
        val p = start(JoinMode.FADE)
        p.tick(1)
        assertEquals("two", p.currentScene)
        assertTrue(passes.isEmpty())
        p.close()
        val skipped = start(JoinMode.CUT)
        skipped.skip()
        skipped.tick(5)
        assertFalse(skipped.choose("left"))
        assertEquals("one", skipped.currentScene)
        assertEquals(1, cuts)
    }

    @Test
    fun rejectDanglingLinksAndBoundCycles() {
        assertFailsWith<IllegalArgumentException> {
            StoryGraph("one", mapOf("one" to StoryScene(first, StoryLink("none"))))
        }
        val story = StoryGraph("one", mapOf("one" to StoryScene(first, StoryLink("one"))), 1)
        val p = Playback(first, Vec.ZERO, this).bindStory(story)
        p.start(0)
        p.tick(2000000000)
        p.tick(2100000000)
        p.tick(4200000000)
        assertEquals(Result.FAILED, p.result)
        assertEquals(1, cuts)
        assertEquals(1, closes)
    }

    @Test
    fun transferOnlyCompatibleBindings() {
        fun stage(ref: String) =
            Stage(listOf(Actor("guard", ref, listOf(Waypoint(Vec3(1.0, 0.0, 0.0))))))
        val a = plan(0.0, stage("npc"))
        val link = StoryLink("two", keepActors = setOf("guard"))
        fun story(ref: String) =
            StoryGraph(
                "one",
                mapOf("one" to StoryScene(a, link), "two" to StoryScene(plan(2.0, stage(ref)))),
            )
        assertFailsWith<IllegalArgumentException> { story("other") }
        var acquired = 0
        var released = 0
        val p =
            Playback(a, Vec.ZERO, this)
                .bindActors({
                    acquired++
                    object : ActorBinding {
                        override val clips = emptyMap<String, Double>()

                        override fun render(root: RootPose, clip: ClipPose, head: Pose) {}

                        override fun close() {
                            released++
                        }
                    }
                })
                .bindStory(story("npc"))
        p.start(0)
        p.tick(2000000000)
        p.tick(2100000000)
        assertEquals(1, acquired)
        assertEquals(0, released)
        p.skip()
        assertEquals(1, released)
    }

    @Test
    fun majorityReleasesUnansweredQuestionsOnTheSameGroupFrame() {
        val story = graph(JoinMode.CUT)
        val replies = mutableListOf<ReplyKind>()
        val players = participants.associateWith {
            val line =
                DialogueLine(
                    0.0,
                    LineText("question", "Where?"),
                    DialogueMode.INTERACTIVE,
                    5.0,
                    choices = listOf(LineText("left", "Left")),
                )
            val track =
                DialogueTrack(
                    first,
                    listOf(line),
                    { java.util.Locale.ENGLISH },
                    { _, _ -> null },
                    {
                        object : DialoguePanel {
                            override fun close() {}
                        }
                    },
                    { replies += it.kind },
                )
            Playback(first, Vec.ZERO, this).bindStory(story).bindDialogue(track)
        }
        val group = PlaybackGroup(players.values)
        group.tick(0)
        group.pause()
        val ballot =
            DecisionRound(DecisionRule.MAJORITY, players.keys, setOf("left"), 10) { _, answer ->
                if (answer != null) players.values.forEach { assertTrue(it.choose(answer)) }
            }
        ballot.vote("a", "left", 1)
        ballot.vote("b", "left", 2)
        group.resume()
        group.tick(3)
        group.tick(4)
        assertTrue(players.values.all { it.currentScene == "two" && !it.paused })
        assertEquals(List(3) { ReplyKind.CANCELLED }, replies)
        group.skip()
        assertEquals(3, closes)
    }

    @Test
    fun onlyConfiguredOutcomesTakeFallbacks() {
        for (end in
            listOf(DecisionEnd.TIMEOUT, DecisionEnd.DISCONNECTED, DecisionEnd.NO_MAJORITY)) {
            val scene =
                StoryScene(
                    first,
                    branches = mapOf("left" to StoryLink("one")),
                    fallbacks = mapOf(end to StoryLink("two")),
                )
            val run =
                Playback(first, Vec.ZERO, this)
                    .bindStory(
                        StoryGraph("one", mapOf("one" to scene, "two" to StoryScene(plan(3.0))))
                    )
            run.start(0)
            assertFalse(run.decide(DecisionEnd.CANCELLED))
            assertFalse(run.decide(end, "left"))
            val vote =
                DecisionRound(
                    if (end == DecisionEnd.DISCONNECTED) DecisionRule.LEADER
                    else DecisionRule.MAJORITY,
                    setOf("a", "b"),
                    options,
                    10,
                    if (end == DecisionEnd.DISCONNECTED) "a" else null,
                ) { reason, answer ->
                    assertTrue(run.decide(reason, answer))
                }
            when (end) {
                DecisionEnd.DISCONNECTED -> vote.disconnect("a", 1)
                DecisionEnd.NO_MAJORITY -> {
                    vote.vote("a", "left", 1)
                    vote.vote("b", "right", 2)
                }
                else -> vote.tick(10)
            }
            run.tick(20)
            assertEquals("two", run.currentScene)
            run.skip()
            assertFalse(run.choose("left"))
        }
    }
}
