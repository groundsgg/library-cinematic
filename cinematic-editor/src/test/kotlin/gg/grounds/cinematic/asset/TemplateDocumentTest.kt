package gg.grounds.cinematic.asset

import gg.grounds.cinematic.actor.ActorSource
import gg.grounds.cinematic.core.Vec3
import gg.grounds.cinematic.dialogue.LineText
import gg.grounds.cinematic.template.*
import java.util.concurrent.CompletableFuture
import kotlin.test.*

class TemplateDocumentTest {
    val source = javaClass.getResource("/scenes/market.json")!!.readText()
    val doc = SceneDocument.fromJson(source)
    val origin = doc.template!!.origin

    private fun bindings(name: String, policy: ActorSource = ActorSource.MODEL) =
        TemplateBindings()
            .actor("host", SceneActor(policy, name))
            .text("question", LineText(name, name))
            .position("door", origin)

    @Test
    fun concurrentPlacementsLeaveAllAuthoredTracksUntouched() {
        val before = doc.toJson()
        val destination = Vec3(50.0, 80.0, 40.0)
        val a = CompletableFuture.supplyAsync { doc.instantiate(origin, 0.0, bindings("smith")) }
        val b = CompletableFuture.supplyAsync {
            doc.instantiate(destination, 90.0, bindings("baker"))
        }
        val first = a.join()
        val other = b.join()
        for ((id, part) in first.chapters) {
            val next = other.chapters.getValue(id)
            assertSame(next.plan, other.graph.scenes.getValue(id).plan)
            assertEquals("smith", part.plan.stage.actors.single().reference)
            assertEquals("baker", next.plan.stage.actors.single().reference)
            assertNotEquals(
                part.plan.stage.actors.single().root(0.0),
                next.plan.stage.actors.single().root(0.0),
            )
            assertNotEquals(part.plan.sample(0.0).position, next.plan.sample(0.0).position)
            assertNotEquals(part.plan.sample(0.0).lookAt, next.plan.sample(0.0).lookAt)
        }
        val market = other.chapters.getValue(doc.id)
        assertEquals(destination, market.audio.first().position)
        assertEquals(origin, first.chapters.getValue(doc.id).audio.first().position)
        assertEquals("baker", market.dialogue.last().text?.id)
        assertEquals("smith", first.chapters.getValue(doc.id).dialogue.last().text?.id)
        assertEquals(before, doc.toJson())
        assertEquals(before, SceneDocument.fromJson(before).toJson())
    }

    @Test
    fun rejectInvalidInputsAndRequireWorldAuthorization() {
        val values = bindings("host").values
        for (input in
            listOf(
                values - "door",
                values + ("extra" to origin),
                values + ("door" to 3),
                values + ("host" to SceneActor(ActorSource.MODEL, " ")),
            )) assertFailsWith<IllegalArgumentException> { doc.instantiate(origin, 0.0, input) }
        val world = SceneDocument.fromJson(source.replace("\"MODEL\"", "\"WORLD\""))
        val shared = bindings("smith", ActorSource.WORLD)
        assertFailsWith<IllegalArgumentException> { doc.instantiate(origin, 0.0, shared) }
        assertFailsWith<IllegalArgumentException> { world.instantiate(origin, 0.0, shared) }
        world.instantiate(origin, 0.0, shared) { id, key -> id == "guard" && key == "smith" }
    }
}
