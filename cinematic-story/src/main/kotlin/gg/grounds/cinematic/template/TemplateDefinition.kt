package gg.grounds.cinematic.template

import gg.grounds.cinematic.actor.coordinate
import gg.grounds.cinematic.core.Vec3
import gg.grounds.cinematic.dialogue.LineText
import gg.grounds.cinematic.validation.assetId

/** What a document slot replaces in every matching chapter. */
public enum class SlotKind {
    /** Actor reference, retaining the stage's source policy. */
    ACTOR,
    /** Localized line keyed by the original text ID. */
    TEXT,
    /** Fixed audio position keyed by the logical sound ID. */
    POSITION,
}

/**
 * One required input with a stable target in the authored scene.
 *
 * @property name Required binding key.
 * @property kind Type of replacement.
 * @property target Authored role, line or sound identifier.
 */
public data class TemplateSlot(val name: String, val kind: SlotKind, val target: String) {
    init {
        require(assetId.matches(name) && target.isNotBlank())
    }
}

/**
 * Serializable declarations only.
 *
 * @property origin Authored pivot mapped to the destination.
 */
public class TemplateDefinition(public val origin: Vec3, slots: List<TemplateSlot>) {
    /** Ordered declarations. Names and replacement targets are unique. */
    public val slots: List<TemplateSlot> = java.util.List.copyOf(slots)

    init {
        require(coordinate(origin))
        require(slots.distinctBy { it.name }.size == slots.size)
        require(slots.distinctBy { it.kind to it.target }.size == slots.size)
    }
}

/** Fluent input builder for Java and Kotlin. Create a separate builder per instance. */
public class TemplateBindings {
    internal val values = mutableMapOf<String, Any>()

    /** Bind a host reference with explicit ownership. */
    public fun actor(name: String, value: SceneActor): TemplateBindings = apply {
        values[name] = value
    }

    /** Replace a line without changing the branch IDs. */
    public fun text(name: String, value: LineText): TemplateBindings = apply {
        values[name] = value
    }

    /** Set a fixed audio source before placement. */
    public fun position(name: String, value: Vec3): TemplateBindings = apply {
        values[name] = value
    }
}
