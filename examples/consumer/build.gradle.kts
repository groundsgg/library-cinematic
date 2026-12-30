plugins { application }

java { toolchain.languageVersion.set(JavaLanguageVersion.of(25)) }

val versionToCheck =
    providers
        .gradleProperty("cinematicVersion")
        .orElse(
            providers.fileContents(layout.projectDirectory.file("../../version.txt")).asText.map {
                it.trim()
            }
        )

apply(from = "../repositories.gradle.kts")

dependencies {
    implementation("gg.grounds:cinematic-minestom:${versionToCheck.get()}")
    implementation("net.minestom:minestom:2026.12.17a-26.4.1")
}

application { mainClass.set("Consumer") }
