package gg.grounds.cinematic.scene

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** Encode and decode embedded camera tracks in composite story documents. */
public object SceneCodec {
    /** Encode the shared paths for all chapters. */
    public fun writePaths(paths: Map<String, CameraPath>): JsonArray = AssetJson.writePaths(paths)

    /** Read shared paths from a document root. */
    public fun readPaths(root: JsonObject): Map<String, CameraPath> = AssetJson.readPaths(root)

    /** Encode the camera portion of a chapter. */
    public fun writeSequence(sequence: Cinematic): JsonObject = AssetJson.writeSequence(sequence)

    /** Read the camera portion of a chapter. */
    public fun readChapter(root: JsonObject): Cinematic = AssetJson.readChapter(root)
}
