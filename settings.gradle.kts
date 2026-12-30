rootProject.name = "library-cinematic"

include("cinematic-core")

include("cinematic-minestom", "examples:minestom")

include("cinematic-scene", "cinematic-dialogue", "cinematic-story", "cinematic-editor")

// Building the standalone modules must never require a GitHub Packages login.
if (providers.gradleProperty("withNpc").isPresent) include("cinematic-npc")
