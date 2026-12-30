package gg.grounds.cinematic.asset

import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraPath
import gg.grounds.cinematic.scene.Cinematic
import gg.grounds.cinematic.scene.CompiledCinematic
import gg.grounds.cinematic.validation.assetId
import java.nio.file.*

/** World-local, immutable exports. Resolve the complete sequence before taking the camera. */
public class CinematicFiles(private val directory: Path) {
    private fun file(folder: String, id: String): Path {
        require(assetId.matches(id))
        val parent = directory.resolve(folder)
        require(!Files.isSymbolicLink(directory) && !Files.isSymbolicLink(parent))
        return parent.resolve("$id.json")
    }

    private fun read(path: Path): String {
        require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && Files.size(path) <= 262144)
        return Files.readString(path)
    }

    /**
     * Reads a sequence and its referenced paths from local storage.
     *
     * @throws IllegalArgumentException for invalid IDs, links, missing assets, documents over 256
     *   KiB or unresolved references.
     */
    public fun load(id: String): CompiledCinematic {
        val cinematic = Cinematic.fromJson(read(file("sequences", id)))
        return cinematic.compile { CameraPath.fromJson(read(file("paths", it))) }
    }

    /**
     * Writes a path and single-shot sequence with the same [id]. The saved draft remains untouched.
     *
     * @throws java.nio.file.FileAlreadyExistsException if either destination exists.
     * @throws IllegalArgumentException for invalid IDs, oversized files or an unplayable draft.
     */
    public fun export(id: String, draft: CameraDraft) {
        val sequence = file("sequences", id)
        val path = file("paths", id)
        draft.compile()
        val pathJson = requireNotNull(draft.path).toJson()
        val sequenceJson = draft.cinematic(id).toJson()
        require(pathJson.toByteArray().size <= 262144 && sequenceJson.toByteArray().size <= 262144)
        if (
            Files.exists(sequence, LinkOption.NOFOLLOW_LINKS) ||
                Files.exists(path, LinkOption.NOFOLLOW_LINKS)
        )
            throw FileAlreadyExistsException(id)
        Files.createDirectories(sequence.parent)
        Files.createDirectories(path.parent)
        writeNew(path, pathJson)
        try {
            writeNew(sequence, sequenceJson)
        } catch (e: Exception) {
            Files.deleteIfExists(path)
            throw e
        }
    }

    private fun writeNew(path: Path, contents: String) {
        val tmp = Files.createTempFile(path.parent, "export-", ".tmp")
        try {
            Files.writeString(tmp, contents)
            Files.move(tmp, path)
        } finally {
            Files.deleteIfExists(tmp)
        }
    }
}
