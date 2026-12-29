package gg.grounds.cinematic.scene

import com.google.gson.*
import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.ActorSource
import gg.grounds.cinematic.actor.ClipWindow
import gg.grounds.cinematic.actor.FocusKey
import gg.grounds.cinematic.actor.Motion
import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.actor.Waypoint
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.validation.SceneError
import gg.grounds.cinematic.validation.assetId
import gg.grounds.cinematic.validation.failScene

/** Explicit codecs for editable drafts, standalone assets and portable scenes. */
internal object AssetJson {
    private val json = GsonBuilder().setStrictness(Strictness.STRICT).setPrettyPrinting().create()

    private fun document(
        type: String?,
        version: Int,
        key: String,
        items: List<JsonObject>,
        pan: Pan? = null,
        stage: Stage = Stage(),
    ) =
        json.toJson(
            JsonObject().apply {
                if (!stage.empty) add("stage", stageJson(stage))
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

    private fun JsonObject.readPan(field: String = "$.pan") =
        Pan(
            items("keys").mapIndexed { i, it ->
                PanKey(
                    it.time("seconds", "$field.keys[$i]"),
                    it["yaw"].number(),
                    it["pitch"].number(),
                )
            },
            Easing.valueOf(string("easing")),
        )

    @JvmSynthetic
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
            if (!draft.stage.empty) 6
            else if (draft.nodes.any { it.cue.scene != null }) 5
            else if (draft.nodes.any { it.cue.effects != CueEffects() }) 4
            else if (draft.pan != null) 3 else if (points.any { it.has("timeline") }) 2 else 1,
            "points",
            points,
            draft.pan,
            draft.stage,
        )
    }

    private fun points(path: CameraPath) =
        path.points.map { point(it).apply { addProperty("cut", it.outgoing.cut) } }

    @JvmSynthetic fun path(path: CameraPath) = document("camera-path", 1, "points", points(path))

    @JvmSynthetic
    fun sequence(sequence: Cinematic) =
        document(
            "cinematic",
            if (!sequence.stage.empty) 5
            else if (sequence.shots.any { shot -> shot.cues.values.any { it.scene != null } }) 4
            else if (
                sequence.shots.any { shot -> shot.cues.values.any { it.effects != CueEffects() } }
            )
                3
            else if (sequence.shots.any { it.pan != null }) 2 else 1,
            "shots",
            shots(sequence),
            stage = sequence.stage,
        )

    private fun shots(sequence: Cinematic) =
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
        }

    @JvmSynthetic
    fun scene(scene: SceneDocument): String =
        json.toJson(
            JsonObject().apply {
                addProperty("type", "scene")
                addProperty("version", 1)
                addProperty("id", scene.id)
                add(
                    "paths",
                    array(scene.paths.entries.toList()) { (id, path) ->
                        addProperty("id", id)
                        add("points", JsonArray().apply { points(path).forEach { add(it) } })
                    },
                )
                add("shots", JsonArray().apply { shots(scene.sequence).forEach { add(it) } })
                if (!scene.sequence.stage.empty) add("stage", stageJson(scene.sequence.stage))
            }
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

    private fun JsonObject.time(
        key: String,
        field: String,
        min: Double = 0.0,
        max: Double = Double.MAX_VALUE,
    ): Double {
        val value = sceneField("$field.$key") { get(key).number() }
        if (value !in min..max) failScene(SceneError.INVALID_TIME, "$field.$key")
        return value
    }

    private fun JsonObject.motion(cut: Boolean, field: String = "$.points") =
        PathPoint(
            Point(
                get("position").vector(),
                get("lookAt").vector(),
                time("holdSeconds", field, max = 600.0),
            ),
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
                            (version == 2.0 || version == 3.0 || version == 4.0 || version == 5.0))
                )
            }
            return parse(root)
        } catch (e: RuntimeException) {
            throw IllegalArgumentException("Invalid ${type?:"camera draft"} document", e)
        }
    }

    @JvmSynthetic
    fun readDraft(source: String) =
        read(source, null) { root ->
            val points = root.items("points")
            val pan = root["pan"]?.asJsonObject?.readPan()
            require(
                root["version"].number() ==
                    if (root.has("stage")) 6.0
                    else if (points.any { it["timeline"]?.asJsonObject?.has("scene") == true }) 5.0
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
                root.stage(),
            )
        }

    @JvmSynthetic fun readPath(source: String) = read(source, "camera-path") { it.cameraPath() }

    private fun JsonObject.cameraPath(field: String = "$") =
        CameraPath(
            items("points").mapIndexed { i, p ->
                require(!p.has("timeline"))
                p.motion(p.cut(), "$field.points[$i]")
            }
        )

    @JvmSynthetic
    fun readScene(source: String): SceneDocument =
        sceneField("$") {
            val root = sceneJson(source)
            sceneField("$.type") { require(root.string("type") == "scene") }
            val version = sceneField("$.version") { root["version"].number() }
            if (version != 1.0)
                failScene(
                    SceneError.UNSUPPORTED_VERSION,
                    "$.version",
                    "Unsupported scene version: $version",
                )
            val fields = setOf("type", "version", "id", "paths", "shots", "stage")
            root
                .keySet()
                .firstOrNull { it !in fields }
                ?.let { failScene(SceneError.MALFORMED, "$.$it") }
            val name = sceneField("$.id") { root.string("id") }
            if (!assetId.matches(name)) failScene(SceneError.INVALID_ID, "$.id")
            val paths = mutableMapOf<String, CameraPath>()
            val entries = sceneField("$.paths") { root.items("paths") }
            for ((index, entry) in entries.withIndex()) {
                val field = "$.paths[$index]"
                val id = sceneField("$field.id") { entry.string("id") }
                if (!assetId.matches(id)) failScene(SceneError.INVALID_ID, "$field.id")
                if (id in paths) failScene(SceneError.DUPLICATE_ID, "$field.id")
                paths[id] = sceneField("$field.points") { entry.cameraPath(field) }
            }
            SceneDocument(name, paths, root.sequence())
        }

    @JvmSynthetic
    fun readSequence(source: String) =
        read(source, "cinematic") { root ->
            val version = requireNotNull(root.integer("version"))
            require(root.has("stage") == (version == 5))
            root.sequence(version)
        }

    private fun JsonObject.sequence(standaloneVersion: Int? = null) =
        Cinematic(
            sceneField("$.shots") { items("shots") }
                .mapIndexed { index, shot ->
                    sceneField("$.shots[$index]") {
                        val cues = mutableMapOf<Int, Cue>()
                        for (event in shot.items("cues")) {
                            require(
                                !event.has("scene") ||
                                    standaloneVersion == null ||
                                    standaloneVersion >= 4
                            )
                            require(
                                !event.has("effects") ||
                                    standaloneVersion == null ||
                                    standaloneVersion >= 3
                            )
                            val n = event["point"].number()
                            require(n in 1.0..128.0 && n == n.toInt().toDouble())
                            require(cues.put(n.toInt() - 1, event.cue()) == null)
                        }
                        val pan =
                            shot["pan"]?.asJsonObject?.let { p ->
                                require(standaloneVersion == null || standaloneVersion >= 2)
                                p.readPan("$.shots[$index].pan")
                            }
                        Shot(shot.string("path"), cues, pan)
                    }
                },
            sceneField("$.stage") { stage() },
        )

    // Keep on-disk fields explicit. Reflective construction would bypass validation on native
    // hosts.
    private fun <T> array(items: List<T>, write: JsonObject.(T) -> Unit) =
        JsonArray().apply {
            items.forEach { item -> add(JsonObject().apply { write(item) }) }
        }

    private fun keys(values: List<FocusKey>) =
        array(values) { k ->
            addProperty("start", k.start)
            addProperty("target", k.target)
            addProperty("anchor", k.anchor)
            add("offset", vector(k.offset))
            addProperty("transition", k.transition)
            addProperty("easing", k.easing.name)
        }

    private fun stageJson(stage: Stage) =
        JsonObject().apply {
            add("focus", keys(stage.focus))
            add(
                "actors",
                array(stage.actors) { a ->
                    addProperty("id", a.id)
                    addProperty("source", a.source.name)
                    addProperty("reference", a.reference)
                    add(
                        "points",
                        array(a.points) { p ->
                            add("position", vector(p.position))
                            addProperty("yaw", p.yaw)
                            addProperty("hold", p.hold)
                            addProperty("speed", p.speed)
                            addProperty("motion", p.motion.name)
                            addProperty("cut", p.cut)
                            p.custom?.let { addProperty("custom", it) }
                        },
                    )
                    add(
                        "clips",
                        array(a.clips) { c ->
                            addProperty("start", c.start)
                            addProperty("duration", c.duration)
                            addProperty("clip", c.clip)
                            addProperty("loop", c.loop)
                            addProperty("speed", c.speed)
                            addProperty("blend", c.blend)
                        },
                    )
                    add("gaze", keys(a.gaze))
                },
            )
        }

    private fun JsonObject.keys(key: String, field: String) =
        items(key).mapIndexed { i, it ->
            FocusKey(
                it.time("start", "$field.$key[$i]", max = 86400.0),
                it.string("target"),
                it.string("anchor"),
                it["offset"].vector(),
                it.time("transition", "$field.$key[$i]", max = 600.0),
                Easing.valueOf(it.string("easing")),
            )
        }

    private fun JsonObject.stage(): Stage {
        val value = get("stage")?.asJsonObject ?: return Stage()
        return Stage(
                value.items("actors").mapIndexed { i, a ->
                    val field = "$.stage.actors[$i]"
                    Actor(
                        a.string("id"),
                        a.string("reference"),
                        a.items("points").mapIndexed { j, p ->
                            Waypoint(
                                p["position"].vector(),
                                p["yaw"].number(),
                                p.time("hold", "$field.points[$j]", max = 600.0),
                                p["speed"].number(),
                                Motion.valueOf(p.string("motion")),
                                p.cut(),
                                if (p.has("custom")) p.string("custom") else null,
                            )
                        },
                        ActorSource.valueOf(a.string("source")),
                        a.items("clips").mapIndexed { j, c ->
                            val clipField = "$field.clips[$j]"
                            require(c["loop"].asJsonPrimitive.isBoolean)
                            ClipWindow(
                                c.time("start", clipField, max = 86400.0),
                                c.time("duration", clipField, 0.001, 86400.0),
                                c.string("clip"),
                                c["loop"].asBoolean,
                                c["speed"].number(),
                                c["blend"].number(),
                            )
                        },
                        a.keys("gaze", field),
                    )
                },
                value.keys("focus", "$.stage"),
            )
            .also { require(!it.empty) }
    }
}
