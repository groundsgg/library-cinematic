package gg.grounds.cinematic.asset

import com.google.gson.*
import gg.grounds.cinematic.asset.DocumentJson.fields
import gg.grounds.cinematic.asset.DocumentJson.number
import gg.grounds.cinematic.asset.DocumentJson.string
import gg.grounds.cinematic.audio.*
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.*
import gg.grounds.cinematic.story.*
import gg.grounds.cinematic.visual.*

internal object MediaJson {
    fun point(v: Vec3) =
        JsonArray().apply {
            add(v.x)
            add(v.y)
            add(v.z)
        }

    fun position(v: JsonElement): Vec3 {
        val coords = v.asJsonArray
        require(coords.size() == 3 && coords.all { it.asJsonPrimitive.isNumber })
        return Vec3(coords[0].asDouble, coords[1].asDouble, coords[2].asDouble)
    }

    private fun effect(value: VisualEffect) =
        JsonObject().apply {
            addProperty("channel", value.channel.name)
            addProperty("id", value.id)
        }

    fun write(root: JsonObject, chapter: StoryChapter) {
        if (chapter.audio.isNotEmpty())
            root.add(
                "audio",
                JsonArray().apply {
                    for (c in chapter.audio) add(
                        JsonObject().apply {
                            addProperty("asset", c.asset)
                            addProperty("bus", c.bus.name)
                            addProperty("start", c.start)
                            addProperty("end", c.end)
                            c.position?.let { add("position", point(it)) }
                            c.actor?.let { addProperty("actor", it) }
                            c.period?.let { addProperty("period", it) }
                            addProperty("offset", c.offset)
                            addProperty("volume", c.volume)
                            addProperty("fadeIn", c.fadeIn)
                            addProperty("fadeOut", c.fadeOut)
                        }
                    )
                },
            )
        if (chapter.visuals.layers.isNotEmpty())
            root.add(
                "visuals",
                JsonArray().apply {
                    for (layer in chapter.visuals.layers) add(
                        JsonObject().apply {
                            addProperty("required", layer.required)
                            add(
                                "providers",
                                JsonArray().apply { layer.choices.forEach { add(effect(it)) } },
                            )
                            add(
                                "keys",
                                JsonArray().apply {
                                    layer.samples.forEach { key ->
                                        add(
                                            JsonObject().apply {
                                                addProperty("seconds", key.seconds)
                                                addProperty("intensity", key.intensity)
                                            }
                                        )
                                    }
                                },
                            )
                        }
                    )
                },
            )
    }

    fun audio(root: JsonObject) =
        sceneField("$.audio") {
            root["audio"]
                ?.asJsonArray
                ?.mapIndexed { i, item ->
                    val path = "$.audio[$i]"
                    sceneField(path) {
                        with(item.asJsonObject) {
                            fields(
                                setOf(
                                    "asset",
                                    "bus",
                                    "start",
                                    "end",
                                    "position",
                                    "actor",
                                    "period",
                                    "offset",
                                    "volume",
                                    "fadeIn",
                                    "fadeOut",
                                ),
                                path,
                            )
                            fun optional(key: String) = get(key)?.let { number(key) }
                            AudioClip(
                                get("asset").string(),
                                AudioBus.valueOf(get("bus").string()),
                                number("start"),
                                number("end"),
                                get("position")?.let(::position),
                                get("actor")?.string(),
                                optional("period"),
                                optional("offset") ?: 0.0,
                                optional("volume") ?: 1.0,
                                optional("fadeIn") ?: 0.0,
                                optional("fadeOut") ?: 0.0,
                            )
                        }
                    }
                }
                .orEmpty()
        }

    fun visuals(root: JsonObject) =
        sceneField("$.visuals") {
            val layers =
                root["visuals"]
                    ?.asJsonArray
                    ?.mapIndexed { i, item ->
                        val path = "$.visuals[$i]"
                        sceneField(path) {
                            with(item.asJsonObject) {
                                fields(setOf("providers", "keys", "required"), path)
                                val providers =
                                    getAsJsonArray("providers").map {
                                        with(it.asJsonObject) {
                                            fields(setOf("channel", "id"), "$path.providers")
                                            VisualEffect(
                                                VisualChannel.valueOf(get("channel").string()),
                                                get("id").string(),
                                            )
                                        }
                                    }
                                require(providers.isNotEmpty())
                                val keys =
                                    getAsJsonArray("keys").map {
                                        with(it.asJsonObject) {
                                            fields(setOf("seconds", "intensity"), "$path.keys")
                                            EffectKey(number("seconds"), number("intensity"))
                                        }
                                    }
                                val required =
                                    get("required")?.let {
                                        require(it.asJsonPrimitive.isBoolean)
                                        it.asBoolean
                                    } ?: false
                                VisualLayer(providers.first(), keys, providers.drop(1), required)
                            }
                        }
                    }
                    .orEmpty()
            VisualPreset(*layers.toTypedArray())
        }
}
