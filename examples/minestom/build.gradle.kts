plugins {
    kotlin("jvm")
    application
}

repositories { mavenCentral() }

kotlin { jvmToolchain(25) }

dependencies {
    implementation(project(":cinematic-minestom"))
    implementation(project(":cinematic-npc"))
    implementation(testFixtures(project(":cinematic-core")))
    implementation("net.minestom:minestom:2026.12.17a-26.4.1")
    runtimeOnly("org.slf4j:slf4j-simple:2.0.17")
}

application { mainClass.set("DemoKt") }

val generatedEffects = layout.buildDirectory.dir("generated/levels")
val generateEffects by tasks.registering {
    val template = rootProject.layout.projectDirectory.file("examples/effect-template.json")
    val clock =
        rootProject.layout.projectDirectory.file(
            "examples/cinematic-pack/assets/cinematic/post_effect/showcase.json"
        )
    inputs.file(clock)
    inputs.file(template)
    outputs.dir(generatedEffects)
    doLast {
        val folder = generatedEffects.get().dir("assets/cinematic/post_effect").asFile
        folder.mkdirs()
        for (name in listOf("fade_in", "fade_out", "bars_in", "bars_out")) {
            for (duration in listOf(250, 650, 1000, 1500, 2000, 3000)) for (strength in
                listOf(25, 50, 75, 100)) {
                val peak = strength / 100.0
                val limits = if (name == "fade_in" || name == "bars_out") "$peak, 0" else "0, $peak"
                val bars = if (name.startsWith("bars")) 1 else 0
                val pass =
                    """
                "fragment_shader": "cinematic:post/transition",
                "uniforms": { "Transition": [
                    { "name": "Limits", "type": "vec2", "value": [$limits] },
                    { "name": "Bars", "type": "float", "value": $bars },
                    { "name": "Duration", "type": "float", "value": ${duration / 1000.0} }
                ] }
            """
                        .trimIndent()
                val source =
                    clock.asFile
                        .readText()
                        .replace(
                            "\"fragment_shader\": \"cinematic:post/showcase\"",
                            pass,
                        )
                val id =
                    if (duration == 650 && strength == 100) name
                    else "${name}_${duration}_${strength}"
                folder.resolve("$id.json").writeText(source)
            }
        }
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

tasks.named<JavaExec>("run") {
    systemProperty("cinematic.assets", rootProject.file("examples/cinematics").absolutePath)
}

distributions.main {
    contents {
        from(rootProject.file("examples/cinematics")) { into("cinematics") }
        from(cinematicPack)
        from(rootProject.file("LICENSE"))
        from(rootProject.file("NOTICE"))
    }
}
