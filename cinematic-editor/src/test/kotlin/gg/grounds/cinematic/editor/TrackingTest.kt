package gg.grounds.cinematic.editor

import gg.grounds.cinematic.core.*
import kotlin.test.*

class TrackingTest {
    @Test
    fun trackAnchorsAcrossCutAndMissingSubject() {
        val zero = Vec3(0.0, 0.0, 0.0)
        val end = Vec3(2.0, 0.0, 0.0)
        val role =
            Actor("a", "guard", listOf(Waypoint(zero, hold = 1.0, cut = true), Waypoint(end)))
        val base = Pose(Vec3(1.0, 0.0, 5.0), zero)
        for ((name, y) in listOf("head" to 1.62, "body" to .9, "feet" to 0.0)) {
            val stage = Stage(listOf(role), listOf(FocusKey(0.0, "a", name, Vec3(0.0, .2, 0.0))))
            assertEquals(Vec3(0.0, y + .2, 0.0), stage.look("camera", .999, base).lookAt)
            assertEquals(Vec3(2.0, y + .2, 0.0), stage.look("camera", 1.0, base).lookAt)
        }
        val stage = Stage(focus = listOf(FocusKey(0.0, "player")))
        val lookup = AnchorLookup { _, _, t -> if (t < 1.0) end else null }
        assertEquals(end, stage.look("camera", 0.0, base, lookup).lookAt)
        assertEquals(base, stage.look("camera", 1.0, base, lookup))
    }

    @Test
    fun allStylesAndSpeechRespectManualOverrides() {
        val zero = Vec3(0.0, 0.0, 0.0)
        for (motion in Motion.entries) {
            val name = if (motion == Motion.CUSTOM) "jump" else motion.name.lowercase()
            val actor =
                Actor(
                    "guide",
                    "a",
                    listOf(
                        Waypoint(
                            zero,
                            motion = motion,
                            custom = if (motion == Motion.CUSTOM) name else null,
                        ),
                        Waypoint(Vec3(0.0, 2.0, 0.0)),
                    ),
                    clips = listOf(ClipWindow(2.0, 1.0, "wave")),
                )
            val lengths = mapOf(name to 2.0, "talk" to 1.0, "wave" to 1.0)
            assertEquals(name, actor.animation(.5, lengths).clip)
            assertEquals("talk", actor.animation(1.5, lengths, true).clip)
            assertEquals("wave", actor.animation(2.5, lengths, true).clip)
        }
    }
}
