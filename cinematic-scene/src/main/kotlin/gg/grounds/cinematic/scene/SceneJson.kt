package gg.grounds.cinematic.scene

import com.google.gson.*
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import gg.grounds.cinematic.validation.SCENE_BYTE_LIMIT
import gg.grounds.cinematic.validation.SceneError
import gg.grounds.cinematic.validation.SceneFault
import gg.grounds.cinematic.validation.failScene
import java.io.IOException

/** Keep field locations and reject duplicate members before a JSON tree can overwrite them. */
@JvmSynthetic
public fun sceneJson(source: String): JsonObject {
    if (source.length > SCENE_BYTE_LIMIT || source.toByteArray().size > SCENE_BYTE_LIMIT)
        failScene(SceneError.TOO_LARGE, "$")
    val reader = JsonReader(source.reader()).apply { strictness = Strictness.STRICT }
    fun value(depth: Int): JsonElement {
        if (depth > 32) failScene(SceneError.MALFORMED, reader.path)
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT ->
                JsonObject().apply {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        if (has(key)) failScene(SceneError.DUPLICATE_ID, reader.path)
                        add(key, value(depth + 1))
                    }
                    reader.endObject()
                }
            JsonToken.BEGIN_ARRAY ->
                JsonArray().apply {
                    reader.beginArray()
                    while (reader.hasNext()) add(value(depth + 1))
                    reader.endArray()
                }
            JsonToken.STRING -> JsonPrimitive(reader.nextString())
            JsonToken.BOOLEAN -> JsonPrimitive(reader.nextBoolean())
            JsonToken.NUMBER -> {
                val path = reader.path
                val number = reader.nextString().toDouble()
                if (!number.isFinite()) failScene(SceneError.NON_FINITE, path)
                JsonPrimitive(number)
            }
            else -> failScene(SceneError.MALFORMED, reader.path)
        }
    }
    try {
        val root = value(0)
        if (!root.isJsonObject || reader.peek() != JsonToken.END_DOCUMENT)
            failScene(SceneError.MALFORMED, "$")
        return root.asJsonObject
    } catch (_: IOException) {
        failScene(SceneError.MALFORMED, reader.path)
    }
}

@JvmSynthetic
/** Preserve nested diagnostics and report invalid values at the given field. */
public inline fun <T> sceneField(path: String, read: () -> T): T =
    try {
        read()
    } catch (e: SceneFault) {
        throw e
    } catch (_: RuntimeException) {
        failScene(SceneError.MALFORMED, path)
    }
