package gg.grounds.cinematic.dialogue

import gg.grounds.cinematic.validation.assetId

/**
 * A host-owned conversation identified by an opaque catalogue key. The key is never a path.
 * Outcomes are the public exits of the conversation, independent of its internal choices. Use no
 * outcomes for timed lines and at least one for an interactive handoff.
 */
public class DialogueReference
@JvmOverloads
constructor(
    /** Stable identifier in the host's approved dialogue catalogue. */
    public val id: String,
    outcomes: List<String> = emptyList(),
) {
    /** Ordered, unique exit IDs. Each interactive exit must have a scene branch. */
    public val outcomes: List<String> = java.util.List.copyOf(outcomes)

    init {
        require(dialogueId.matches(id)) { "Invalid dialogue ID" }
        require(
            outcomes.size <= 16 &&
                outcomes.all(assetId::matches) &&
                outcomes.distinct().size == outcomes.size
        ) {
            "Invalid dialogue outcomes"
        }
    }
}

/** Permitted catalogue keys, including optional namespaces. */
@get:JvmSynthetic public val dialogueId: Regex = Regex("[a-z0-9][a-z0-9_.:-]{0,127}")
