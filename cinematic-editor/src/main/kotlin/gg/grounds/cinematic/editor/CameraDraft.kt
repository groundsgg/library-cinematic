package gg.grounds.cinematic.editor

import gg.grounds.cinematic.core.*
import java.nio.file.*

/** A node owns the timing of the leg leaving it. */
public data class CameraNode
@JvmOverloads
constructor(
    public val point: Point,
    public val outgoing: Leg = Leg(),
    public val cue: Cue = Cue(),
) {
    internal val motion = PathPoint(point, outgoing)
}

public class CameraDraft(nodes: List<CameraNode> = emptyList()) {
    public val nodes: List<CameraNode> = java.util.Collections.unmodifiableList(nodes.toList())
    public val path: CameraPath?
    public val flight: Flight?
        get() = path?.flight

    public fun cinematic(pathId: String): Cinematic {
        requireNotNull(path)
        val cues = nodes.indices.filter { nodes[it].cue != Cue() }.associateWith { nodes[it].cue }
        return Cinematic(listOf(Shot(pathId, cues)))
    }

    public fun compile(): CompiledCinematic = cinematic("draft").compile { requireNotNull(path) }

    init {
        require(nodes.size <= 128) { "Use at most 128 points." }
        require(nodes.zipWithNext().none { (a, b) -> a.point.position == b.point.position }) {
            "Move before adding another point."
        }
        path = if (nodes.size < 2) null else CameraPath(nodes.map { it.motion })
    }

    public fun toJson(): String = AssetJson.draft(this)

    public companion object {
        @JvmStatic public fun fromJson(json: String): CameraDraft = AssetJson.readDraft(json)
    }
}

class DraftFiles(private val directory: Path) {
    private fun file(name: String): Path {
        require(assetId.matches(name)) {
            "Use 1–48 lowercase letters, digits, underscores or hyphens."
        }
        return directory.resolve("$name.json")
    }

    fun exists(name: String): Boolean = Files.exists(file(name), LinkOption.NOFOLLOW_LINKS)

    fun save(name: String, draft: CameraDraft) {
        val target = file(name)
        Files.createDirectories(directory)
        val tmp = Files.createTempFile(directory, "draft-", ".tmp")
        try {
            Files.writeString(tmp, draft.toJson())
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

    fun load(name: String): CameraDraft {
        val target = file(name)
        require(
            Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && Files.size(target) <= 262144
        ) {
            "Check the file name and size (max 256 KiB)."
        }
        return CameraDraft.fromJson(Files.readString(target))
    }
}
