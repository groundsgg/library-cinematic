import gg.grounds.cinematic.actor.ActorSource
import gg.grounds.cinematic.asset.SceneDocument
import gg.grounds.cinematic.asset.SceneValidator
import gg.grounds.cinematic.dialogue.LineText
import gg.grounds.cinematic.story.DecisionEnd
import gg.grounds.cinematic.story.DecisionRound
import gg.grounds.cinematic.template.SceneActor
import gg.grounds.cinematic.template.TemplateBindings
import java.nio.file.Files
import java.nio.file.Path

fun main() {
    check(ClassLoader.getSystemResource("net/minestom/server/MinecraftServer.class") == null)
    val source = Files.readString(Path.of("../cinematics/scenes/market.json"))
    var checked = false
    val validator =
        SceneValidator({ scene ->
            checked = scene.chapters.getValue(scene.id).visuals.layers.isNotEmpty()
            null
        })
    val document = checkNotNull(validator.validate("market", source).document)
    check(checked)
    val pivot = checkNotNull(document.template).origin
    val inputs =
        TemplateBindings()
            .actor("host", SceneActor(ActorSource.MODEL, "guard"))
            .text("question", LineText("where", "Which way?"))
            .position("door", pivot)
    val story = SceneDocument.fromJson(document.toJson()).instantiate(pivot, 90.0, inputs)
    val market = story.chapters.getValue(document.id)
    check(market.audio.any { it.actor == "guard" })
    check(market.dialogue.last().text.fallback == "Which way?")
    check(market.plan.sample(0.0) != document.plan.sample(0.0))
    val scene = story.graph.scenes.getValue(document.id)
    val destinations = mutableListOf<String>()
    val decision =
        DecisionRound(scene.rule, setOf("viewer"), scene.branches.keys, 10) { end, answer ->
            check(end == DecisionEnd.SELECTED)
            destinations += scene.branches.getValue(checkNotNull(answer)).target
        }
    check(decision.vote("viewer", "square", 1))
    decision.cancel()
    check(destinations == listOf("square"))
}
