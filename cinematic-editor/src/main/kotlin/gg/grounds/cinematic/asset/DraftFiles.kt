package gg.grounds.cinematic.asset

import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.validation.assetId
import java.nio.file.*

/**
 * Synchronous store for trusted local drafts. Scope the directory and enforce overwrite permissions
 * in the host.
 */
public class DraftFiles(private val directory: Path) {
    private fun file(name: String): Path {
        require(assetId.matches(name)) {
            "Use 1–48 lowercase letters, digits, underscores or hyphens."
        }
        return directory.resolve("$name.json")
    }

    /** Checks for an entry at the validated [name] without following its final link. */
    public fun exists(name: String): Boolean = Files.exists(file(name), LinkOption.NOFOLLOW_LINKS)

    /**
     * Atomically replaces the named draft using a sibling temporary file.
     *
     * @throws java.io.IOException if the filesystem cannot write or atomically replace the file.
     */
    public fun save(name: String, draft: CameraDraft) {
        val target = file(name)
        Files.createDirectories(directory)
        val tmp = Files.createTempFile(directory, "draft-", ".tmp")
        try {
            val json = draft.toJson()
            require(json.toByteArray().size <= 262144)
            Files.writeString(tmp, json)
            Files.move(
                tmp,
                target,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    /**
     * Reads a regular file up to 256 KiB. Supply [name] without its extension.
     *
     * @throws IllegalArgumentException for missing, oversized or malformed drafts.
     */
    public fun load(name: String): CameraDraft {
        val target = file(name)
        require(
            Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && Files.size(target) <= 262144
        ) {
            "Check the file name and size (max 256 KiB)."
        }
        return CameraDraft.fromJson(Files.readString(target))
    }
}
