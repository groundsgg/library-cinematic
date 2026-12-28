plugins { application }

java { toolchain.languageVersion.set(JavaLanguageVersion.of(25)) }

val released = providers.gradleProperty("released").orNull == "true"
val versionToCheck =
    providers
        .gradleProperty("cinematicVersion")
        .orElse(
            providers.fileContents(layout.projectDirectory.file("../../version.txt")).asText.map {
                it.trim()
            }
        )

repositories {
    exclusiveContent {
        forRepository {
            maven {
                if (released) {
                    url = uri("https://maven.pkg.github.com/groundsgg/library-cinematic")
                    credentials {
                        username = System.getenv("GITHUB_ACTOR")
                        password = System.getenv("GITHUB_TOKEN")
                    }
                } else url = uri("../../build/demo-repo")
            }
        }
        filter { includeGroup("gg.grounds") }
    }
    mavenCentral()
}

dependencies {
    implementation("gg.grounds:cinematic-minestom:${versionToCheck.get()}")
    implementation("net.minestom:minestom:2026.12.17a-26.4.1")
}

application { mainClass.set("Consumer") }
