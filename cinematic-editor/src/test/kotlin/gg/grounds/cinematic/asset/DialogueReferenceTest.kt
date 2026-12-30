package gg.grounds.cinematic.asset

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import gg.grounds.cinematic.actor.ActorSource
import gg.grounds.cinematic.dialogue.*
import gg.grounds.cinematic.template.*
import gg.grounds.cinematic.validation.*
import java.nio.file.Files
import java.util.Locale
import kotlin.test.*

class DialogueReferenceTest {
    private fun scene(): JsonObject {
        val root =
            JsonParser.parseString(javaClass.getResource("/scenes/market.json")!!.readText())
                .asJsonObject
        root.getAsJsonObject("template").getAsJsonArray("slots").remove(1)
        root.question().apply {
            remove("text")
            remove("choices")
            addProperty("dialogueId", "city.guard")
            add("outcomes", JsonParser.parseString("""["gate","square"]"""))
        }
        return root
    }

    private fun JsonObject.question() = getAsJsonArray("dialogue").last().asJsonObject

    @Test
    fun roundTripPlaceAndReturnOnlyOneDeclaredExit() {
        val doc = SceneDocument.fromJson(scene().toString())
        val saved = doc.toJson()
        assertFalse(saved.contains("Where would"))
        assertFalse(saved.contains("To the gate"))
        val loaded = SceneDocument.fromJson(saved)
        assertEquals(saved, loaded.toJson())
        val origin = requireNotNull(loaded.template).origin
        val chapter =
            loaded
                .instantiate(
                    origin,
                    0.0,
                    TemplateBindings()
                        .actor("host", SceneActor(ActorSource.MODEL, "innkeeper"))
                        .position("door", origin),
                )
                .chapters
                .getValue("market")
        val results = mutableListOf<DialogueResult>()
        DialogueTrack(
                chapter.plan,
                chapter.dialogue,
                { Locale.GERMAN },
                { _, _ -> error("No inline text lookup expected") },
                { prompt ->
                    assertEquals("city.guard", prompt.line.reference?.id)
                    assertNull(prompt.text)
                    assertTrue(prompt.choices.isEmpty())
                    assertFalse(prompt.answer("local-node"))
                    assertTrue(prompt.answer("square"))
                    assertFalse(prompt.answer("gate"))
                    object : DialoguePanel {
                        override fun close() {}
                    }
                },
                results::add,
            )
            .use {
                it.frame(it.limit(9.0), 0, null)
                assertFalse(it.waiting(1))
            }
        assertEquals("square", results.single().answer)
    }

    @Test
    fun missingOrChangedConversationsDoNotReplaceAnExport() {
        val folder = Files.createTempDirectory("dialogue-check")
        try {
            val catalog = mutableMapOf("city.guard" to setOf("gate", "square"))
            val store = SceneStore(folder, SceneValidator({ it.checkDialogues(catalog::get) }))
            val original = scene().toString()
            assertNull(store.save("market", original).problem)
            catalog["city.guard"] = setOf("gate")
            assertEquals(
                SceneProblem(SceneError.UNKNOWN_REFERENCE, "$.dialogue[3].outcomes"),
                store.load("market").problem,
            )
            catalog["city.guard"] = setOf("gate", "square")
            val bad =
                scene().apply {
                    getAsJsonObject("chapters")
                        .getAsJsonObject("gate")
                        .add(
                            "dialogue",
                            JsonParser.parseString(
                                """[{"mode":"NARRATOR","seconds":0,"duration":0.1,"dialogueId":"ending"}]"""
                            ),
                        )
                }
            assertEquals(
                SceneProblem(
                    SceneError.UNKNOWN_REFERENCE,
                    "$.chapters.gate.dialogue[0].dialogueId",
                ),
                store.save("market", bad.toString()).problem,
            )
            assertEquals(original, Files.readString(folder.resolve("market.json")))
            catalog["ending"] = emptySet()
            assertNull(store.save("market", bad.toString()).problem)
        } finally {
            Files.deleteIfExists(folder.resolve("market.json"))
            Files.delete(folder)
        }
    }

    @Test
    fun rejectAmbiguousReferencesAndMismatchedBranches() {
        fun problem(change: JsonObject.() -> Unit) =
            SceneValidator()
                .validate("market", scene().apply { question().change() }.toString())
                .problem
        assertEquals("$.dialogue[3].text", problem { add("text", JsonObject()) }?.path)
        assertEquals("$.dialogue[3].choices", problem { add("choices", JsonArray()) }?.path)
        assertEquals(SceneError.INVALID_ID, problem { addProperty("dialogueId", "../city") }?.code)
        assertEquals(
            SceneError.DUPLICATE_ID,
            problem { getAsJsonArray("outcomes").add("gate") }?.code,
        )
        assertEquals("$.dialogue[3].outcomes", problem { remove("outcomes") }?.path)
        assertEquals("$.decision.branches", problem { getAsJsonArray("outcomes").remove(0) }?.path)
    }
}
