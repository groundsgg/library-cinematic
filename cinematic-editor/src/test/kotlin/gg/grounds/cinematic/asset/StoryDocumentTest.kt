package gg.grounds.cinematic.asset

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import gg.grounds.cinematic.dialogue.*
import gg.grounds.cinematic.story.*
import gg.grounds.cinematic.validation.*
import java.util.Locale
import kotlin.test.*

class StoryDocumentTest {
    private val source =
        requireNotNull(javaClass.getResourceAsStream("/scenes/market.json")).bufferedReader().use {
            it.readText()
        }

    private fun edit(change: JsonObject.() -> Unit): String =
        JsonParser.parseString(source).asJsonObject.apply(change).toString()

    @Test
    fun localizedChoicesUseStableBranchIds() {
        val original = SceneDocument.fromJson(source)
        val scene = SceneDocument.fromJson(original.toJson())
        assertEquals(original.toJson(), scene.toJson())
        val entry = scene.graph.scenes.getValue(scene.id)
        assertSame(scene.plan, entry.plan)
        val lines = scene.chapters.getValue(scene.id).dialogue
        assertEquals("guard", lines.last().speaker)
        assertEquals(30.0, lines.last().duration)
        assertEquals("where", lines.last().text?.id)
        assertEquals(7.0, lines.last().seconds)
        for (locale in listOf(Locale.GERMAN, Locale.ENGLISH)) {
            val replies = mutableListOf<DialogueResult>()
            var closed = 0
            val translations = mapOf("where" to "Wohin?", "gate" to "Zum Tor")
            DialogueTrack(
                    entry.plan,
                    lines,
                    { locale },
                    { lang, key -> if (lang == Locale.GERMAN) translations[key] else null },
                    { prompt ->
                        assertEquals(
                            if (locale == Locale.GERMAN) "Wohin?"
                            else "Where would you like to go?",
                            prompt.text,
                        )
                        assertEquals(
                            if (locale == Locale.GERMAN) "Zum Tor" else "To the gate",
                            prompt.choices["gate"],
                        )
                        assertEquals("To the square", prompt.choices["square"])
                        assertFalse(prompt.answer("Zum Tor"))
                        assertTrue(prompt.answer("gate"))
                        object : DialoguePanel {
                            override fun close() {
                                closed++
                            }
                        }
                    },
                    replies::add,
                )
                .use { track ->
                    track.frame(track.limit(9.0), 0, null)
                    assertFalse(track.waiting(1))
                }
            assertEquals(1, closed)
            val link = entry.branches.getValue(assertNotNull(replies.single().answer))
            assertEquals(JoinMode.TRAVEL, link.mode)
            assertEquals(1.5, link.duration)
            assertEquals(setOf("guard"), link.keepActors)
            assertEquals("gate", link.target)
            assertEquals(38.0, scene.graph.scenes.getValue(link.target).plan.sample(0.0).position.x)
        }
    }

    @Test
    fun preservePoliciesFallbacksAndBoundedAutomaticJoins() {
        val text = edit {
            addProperty("maxTransitions", 4)
            getAsJsonObject("decision").apply {
                addProperty("rule", "MAJORITY")
                add(
                    "fallbacks",
                    JsonParser.parseString(
                        """{"TIMEOUT":{"target":"gate"},"NO_MAJORITY":{"target":"square"},"DISCONNECTED":{"target":"square"}}"""
                    ),
                )
            }
            getAsJsonObject("chapters")
                .getAsJsonObject("gate")
                .add("automatic", JsonParser.parseString("""{"target":"market"}"""))
        }
        val scene = SceneDocument.fromJson(SceneDocument.fromJson(text).toJson())
        val entry = scene.graph.scenes.getValue("market")
        assertEquals(4, scene.graph.maxTransitions)
        assertEquals(DecisionRule.MAJORITY, entry.rule)
        assertEquals("market", scene.graph.scenes.getValue("gate").automatic?.target)
        assertEquals("gate", entry.fallbacks[DecisionEnd.TIMEOUT]?.target)
        assertEquals("square", entry.fallbacks[DecisionEnd.NO_MAJORITY]?.target)
        assertEquals("square", entry.fallbacks[DecisionEnd.DISCONNECTED]?.target)
        assertNull(entry.fallbacks[DecisionEnd.CANCELLED])
    }

    @Test
    fun rejectInvalidStoriesBeforeHostChecks() {
        val validator = SceneValidator(SceneCheck { fail("Host called for an invalid graph") })
        fun invalid(code: SceneError, path: String, change: JsonObject.() -> Unit) {
            val result = validator.validate("market", edit(change))
            assertNull(result.document)
            assertEquals(SceneProblem(code, path), result.problem)
        }
        invalid(SceneError.UNKNOWN_REFERENCE, "$.dialogue[2].speaker") {
            getAsJsonArray("dialogue")[2].asJsonObject.addProperty("speaker", "missing")
        }
        invalid(SceneError.DUPLICATE_ID, "$.dialogue[3].choices[1].id") {
            getAsJsonArray("dialogue")[3]
                .asJsonObject
                .getAsJsonArray("choices")[1]
                .asJsonObject
                .addProperty("id", "gate")
        }
        invalid(SceneError.INVALID_TIME, "$.dialogue[1].seconds") {
            getAsJsonArray("dialogue")[1].asJsonObject.addProperty("seconds", 1.0)
        }
        invalid(SceneError.INVALID_TIME, "$.dialogue[3].seconds") {
            getAsJsonArray("dialogue")[3].asJsonObject.addProperty("seconds", 500)
        }
        invalid(SceneError.UNKNOWN_REFERENCE, "$.decision.branches") {
            getAsJsonObject("decision").getAsJsonObject("branches").remove("square")
        }
        invalid(SceneError.UNKNOWN_REFERENCE, "$.decision.branches.gate.target") {
            getAsJsonObject("decision")
                .getAsJsonObject("branches")
                .getAsJsonObject("gate")
                .addProperty("target", "missing")
        }
        invalid(SceneError.UNKNOWN_REFERENCE, "$.decision.fallbacks.TIMEOUT.target") {
            getAsJsonObject("decision")
                .add("fallbacks", JsonParser.parseString("""{"TIMEOUT":{"target":"missing"}}"""))
        }
        invalid(SceneError.MALFORMED, "$.decision.fallbacks.CANCELLED") {
            getAsJsonObject("decision")
                .add("fallbacks", JsonParser.parseString("""{"CANCELLED":{"target":"square"}}"""))
        }
        invalid(SceneError.UNKNOWN_REFERENCE, "$.chapters.gate.shots[0].path") {
            getAsJsonObject("chapters")
                .getAsJsonObject("gate")
                .getAsJsonArray("shots")[0]
                .asJsonObject
                .addProperty("path", "missing")
        }
        invalid(SceneError.UNKNOWN_REFERENCE, "$.decision.branches.gate.keepActors") {
            getAsJsonObject("chapters").getAsJsonObject("gate").remove("stage")
        }
        invalid(SceneError.MALFORMED, "$.dialogue[3].command") {
            getAsJsonArray("dialogue")[3].asJsonObject.addProperty("command", "host-action")
        }
    }
}
