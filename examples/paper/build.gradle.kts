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
    implementation("gg.grounds:cinematic-paper:${versionToCheck.get()}")
    implementation("gg.grounds:cinematic-npc:${versionToCheck.get()}")
    compileOnly("io.papermc.paper:paper-api:26.3.build.214-stable")
}

application { mainClass.set("PaperConsumer") }

repositories {
    maven("https://repo.papermc.io/repository/maven-public/") {
        content {
            includeGroup("io.papermc.paper")
            includeGroup("com.mojang")
            includeGroup("net.md-5")
        }
    }
}
