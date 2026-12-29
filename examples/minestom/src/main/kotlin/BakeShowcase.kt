import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.minestom.media.TimelineShader
import java.io.File

private fun showcase(): EffectTimeline =
    EffectTimeline(
        EffectTrack(
            Effect.FADE,
            listOf(
                EffectKey(0.0, 1.0),
                EffectKey(3.0, 0.0),
                EffectKey(21.0, 0.0),
                EffectKey(23.5, 1.0),
            ),
        ),
        EffectTrack(
            Effect.LETTERBOX,
            listOf(
                EffectKey(0.0, 0.0),
                EffectKey(3.0, 1.0),
                EffectKey(21.0, 1.0),
                EffectKey(23.5, 0.0),
            ),
        ),
        EffectTrack(
            Effect.VIGNETTE,
            listOf(EffectKey(3.0, 0.0), EffectKey(8.0, 1.0), EffectKey(12.0, 0.0)),
        ),
        EffectTrack(
            Effect.BLOOM,
            listOf(EffectKey(12.0, 0.0), EffectKey(16.0, 1.0), EffectKey(21.0, 0.0)),
        ),
    )

fun main(args: Array<String>) {
    val output = File(args.single())
    output.parentFile.mkdirs()
    output.writeText(TimelineShader.generate(showcase()))
}
