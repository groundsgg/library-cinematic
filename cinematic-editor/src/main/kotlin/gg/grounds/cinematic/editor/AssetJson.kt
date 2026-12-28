package gg.grounds.cinematic.editor

import com.google.gson.*
import gg.grounds.cinematic.core.*

/** Drafts keep their v1/v2 layout. Published paths and sequences have distinct type tags. */
internal object AssetJson {
    private val json = GsonBuilder().setStrictness(Strictness.STRICT).setPrettyPrinting().create()

    private fun document(
        type: String?,
        version: Int,
        key: String,
        items: List<JsonObject>,
        pan: Pan? = null,
    ) =
        json.toJson(
            JsonObject().apply {
                if (type != null) addProperty("type", type)
                addProperty("version", version)
                pan?.let { add("pan", panJson(it)) }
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
            cue.scene?.let { scene ->
                add(
                    "scene",
                    JsonObject().apply {
                        scene.timeOfDay?.let { addProperty("timeOfDay", it) }
                        scene.weather?.let { addProperty("weather", it.name) }
                        scene.shake?.let {
                            addProperty("shake", it)
                            addProperty("shakeSeconds", scene.shakeSeconds)
                        }
                        scene.event?.let { addProperty("event", it) }
                    },
                )
            }
            val fx = cue.effects
            if (fx != CueEffects())
                add(
                    "effects",
                    JsonObject().apply {
                        addProperty("durationMs", fx.durationMs)
                        addProperty("strength", fx.strength)
                        fx.vignette?.let { addProperty("vignette", it) }
                        fx.bloom?.let { addProperty("bloom", it) }
                    },
                )
        }

    private fun panJson(pan: Pan) =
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
        }

    private fun JsonObject.readPan() =
        Pan(
            items("keys").map {
                PanKey(it["seconds"].number(), it["yaw"].number(), it["pitch"].number())
            },
            Easing.valueOf(string("easing")),
        )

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
        return document(
            null,
            if (draft.nodes.any { it.cue.scene != null }) 5
            else if (draft.nodes.any { it.cue.effects != CueEffects() }) 4
            else if (draft.pan != null) 3 else if (points.any { it.has("timeline") }) 2 else 1,
            "points",
            points,
            draft.pan,
        )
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
            if (sequence.shots.any { shot -> shot.cues.values.any { it.scene != null } }) 4
            else if (
                sequence.shots.any { shot -> shot.cues.values.any { it.effects != CueEffects() } }
            )
                3
            else if (sequence.shots.any { it.pan != null }) 2 else 1,
            "shots",
            sequence.shots.map { shot ->
                JsonObject().apply {
                    addProperty("path", shot.path)
                    shot.pan?.let { add("pan", panJson(it)) }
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

    private fun JsonObject.integer(key: String) =
        get(key)?.number()?.let {
            require(it == it.toInt().toDouble())
            it.toInt()
        }

    private fun JsonObject.cue() =
        Cue(
            string("caption"),
            CueSound.valueOf(string("sound")),
            Grade.valueOf(string("grade")),
            Transition.valueOf(string("transition")),
            get("effects")?.asJsonObject?.let {
                CueEffects(
                    it.integer("durationMs") ?: 650,
                    it.integer("strength") ?: 100,
                    it.integer("vignette"),
                    it.integer("bloom"),
                )
            } ?: CueEffects(),
            get("scene")?.asJsonObject?.let {
                SceneCue(
                    it.integer("timeOfDay"),
                    if (it.has("weather")) Sky.valueOf(it.string("weather")) else null,
                    it.get("shake")?.number(),
                    it.get("shakeSeconds")?.number() ?: 1.0,
                    if (it.has("event")) it.string("event") else null,
                )
            },
        )

    private fun <T> read(source: String, type: String?, parse: (JsonObject) -> T): T {
        try {
            val root = requireNotNull(json.fromJson(source, JsonObject::class.java))
            if (type == null) require(!root.has("type"))
            else {
                require(root.string("type") == type)
                val version = root["version"].number()
                require(
                    version == 1.0 ||
                        (type == "cinematic" &&
                            (version == 2.0 || version == 3.0 || version == 4.0))
                )
            }
            return parse(root)
        } catch (e: RuntimeException) {
            throw IllegalArgumentException("Invalid ${type?:"camera draft"} document", e)
        }
    }

    fun readDraft(source: String) =
        read(source, null) { root ->
            val points = root.items("points")
            val pan = root["pan"]?.asJsonObject?.readPan()
            require(
                root["version"].number() ==
                    if (points.any { it["timeline"]?.asJsonObject?.has("scene") == true }) 5.0
                    else if (points.any { it["timeline"]?.asJsonObject?.has("effects") == true })
                        4.0
                    else if (pan != null) 3.0
                    else if (points.any { it.has("timeline") }) 2.0 else 1.0
            )
            CameraDraft(
                points.map { p ->
                    val t = p["timeline"]?.asJsonObject
                    val node = p.motion(t?.cut() ?: false)
                    CameraNode(node.point, node.outgoing, t?.cue() ?: Cue())
                },
                pan,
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
                        require(!event.has("scene") || root["version"].number() >= 4.0)
                        require(!event.has("effects") || root["version"].number() >= 3.0)
                        val n = event["point"].number()
                        require(n in 1.0..128.0 && n == n.toInt().toDouble())
                        require(cues.put(n.toInt() - 1, event.cue()) == null)
                    }
                    val pan =
                        shot["pan"]?.asJsonObject?.let { p ->
                            require(root["version"].number() >= 2.0)
                            p.readPan()
                        }
                    Shot(shot.string("path"), cues, pan)
                }
            )
        }
}
