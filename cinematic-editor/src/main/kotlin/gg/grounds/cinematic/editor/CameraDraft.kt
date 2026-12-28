package gg.grounds.cinematic.editor

import com.google.gson.*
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
    init {
        require(outgoing.speed in 0.1..100.0 && outgoing.seconds == null) {
            "Choose a speed from 0.1 to 100."
        }
        require(point.holdSeconds <= 600) { "Choose a hold from 0 to 600 seconds." }
        for (v in listOf(point.position, point.lookAt)) require(
            listOf(v.x, v.y, v.z).all { kotlin.math.abs(it) <= 30_000_000 }
        ) {
            "Point outside world bounds."
        }
    }
}

public class CameraDraft(nodes: List<CameraNode> = emptyList()) {
    public val nodes: List<CameraNode> = java.util.Collections.unmodifiableList(nodes.toList())
    public val flight: Flight?

    init {
        require(nodes.size <= 128) { "Use at most 128 points." }
        require(nodes.zipWithNext().none { (a, b) -> a.point.position == b.point.position }) {
            "Move before adding another point."
        }
        flight =
            if (nodes.size < 2) null
            else Flight(nodes.map { it.point }, nodes.dropLast(1).map { it.outgoing })
    }

    public fun toJson(): String {
        fun vector(v: Vec3) =
            JsonArray().apply {
                add(v.x)
                add(v.y)
                add(v.z)
            }
        val data = JsonObject()
        data.addProperty("version", if (nodes.any { it.cue != Cue() || it.outgoing.cut }) 2 else 1)
        data.add(
            "points",
            JsonArray().apply {
                for (node in nodes) add(
                    JsonObject().apply {
                        add("position", vector(node.point.position))
                        add("lookAt", vector(node.point.lookAt))
                        addProperty("holdSeconds", node.point.holdSeconds)
                        addProperty("speed", node.outgoing.speed)
                        addProperty("easing", node.outgoing.easing.name)
                        if (node.cue != Cue() || node.outgoing.cut)
                            add(
                                "timeline",
                                JsonObject().apply {
                                    addProperty("caption", node.cue.caption)
                                    addProperty("sound", node.cue.sound.name)
                                    addProperty("grade", node.cue.grade.name)
                                    addProperty("transition", node.cue.transition.name)
                                    addProperty("cut", node.outgoing.cut)
                                },
                            )
                    }
                )
            },
        )
        return GsonBuilder().setPrettyPrinting().create().toJson(data)
    }

    public companion object {
        @JvmStatic
        public fun fromJson(json: String): CameraDraft {
            fun number(v: JsonElement?): Double {
                require(v is JsonPrimitive && v.isNumber)
                return v.asDouble
            }
            fun vector(v: JsonElement?): Vec3 {
                require(v is JsonArray && v.size() == 3)
                return Vec3(number(v[0]), number(v[1]), number(v[2]))
            }
            try {
                val data =
                    GsonBuilder()
                        .setStrictness(Strictness.STRICT)
                        .create()
                        .fromJson(json, JsonObject::class.java)
                require(data != null)
                val version = number(data["version"])
                require(version == 1.0 || version == 2.0)
                val points = data["points"]
                require(points is JsonArray && points.size() <= 128)
                require((version == 2.0) == points.any { it is JsonObject && it.has("timeline") })
                return CameraDraft(
                    points.map { p ->
                        require(p is JsonObject)
                        val easing = p["easing"]
                        require(easing is JsonPrimitive && easing.isString)
                        val event = p["timeline"]?.asJsonObject
                        fun string(key: String): String {
                            val value = requireNotNull(event)[key]
                            require(value is JsonPrimitive && value.isString)
                            return value.asString
                        }
                        val cut =
                            if (event == null) false
                            else {
                                val value = event["cut"]
                                require(value is JsonPrimitive && value.isBoolean)
                                value.asBoolean
                            }
                        CameraNode(
                            Point(
                                vector(p["position"]),
                                vector(p["lookAt"]),
                                number(p["holdSeconds"]),
                            ),
                            Leg(
                                number(p["speed"]),
                                easing = Easing.valueOf(easing.asString),
                                cut = cut,
                            ),
                            if (event == null) Cue()
                            else
                                Cue(
                                    string("caption"),
                                    CueSound.valueOf(string("sound")),
                                    Grade.valueOf(string("grade")),
                                    Transition.valueOf(string("transition")),
                                ),
                        )
                    }
                )
            } catch (e: RuntimeException) {
                throw IllegalArgumentException(
                    "Invalid camera file. Check the version and points.",
                    e,
                )
            }
        }
    }
}

class DraftFiles(private val directory: Path) {
    private fun file(name: String): Path {
        require(name.matches(Regex("[a-z0-9_-]{1,48}"))) {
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
