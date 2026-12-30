plugins {
    kotlin("jvm") version "2.4.0"
    application
}

kotlin { jvmToolchain(25) }

apply(from = "../repositories.gradle.kts")

val cinematicVersion =
    providers
        .gradleProperty("cinematicVersion")
        .orElse(
            providers.fileContents(layout.projectDirectory.file("../../version.txt")).asText.map {
                it.trim()
            }
        )

dependencies { implementation("gg.grounds:cinematic-editor:${cinematicVersion.get()}") }

application { mainClass.set("MarketKt") }
