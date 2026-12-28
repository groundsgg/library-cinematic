plugins {
    kotlin("jvm")
    application
}

repositories { mavenCentral() }

kotlin { jvmToolchain(25) }

dependencies {
    implementation(project(":cinematic-minestom"))
    implementation(testFixtures(project(":cinematic-core")))
    implementation("net.minestom:minestom:2026.12.17a-26.4.1")
    runtimeOnly("org.slf4j:slf4j-simple:2.0.17")
}

application { mainClass.set("DemoKt") }

val generatedEffects = layout.buildDirectory.dir("generated/levels")
val generateEffects by tasks.registering {
    val template = rootProject.layout.projectDirectory.file("examples/effect-template.json")
    inputs.file(template)
    outputs.dir(generatedEffects)
    doLast {
        val folder = generatedEffects.get().dir("assets/cinematic/post_effect").asFile
        folder.mkdirs()
        val source = template.asFile.readText()
        for (name in listOf("fade", "letterbox", "vignette", "bloom")) for (level in 1..20) {
            folder
                .resolve("${name}_$level.json")
                .writeText(
                    source
                        .replace("EFFECT_NAME", if (name == "vignette") "edge" else name)
                        .replace("\"LEVEL\"", (level / 20.0).toString())
                )
        }
    }
}

val bakeShowcase by
    tasks.registering(JavaExec::class) {
        val folder = layout.buildDirectory.dir("generated/showcase")
        outputs.dir(folder)
        classpath = sourceSets.main.get().runtimeClasspath
        mainClass.set("BakeShowcaseKt")
        javaLauncher.set(
            javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) }
        )
        args(
            folder.get().file("assets/cinematic/shaders/include/showcase.glsl").asFile.absolutePath
        )
    }

val cinematicPack by
    tasks.registering(Zip::class) {
        archiveFileName.set("cinematic-pack-26.4.1.zip")
        destinationDirectory.set(layout.buildDirectory.dir("packs"))
        from(rootProject.file("examples/cinematic-pack"))
        from(generateEffects)
        from(bakeShowcase)
        from(rootProject.file("LICENSE"))
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

tasks.assemble { dependsOn(cinematicPack) }
