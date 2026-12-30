package gg.grounds.cinematic.story

import gg.grounds.cinematic.actor.ActorProvider
import gg.grounds.cinematic.actor.AnchorLookup
import gg.grounds.cinematic.audio.*
import gg.grounds.cinematic.dialogue.*
import gg.grounds.cinematic.scene.CompiledCinematic
import gg.grounds.cinematic.visual.VisualRegistry
import java.util.Locale
import java.util.function.Consumer
import java.util.function.Supplier

/**
 * Viewer-local services for one playback. The host owns the providers. Each new chapter visit
 * creates fresh tracks whose leases belong to playback, including on cancellation and failure.
 *
 * @property actors Prepare private or authorized shared characters.
 * @property visuals Available effects for this viewer and pack state.
 * @property external Suppress screen and pack overlays for an external observer.
 * @property player Optional lookup for live player anchors.
 */
public class StoryProviders
@JvmOverloads
constructor(
    public val actors: ActorProvider,
    private val dialogue: DialoguePort,
    private val lines: LineCatalog,
    private val locale: Supplier<Locale>,
    private val renderer: AudioRenderer,
    private val sounds: AudioResolver,
    public val visuals: VisualRegistry,
    public val player: AnchorLookup? = null,
    public val external: Boolean = false,
) {
    /** Open a fresh dialogue clock. The host presents each prompt through its dialogue port. */
    public fun dialogue(
        plan: CompiledCinematic,
        lines: List<DialogueLine>,
        outcome: Consumer<DialogueResult>,
    ): DialogueTrack = DialogueTrack(plan, lines, locale, this.lines, dialogue, outcome)

    /**
     * Resolve the current locale on chapter entry. Closing the track stops its remaining voices.
     */
    public fun audio(plan: CompiledCinematic, clips: List<AudioClip>): AudioTrack =
        AudioTrack(plan, clips, locale.get(), sounds, renderer)
}
