plugins { application }

java { toolchain.languageVersion.set(JavaLanguageVersion.of(25)) }

repositories {
    exclusiveContent {
        forRepository { maven { url = uri("../../build/demo-repo") } }
        filter { includeGroup("gg.grounds") }
    }
    mavenCentral()
}

val cinematicVersion =
    providers
        .gradleProperty("cinematicVersion")
        .orElse(
            providers.fileContents(layout.projectDirectory.file("../../version.txt")).asText.map {
                it.trim()
            }
        )

dependencies { implementation("gg.grounds:cinematic-editor:${cinematicVersion.get()}") }

application { mainClass.set("CameraDemo") }
