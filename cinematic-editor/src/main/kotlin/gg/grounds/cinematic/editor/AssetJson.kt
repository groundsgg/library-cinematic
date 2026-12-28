package gg.grounds.cinematic.editor

import com.google.gson.*
import gg.grounds.cinematic.core.*

/** Drafts keep their v1/v2 layout. Published paths and sequences have distinct type tags. */
internal object AssetJson {
    private val json = GsonBuilder().setStrictness(Strictness.STRICT).setPrettyPrinting().create()

    private fun document(type: String?, version: Int, key: String, items: List<JsonObject>) =
        json.toJson(
            JsonObject().apply {
                if (type != null) addProperty("type", type)
                addProperty("version", version)
                add(key, JsonArray().apply { items.forEach { add(it) } })
            }
        )

    private fun vector(v: Vec3) =
        JsonArray().apply {
            add(v.x)
            add(v.y)
            add(v.z)
        }

    private fun point(node: PathPoint) =
        JsonObject().apply {
            add("position", vector(node.point.position))
            add("lookAt", vector(node.point.lookAt))
            addProperty("holdSeconds", node.point.holdSeconds)
            addProperty("speed", node.outgoing.speed)
            addProperty("easing", node.outgoing.easing.name)
        }

    private fun event(cue: Cue) =
        JsonObject().apply {
            addProperty("caption", cue.caption)
            addProperty("sound", cue.sound.name)
            addProperty("grade", cue.grade.name)
            addProperty("transition", cue.transition.name)
        }

    fun draft(draft: CameraDraft): String {
        val points =
            draft.nodes.map { node ->
                point(node.motion).apply {
                    if (node.cue != Cue() || node.outgoing.cut)
                        add(
                            "timeline",
                            event(node.cue).apply { addProperty("cut", node.outgoing.cut) },
                        )
                }
            }
        return document(null, if (points.any { it.has("timeline") }) 2 else 1, "points", points)
    }

    fun path(path: CameraPath) =
        document(
            "camera-path",
            1,
            "points",
            path.points.map { point(it).apply { addProperty("cut", it.outgoing.cut) } },
        )

    fun sequence(sequence: Cinematic) =
        document(
            "cinematic",
            if (sequence.shots.any { it.pan != null }) 2 else 1,
            "shots",
            sequence.shots.map { shot ->
                JsonObject().apply {
                    addProperty("path", shot.path)
                    shot.pan?.let { pan ->
                        add(
                            "pan",
                            JsonObject().apply {
                                addProperty("easing", pan.easing.name)
                                add(
                                    "keys",
                                    JsonArray().apply {
                                        pan.keys.forEach { key ->
                                            add(
                                                JsonObject().apply {
                                                    addProperty("seconds", key.seconds)
                                                    addProperty("yaw", key.yaw)
                                                    addProperty("pitch", key.pitch)
                                                }
                                            )
                                        }
                                    },
                                )
                            },
                        )
                    }
                    add(
                        "cues",
                        JsonArray().apply {
                            shot.cues.forEach { (index, cue) ->
                                add(event(cue).apply { addProperty("point", index + 1) })
                            }
                        },
                    )
                }
            },
        )

    private fun JsonElement.number(): Double {
        require(isJsonPrimitive && asJsonPrimitive.isNumber)
        return asDouble.also { require(it.isFinite()) }
    }

    private fun JsonObject.string(key: String): String {
        val value = get(key).asJsonPrimitive
        require(value.isString)
        return value.asString
    }

    private fun JsonObject.cut(): Boolean {
        val value = get("cut").asJsonPrimitive
        require(value.isBoolean)
        return value.asBoolean
    }

    private fun JsonObject.items(key: String): List<JsonObject> {
        val values = getAsJsonArray(key)
        require(values.size() <= 128)
        return values.map { it.asJsonObject }
    }

    private fun JsonElement.vector(): Vec3 {
        val xyz = asJsonArray
        require(xyz.size() == 3)
        return Vec3(xyz[0].number(), xyz[1].number(), xyz[2].number())
    }

    private fun JsonObject.motion(cut: Boolean) =
        PathPoint(
            Point(get("position").vector(), get("lookAt").vector(), get("holdSeconds").number()),
            Leg(get("speed").number(), easing = Easing.valueOf(string("easing")), cut = cut),
        )

    private fun JsonObject.cue() =
        Cue(
            string("caption"),
            CueSound.valueOf(string("sound")),
            Grade.valueOf(string("grade")),
            Transition.valueOf(string("transition")),
        )

    private fun <T> read(source: String, type: String?, parse: (JsonObject) -> T): T {
        try {
            val root = requireNotNull(json.fromJson(source, JsonObject::class.java))
            if (type == null) require(!root.has("type"))
            else {
                require(root.string("type") == type)
                val version = root["version"].number()
                require(version == 1.0 || (type == "cinematic" && version == 2.0))
            }
            return parse(root)
        } catch (e: RuntimeException) {
            throw IllegalArgumentException("Invalid ${type?:"camera draft"} document", e)
        }
    }

    fun readDraft(source: String) =
        read(source, null) { root ->
            val points = root.items("points")
            require(root["version"].number() == if (points.any { it.has("timeline") }) 2.0 else 1.0)
            CameraDraft(
                points.map { p ->
                    val t = p["timeline"]?.asJsonObject
                    val node = p.motion(t?.cut() ?: false)
                    CameraNode(node.point, node.outgoing, t?.cue() ?: Cue())
                }
            )
        }

    fun readPath(source: String) =
        read(source, "camera-path") { root ->
            CameraPath(
                root.items("points").map { p ->
                    require(!p.has("timeline"))
                    p.motion(p.cut())
                }
            )
        }

    fun readSequence(source: String) =
        read(source, "cinematic") { root ->
            Cinematic(
                root.items("shots").map { shot ->
                    val cues = mutableMapOf<Int, Cue>()
                    for (event in shot.items("cues")) {
                        val n = event["point"].number()
                        require(n in 1.0..128.0 && n == n.toInt().toDouble())
                        require(cues.put(n.toInt() - 1, event.cue()) == null)
                    }
                    val pan =
                        shot["pan"]?.asJsonObject?.let { p ->
                            require(root["version"].number() == 2.0)
                            Pan(
                                p.items("keys").map { key ->
                                    PanKey(
                                        key["seconds"].number(),
                                        key["yaw"].number(),
                                        key["pitch"].number(),
                                    )
                                },
                                Easing.valueOf(p.string("easing")),
                            )
                        }
                    Shot(shot.string("path"), cues, pan)
                }
            )
        }
}
