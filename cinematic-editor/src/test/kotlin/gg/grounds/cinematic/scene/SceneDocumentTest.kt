package gg.grounds.cinematic.scene

import com.google.gson.JsonParser
import gg.grounds.cinematic.actor.AnchorLookup
import gg.grounds.cinematic.asset.SceneDocument
import gg.grounds.cinematic.core.*
import kotlin.test.*

class SceneDocumentTest {
    private fun example(name: String) =
        requireNotNull(javaClass.getResourceAsStream("/$name/market.json")).bufferedReader().use {
            it.readText()
        }

    @Test
    fun marketMatchesStandaloneTracksBeforeAndAfterRoundTrip() {
        val expected =
            Cinematic.fromJson(example("sequences")).compile {
                CameraPath.fromJson(example("paths"))
            }
        val scene = SceneDocument.fromJson(example("scenes"))
        assertEquals("market", scene.id)
        val restored = SceneDocument.fromJson(scene.toJson())
        assertEquals(scene.toJson(), restored.toJson())
        val times =
            expected.arrivals.map { it.seconds } +
                listOf(
                    0.0,
                    2.0,
                    2.6,
                    3.0,
                    3.2,
                    5.0,
                    7.0,
                    7.2,
                    7.3,
                    7.45,
                    8.0,
                    9.3,
                    expected.duration,
                )
        val lengths = mapOf("wave" to 2.0, "walk" to 1.0)
        val guard = expected.stage.actors.single()
        for (plan in listOf(scene.plan, restored.plan)) {
            assertEquals(expected.duration, plan.duration)
            assertEquals(expected.arrivals, plan.arrivals)
            val actor = plan.stage.actors.single()
            assertEquals(guard.reference, actor.reference)
            assertEquals(guard.source, actor.source)
            for (time in times) {
                val camera = expected.sample(time)
                assertEquals(camera, plan.sample(time))
                assertEquals(expected.environment(time), plan.environment(time))
                assertEquals(guard.root(time), actor.root(time))
                assertEquals(guard.animation(time, lengths), actor.animation(time, lengths))
                val eye = guard.root(time).position
                val base = Pose(eye, Vec3(eye.x, eye.y, eye.z + 1))
                val lookup = AnchorLookup { target, _, _ ->
                    if (target == "camera") camera.position else null
                }
                assertEquals(
                    expected.stage.look("guard", time, base, lookup),
                    plan.stage.look("guard", time, base, lookup),
                )
            }
        }
    }

    @Test
    fun shotsReuseAnEmbeddedPathWithoutExternalLookups() {
        val path = CameraPath.fromJson(example("paths"))
        val paths = mutableMapOf("route" to path)
        val scene = SceneDocument("double", paths, Cinematic(listOf(Shot("route"), Shot("route"))))
        paths.clear()
        val restored = SceneDocument.fromJson(scene.toJson())
        assertEquals(1, restored.paths.size)
        assertEquals(2 * path.flight.duration, restored.plan.duration)
        assertEquals(restored.plan.sample(0.0), restored.plan.sample(path.flight.duration))
    }

    @Test
    fun rejectUnsupportedVersionsBeforeResolvingReferences() {
        val error =
            assertFailsWith<IllegalArgumentException> {
                SceneDocument.fromJson("""{"type":"scene","version":2}""")
            }
        assertContains(error.message.orEmpty(), "Unsupported scene version")
    }

    @Test
    fun rejectInvalidIdsDuplicatePathsDanglingShotsAndRuntimeState() {
        val scene = SceneDocument.fromJson(example("scenes"))
        val path = scene.paths.getValue("market")
        assertFailsWith<IllegalArgumentException> {
            SceneDocument("../market", scene.paths, scene.sequence)
        }
        assertFailsWith<IllegalArgumentException> {
            SceneDocument("scene", mapOf("other" to path), scene.sequence)
        }
        val duplicate = JsonParser.parseString(scene.toJson()).asJsonObject
        val embedded = duplicate.getAsJsonArray("paths")
        embedded.add(embedded[0].deepCopy())
        assertFailsWith<IllegalArgumentException> { SceneDocument.fromJson(duplicate.toString()) }
        assertFailsWith<IllegalArgumentException> {
            SceneDocument.fromJson(scene.toJson().replaceFirst("{", "{\"locks\":[],"))
        }
    }
}
