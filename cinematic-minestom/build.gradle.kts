plugins { kotlin("jvm") }

kotlin {
    jvmToolchain(25)
    explicitApi()
}

dependencies {
    api(project(":cinematic-editor"))
    compileOnly("net.minestom:minestom:2026.12.17a-26.4.1")
    testImplementation("net.minestom:minestom:2026.12.17a-26.4.1")
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}

tasks.test {
    useJUnitPlatform()
}

tasks.processTestResources {
    from(rootProject.file("examples/cinematics")) { include("scenes/market.json") }
}
