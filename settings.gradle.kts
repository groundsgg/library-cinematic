rootProject.name = "library-cinematic"

include("cinematic-core")

include("cinematic-minestom", "examples:minestom")

include("cinematic-scene", "cinematic-dialogue", "cinematic-story", "cinematic-editor")

include("cinematic-npc")

// Only the optional integration example consumes the Grounds NPC SDK.
if (providers.gradleProperty("withNpc").isPresent) include("examples:grounds-npc")

include("cinematic-paper")
