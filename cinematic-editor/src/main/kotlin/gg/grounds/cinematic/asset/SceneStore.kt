package gg.grounds.cinematic.asset

import gg.grounds.cinematic.validation.SceneError
import gg.grounds.cinematic.validation.SceneProblem
import gg.grounds.cinematic.validation.assetId
import java.io.IOException
import java.nio.file.*

/**
 * A directory of portable UTF-8 scene documents named after their IDs. The host owns the directory
 * and must prevent concurrent directory replacement. The store rejects symbolic links, including
 * links in the parent chain. Atomic replacement requires filesystem support.
 */
public class SceneStore
@JvmOverloads
constructor(directory: Path, private val validator: SceneValidator = SceneValidator()) {
    private val root = directory.toAbsolutePath().normalize()

    private fun access(id: String, operation: (Path) -> SceneResult): SceneResult {
        fun failure(code: SceneError) = SceneResult(id, SceneProblem(code, "$"))
        if (!assetId.matches(id))
            return SceneResult(id, SceneProblem(SceneError.INVALID_ID, "$.id"))
        val file = root.resolve("$id.json")
        return try {
            if (
                generateSequence(file) { it.parent }.any(Files::isSymbolicLink) ||
                    (Files.exists(file, LinkOption.NOFOLLOW_LINKS) &&
                        !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            ) {
                return failure(SceneError.UNSAFE_FILE)
            }
            operation(file)
        } catch (_: NoSuchFileException) {
            failure(SceneError.NOT_FOUND)
        } catch (_: IOException) {
            failure(SceneError.IO_ERROR)
        }
    }

    /** Read at most one byte beyond the limit before decoding and validating. */
    public fun load(id: String): SceneResult =
        access(id) { file ->
            val bytes =
                Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS).use {
                    it.readNBytes(SceneValidator.MAX_BYTES + 1)
                }
            if (bytes.size > SceneValidator.MAX_BYTES)
                return@access SceneResult(id, SceneProblem(SceneError.TOO_LARGE, "$"))
            val source =
                try {
                    bytes.decodeToString(throwOnInvalidSequence = true)
                } catch (_: java.nio.charset.CharacterCodingException) {
                    return@access SceneResult(id, SceneProblem(SceneError.MALFORMED, "$"))
                }
            validator.validate(id, source)
        }

    /**
     * Validate before writing. Stage bytes in the destination directory and replace the old file
     * only with an atomic move. A filesystem without atomic moves returns [SceneError.IO_ERROR].
     */
    public fun save(id: String, source: String): SceneResult {
        val result = validator.validate(id, source)
        if (result.problem != null) return result
        return access(id) { file ->
            Files.createDirectories(root)
            val temp = Files.createTempFile(root, ".scene-", ".tmp")
            try {
                Files.writeString(temp, source, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
                Files.move(
                    temp,
                    file,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } finally {
                Files.deleteIfExists(temp)
            }
            result
        }
    }
}
