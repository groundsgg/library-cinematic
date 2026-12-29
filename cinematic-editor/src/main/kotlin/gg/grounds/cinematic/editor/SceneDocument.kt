package gg.grounds.cinematic.editor

import java.util.Collections

/**
 * A portable scene with local camera paths and one ordered sequence. Construction resolves the
 * shots and checks timings without acquiring viewers, renderers or actors. Hosts supply actor
 * references and event handlers at playback time.
 *
 * @property id Scene identifier. Scene and path IDs use 1–48 lowercase ASCII letters, digits,
 *   underscores or hyphens.
 * @property sequence Authored shots, cues and stage tracks.
 * @throws IllegalArgumentException for invalid IDs, missing paths or invalid playback timings.
 */
class SceneDocument(val id: String, paths: Map<String, CameraPath>, val sequence: Cinematic) {
    /** Snapshot of up to 128 local paths, ordered by ID for reproducible exports. */
    val paths: Map<String, CameraPath> = Collections.unmodifiableMap(paths.toSortedMap())

    /** Validated playback plan with all shot references resolved. */
    val plan: CompiledCinematic

    init {
        require(assetId.matches(id)) { "Invalid scene ID" }
        require(this.paths.size in 1..128 && this.paths.keys.all(assetId::matches)) {
            "Invalid scene paths"
        }
        sequence.shots.forEachIndexed { index, shot ->
            if (shot.path !in this.paths)
                failScene(SceneError.UNKNOWN_REFERENCE, "$.shots[$index].path")
        }
        plan = sequence.compile(this.paths::getValue)
    }

    /** Encode only authored scene data as a version 1 document. */
    fun toJson(): String = AssetJson.scene(this)

    /** Portable scene decoding. */
    companion object {
        /**
         * Parse a scene in memory without reading or rewriting any referenced files.
         *
         * @throws IllegalArgumentException for malformed data or an unsupported document version.
         */
        @JvmStatic fun fromJson(json: String): SceneDocument = AssetJson.readScene(json)
    }
}
