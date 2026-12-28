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

val cinematicPack by
    tasks.registering(Zip::class) {
        archiveFileName.set("cinematic-pack-26.4.1.zip")
        destinationDirectory.set(layout.buildDirectory.dir("packs"))
        from(rootProject.file("examples/cinematic-pack"))
        from(rootProject.file("LICENSE"))
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

tasks.assemble { dependsOn(cinematicPack) }
