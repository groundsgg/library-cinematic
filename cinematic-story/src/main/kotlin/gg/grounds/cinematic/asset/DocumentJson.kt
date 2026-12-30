package gg.grounds.cinematic.asset

import com.google.gson.*
import gg.grounds.cinematic.dialogue.*
import gg.grounds.cinematic.scene.*
import gg.grounds.cinematic.story.*
import gg.grounds.cinematic.template.*
import gg.grounds.cinematic.validation.*

/** Version 1 document envelope. Runtime bindings and callbacks never enter this codec. */
internal object DocumentJson {
    private val json = GsonBuilder().setPrettyPrinting().create()
    private val chapterFields =
        setOf("shots", "stage", "dialogue", "automatic", "decision", "audio", "visuals")

    @JvmSynthetic
    fun write(document: SceneDocument): String =
        json.toJson(
            JsonObject().apply {
                addProperty("type", "scene")
                addProperty("version", 1)
                addProperty("id", document.id)
                document.template?.let { def ->
                    add(
                        "template",
                        JsonObject().apply {
                            add("origin", MediaJson.point(def.origin))
                            add(
                                "slots",
                                JsonArray().apply {
                                    def.slots.forEach { slot ->
                                        add(
                                            JsonObject().apply {
                                                addProperty("name", slot.name)
                                                addProperty("kind", slot.kind.name)
                                                addProperty("target", slot.target)
                                            }
                                        )
                                    }
                                },
                            )
                        },
                    )
                }
                add("paths", SceneCodec.writePaths(document.paths))
                chapter(document.chapters.getValue(document.id)).entrySet().forEach { (key, value)
                    ->
                    add(key, value)
                }
                if (document.graph.maxTransitions != 64)
                    addProperty("maxTransitions", document.graph.maxTransitions)
                if (document.chapters.size > 1)
                    add(
                        "chapters",
                        JsonObject().apply {
                            for ((id, part) in document.chapters) if (id != document.id)
                                add(id, chapter(part))
                        },
                    )
            }
        )

    private fun text(value: LineText) =
        JsonObject().apply {
            addProperty("id", value.id)
            addProperty("fallback", value.fallback)
        }

    private fun link(value: StoryLink) =
        JsonObject().apply {
            addProperty("target", value.target)
            addProperty("mode", value.mode.name)
            addProperty("duration", value.duration)
            addProperty("keepEnvironment", value.keepEnvironment)
            addProperty("keepAudio", value.keepAudio)
            add("keepActors", JsonArray().apply { value.keepActors.sorted().forEach { add(it) } })
        }

    private fun chapter(part: StoryChapter) =
        SceneCodec.writeSequence(part.sequence).apply {
            MediaJson.write(this, part)
            if (part.dialogue.isNotEmpty())
                add(
                    "dialogue",
                    JsonArray().apply {
                        for (line in part.dialogue) add(
                            JsonObject().apply {
                                addProperty("seconds", line.seconds)
                                addProperty("duration", line.duration)
                                addProperty("mode", line.mode.name)
                                line.text?.let { add("text", text(it)) }
                                line.reference?.let { ref ->
                                    addProperty("dialogueId", ref.id)
                                    if (ref.outcomes.isNotEmpty())
                                        add(
                                            "outcomes",
                                            JsonArray().apply { ref.outcomes.forEach { add(it) } },
                                        )
                                }
                                line.speaker?.let { addProperty("speaker", it) }
                                if (line.choices.isNotEmpty())
                                    add(
                                        "choices",
                                        JsonArray().apply {
                                            line.choices.forEach { add(text(it)) }
                                        },
                                    )
                            }
                        )
                    },
                )
            part.automatic?.let { add("automatic", link(it)) }
            if (part.branches.isNotEmpty())
                add(
                    "decision",
                    JsonObject().apply {
                        addProperty("rule", part.rule.name)
                        add(
                            "branches",
                            JsonObject().apply {
                                part.branches.forEach { (id, edge) -> add(id, link(edge)) }
                            },
                        )
                        if (part.fallbacks.isNotEmpty())
                            add(
                                "fallbacks",
                                JsonObject().apply {
                                    part.fallbacks.forEach { (reason, edge) ->
                                        add(reason.name, link(edge))
                                    }
                                },
                            )
                    },
                )
        }

    fun JsonObject.fields(allowed: Set<String>, path: String) {
        keySet()
            .firstOrNull { it !in allowed }
            ?.let { failScene(SceneError.MALFORMED, "$path.$it") }
    }

    fun JsonElement.string(): String {
        require(asJsonPrimitive.isString)
        return asString
    }

    fun JsonObject.number(key: String): Double {
        require(get(key).asJsonPrimitive.isNumber)
        return get(key).asDouble
    }

    private fun JsonObject.readText(path: String): LineText =
        sceneField(path) {
            fields(setOf("id", "fallback"), path)
            LineText(get("id").string(), get("fallback").string())
        }

    private fun JsonObject.readLine(path: String): DialogueLine =
        sceneField(path) {
            fields(
                setOf(
                    "seconds",
                    "duration",
                    "mode",
                    "speaker",
                    "text",
                    "choices",
                    "dialogueId",
                    "outcomes",
                ),
                path,
            )
            val start = number("seconds")
            val duration = number("duration")
            if (start < 0) failScene(SceneError.INVALID_TIME, "$path.seconds")
            if (duration !in 0.05..600.0) failScene(SceneError.INVALID_TIME, "$path.duration")
            val mode = DialogueMode.valueOf(get("mode").string())
            if (has("dialogueId")) {
                for (field in listOf("text", "choices")) if (has(field))
                    failScene(SceneError.MALFORMED, "$path.$field")
                val id = sceneField("$path.dialogueId") { get("dialogueId").string() }
                if (!dialogueId.matches(id)) failScene(SceneError.INVALID_ID, "$path.dialogueId")
                val exits = linkedSetOf<String>()
                sceneField("$path.outcomes") {
                    get("outcomes")?.asJsonArray?.forEachIndexed { index, item ->
                        val field = "$path.outcomes[$index]"
                        val exit = sceneField(field) { item.string() }
                        if (!assetId.matches(exit)) failScene(SceneError.INVALID_ID, field)
                        if (!exits.add(exit)) failScene(SceneError.DUPLICATE_ID, field)
                    }
                    require(
                        if (mode == DialogueMode.INTERACTIVE) exits.size in 1..16
                        else !has("outcomes")
                    )
                }
                return@sceneField DialogueLine(
                    start,
                    null,
                    mode,
                    duration,
                    get("speaker")?.string(),
                    reference = DialogueReference(id, exits.toList()),
                )
            }
            if (has("outcomes")) failScene(SceneError.MALFORMED, "$path.outcomes")
            val seen = mutableSetOf<String>()
            val choices =
                get("choices")
                    ?.asJsonArray
                    ?.mapIndexed { i, item ->
                        val field = "$path.choices[$i]"
                        val choice = item.asJsonObject.readText(field)
                        if (!assetId.matches(choice.id))
                            failScene(SceneError.INVALID_ID, "$field.id")
                        if (!seen.add(choice.id)) failScene(SceneError.DUPLICATE_ID, "$field.id")
                        choice
                    }
                    .orEmpty()
            DialogueLine(
                start,
                getAsJsonObject("text").readText("$path.text"),
                mode,
                duration,
                get("speaker")?.string(),
                choices,
            )
        }

    private fun JsonElement.readLink(path: String): StoryLink =
        sceneField(path) {
            val link = asJsonObject
            link.fields(
                setOf("target", "mode", "duration", "keepActors", "keepEnvironment", "keepAudio"),
                path,
            )
            val target = link["target"].string()
            if (!assetId.matches(target)) failScene(SceneError.INVALID_ID, "$path.target")
            val mode = link["mode"]?.let { JoinMode.valueOf(it.string()) } ?: JoinMode.CUT
            val roles = link["keepActors"]?.asJsonArray?.map { it.string() }.orEmpty()
            if (roles.distinct().size != roles.size)
                failScene(SceneError.DUPLICATE_ID, "$path.keepActors")
            val duration =
                if (link.has("duration")) link.number("duration")
                else if (mode == JoinMode.CUT) 0.0 else 1.0
            if (if (mode == JoinMode.CUT) duration != 0.0 else duration <= 0)
                failScene(SceneError.INVALID_TIME, "$path.duration")
            fun flag(key: String) =
                link[key]?.let {
                    require(it.asJsonPrimitive.isBoolean)
                    it.asBoolean
                } ?: false
            StoryLink(
                target,
                mode,
                duration,
                roles.toSet(),
                flag("keepEnvironment"),
                flag("keepAudio"),
            )
        }

    private fun JsonObject.readChapter(): StoryChapter {
        val sequence = SceneCodec.readChapter(this)
        val audio = MediaJson.audio(this)
        val visuals = MediaJson.visuals(this)
        val lines =
            sceneField("$.dialogue") {
                get("dialogue")
                    ?.asJsonArray
                    ?.mapIndexed { i, item -> item.asJsonObject.readLine("$.dialogue[$i]") }
                    .orEmpty()
            }
        val automatic = get("automatic")?.readLink("$.automatic")
        if (!has("decision"))
            return StoryChapter(sequence, lines, automatic, audio = audio, visuals = visuals)
        return sceneField("$.decision") {
            val decision = getAsJsonObject("decision")
            decision.fields(setOf("rule", "branches", "fallbacks"), "$.decision")
            val rule = DecisionRule.valueOf(decision["rule"].string())
            val branches =
                decision.getAsJsonObject("branches").entrySet().associate { (id, value) ->
                    if (!assetId.matches(id))
                        failScene(SceneError.INVALID_ID, "$.decision.branches.$id")
                    id to value.readLink("$.decision.branches.$id")
                }
            require(branches.isNotEmpty())
            val fallbacks =
                decision.getAsJsonObject("fallbacks")?.entrySet().orEmpty().associate {
                    (reason, value) ->
                    val path = "$.decision.fallbacks.$reason"
                    val end = sceneField(path) { DecisionEnd.valueOf(reason) }
                    if (end == DecisionEnd.SELECTED || end == DecisionEnd.CANCELLED)
                        failScene(SceneError.MALFORMED, path)
                    end to value.readLink(path)
                }
            StoryChapter(sequence, lines, automatic, branches, rule, fallbacks, audio, visuals)
        }
    }

    @JvmSynthetic
    fun read(source: String): SceneDocument =
        sceneField("$") {
            val root = sceneJson(source)
            sceneField("$.type") { require(root["type"].string() == "scene") }
            val version = sceneField("$.version") { root.number("version") }
            if (version != 1.0)
                failScene(
                    SceneError.UNSUPPORTED_VERSION,
                    "$.version",
                    "Unsupported scene version: $version",
                )
            root.fields(
                chapterFields +
                    setOf(
                        "id",
                        "paths",
                        "type",
                        "version",
                        "chapters",
                        "maxTransitions",
                        "template",
                    ),
                "$",
            )
            val id = sceneField("$.id") { root["id"].string() }
            if (!assetId.matches(id)) failScene(SceneError.INVALID_ID, "$.id")
            val paths = SceneCodec.readPaths(root)
            val entry = root.readChapter()
            val limit =
                sceneField("$.maxTransitions") {
                    val value =
                        if (root.has("maxTransitions")) root.number("maxTransitions") else 64.0
                    require(value == value.toInt().toDouble())
                    value.toInt()
                }
            val chapters =
                sceneField("$.chapters") {
                    root.getAsJsonObject("chapters")?.entrySet().orEmpty().associate { (name, value)
                        ->
                        if (name == id) failScene(SceneError.DUPLICATE_ID, "$.chapters.$name")
                        name to
                            atChapter(name, id) {
                                value.asJsonObject.fields(chapterFields, "$")
                                value.asJsonObject.readChapter()
                            }
                    }
                }
            val template =
                root["template"]?.let { value ->
                    sceneField("$.template") {
                        val obj = value.asJsonObject
                        obj.fields(setOf("origin", "slots"), "$.template")
                        TemplateDefinition(
                            MediaJson.position(obj["origin"]),
                            obj.getAsJsonArray("slots").mapIndexed { i, item ->
                                val path = "$.template.slots[$i]"
                                sceneField(path) {
                                    with(item.asJsonObject) {
                                        fields(setOf("name", "target", "kind"), path)
                                        TemplateSlot(
                                            get("name").string(),
                                            SlotKind.valueOf(get("kind").string()),
                                            get("target").string(),
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            SceneDocument(id, paths, entry, chapters, limit, template)
        }
}
