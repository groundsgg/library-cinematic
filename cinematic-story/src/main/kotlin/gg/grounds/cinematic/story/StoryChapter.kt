package gg.grounds.cinematic.story

import gg.grounds.cinematic.audio.AudioClip
import gg.grounds.cinematic.dialogue.DialogueLine
import gg.grounds.cinematic.scene.Cinematic
import gg.grounds.cinematic.visual.VisualPreset
import java.util.Collections

/**
 * Authored camera and dialogue on one scene clock. Each chapter can end automatically or with one
 * final question. A host supplies participants, translations and input handling at playback.
 *
 * @property sequence Shot and stage definitions using paths from the containing asset.
 * @property automatic Optional continuation on natural completion.
 * @property rule Host voting policy for the question.
 */
public class StoryChapter
@JvmOverloads
constructor(
    public val sequence: Cinematic,
    dialogue: List<DialogueLine> = emptyList(),
    public val automatic: StoryLink? = null,
    branches: Map<String, StoryLink> = emptyMap(),
    public val rule: DecisionRule = DecisionRule.INDIVIDUAL,
    fallbacks: Map<DecisionEnd, StoryLink> = emptyMap(),
    audio: List<AudioClip> = emptyList(),
    /** Viewer-independent visual layers. */
    public val visuals: VisualPreset = VisualPreset(),
) {
    /** Spatial or listener-relative intervals on this chapter clock. */
    public val audio: List<AudioClip> = java.util.List.copyOf(audio)
    /** Ordered viewer-independent line definitions. */
    public val dialogue: List<DialogueLine> = java.util.List.copyOf(dialogue)
    /** One outgoing edge per answer ID. */
    public val branches: Map<String, StoryLink> =
        Collections.unmodifiableMap(branches.toSortedMap())
    /** Optional destinations for timeout, loss of a participant or an inconclusive vote. */
    public val fallbacks: Map<DecisionEnd, StoryLink> =
        Collections.unmodifiableMap(fallbacks.toSortedMap())
}
