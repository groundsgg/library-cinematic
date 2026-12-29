package gg.grounds.cinematic.asset

import com.google.gson.JsonParser
import gg.grounds.cinematic.validation.SceneError
import gg.grounds.cinematic.validation.SceneProblem
import java.nio.file.*
import kotlin.test.*
import org.junit.jupiter.api.io.TempDir

class SceneValidationTest {
    private val source =
        requireNotNull(javaClass.getResourceAsStream("/scenes/market.json")).bufferedReader().use {
            it.readText()
        }
    private val validator = SceneValidator()

    private fun problem(text: String, code: SceneError, path: String) {
        val result = validator.validate("market", text)
        assertEquals("market", result.assetId)
        assertNull(result.document)
        assertEquals(SceneProblem(code, path), result.problem)
    }

    @Test
    fun locateInvalidData() {
        problem(
            source.replace("\"path\": \"market\"", "\"path\": \"missing\""),
            SceneError.UNKNOWN_REFERENCE,
            "$.shots[0].path",
        )
        problem(
            source.replace("\"target\": \"guard\"", "\"target\": \"missing\""),
            SceneError.UNKNOWN_REFERENCE,
            "$.stage.focus[0].target",
        )
        problem(
            source.replace("7.3,", "-1,"),
            SceneError.INVALID_TIME,
            "$.stage.actors[0].clips[0].start",
        )
        problem(
            source.replace("7.3,", "100,"),
            SceneError.INVALID_TIME,
            "$.stage.actors[0].clips[0]",
        )
        problem(
            source.replaceFirst("27,", "1e999,"),
            SceneError.NON_FINITE,
            "$.paths[0].points[0].position[0]",
        )
        problem(
            source.replaceFirst("\"version\": 1", "\"version\": 2"),
            SceneError.UNSUPPORTED_VERSION,
            "$.version",
        )
        problem(
            source.replaceFirst("\"version\": 1", "\"version\": 1, \"version\": 1"),
            SceneError.DUPLICATE_ID,
            "$.version",
        )
        assertEquals(
            SceneProblem(SceneError.INVALID_ID, "$.id"),
            validator.validate("market2", source).problem,
        )
        val root = JsonParser.parseString(source).asJsonObject
        val actors = root.getAsJsonObject("stage").getAsJsonArray("actors")
        actors.add(actors[0].deepCopy())
        problem(root.toString(), SceneError.DUPLICATE_ID, "$.stage.actors[1].id")
        val paths = root.getAsJsonArray("paths")
        paths.add(paths[0].deepCopy())
        problem(root.toString(), SceneError.DUPLICATE_ID, "$.paths[${paths.size() - 1}].id")
    }

    @Test
    fun hostChecksRunOnlyAfterDataValidation() {
        var calls = 0
        val missing = SceneProblem(SceneError.MISSING_CAPABILITY, "$.stage.actors[0].reference")
        val checks =
            SceneValidator(
                SceneCheck {
                    calls++
                    assertEquals("guard", it.plan.stage.actors.single().reference)
                    missing
                },
                SceneCheck { fail("Expected short circuit") },
            )
        assertEquals(SceneError.MALFORMED, checks.validate("market", "{}").problem?.code)
        assertEquals(SceneError.INVALID_ID, checks.validate("other", source).problem?.code)
        assertEquals(0, calls)
        val result = checks.validate("market", source)
        assertNull(result.document)
        assertEquals(missing, result.problem)
        assertEquals(1, calls)
    }

    @Test
    fun rejectedWritesPreserveLastValidScene(@TempDir dir: Path) {
        val store = SceneStore(dir.resolve("scenes"))
        assertEquals(SceneError.NOT_FOUND, store.load("market").problem?.code)
        assertNotNull(store.save("market", source).document)
        val file = dir.resolve("scenes/market.json")
        assertEquals(SceneError.MALFORMED, store.save("market", "{").problem?.code)
        val oversized = "é".repeat(SceneValidator.MAX_BYTES / 2 + 1)
        assertEquals(SceneError.TOO_LARGE, store.save("market", oversized).problem?.code)
        assertEquals(source, Files.readString(file))
        val next = source.replace("demo:farewell", "demo:updated")
        assertNotNull(store.save("market", next).document)
        assertContains(assertNotNull(store.load("market").document).toJson(), "demo:updated")
        Files.writeString(file, oversized)
        assertEquals(SceneError.TOO_LARGE, store.load("market").problem?.code)
        Files.write(file, byteArrayOf(-1))
        assertEquals(SceneError.MALFORMED, store.load("market").problem?.code)
    }

    @Test
    fun rejectTraversalAndLinks(@TempDir dir: Path) {
        val root = Files.createDirectory(dir.resolve("scenes"))
        val store = SceneStore(root)
        assertEquals(SceneError.INVALID_ID, store.load("../market").problem?.code)
        assertEquals(SceneError.INVALID_ID, store.save("../market", source).problem?.code)
        val outside = Files.writeString(dir.resolve("outside.json"), source)
        val link = Files.createSymbolicLink(root.resolve("market.json"), outside)
        val parent = Files.createSymbolicLink(dir.resolve("alias"), dir)
        for (candidate in listOf(store, SceneStore(parent.resolve("scenes")))) {
            assertEquals(SceneError.UNSAFE_FILE, candidate.load("market").problem?.code)
            assertEquals(SceneError.UNSAFE_FILE, candidate.save("market", source).problem?.code)
        }
        assertTrue(Files.isSymbolicLink(link))
        assertEquals(source, Files.readString(outside))
        Files.delete(link)
        assertEquals(
            SceneError.UNSAFE_FILE,
            SceneStore(parent.resolve("scenes")).save("market", source).problem?.code,
        )
    }
}
