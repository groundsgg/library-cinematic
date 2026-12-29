plugins { kotlin("jvm") }

kotlin {
    explicitApi()
    jvmToolchain(25)
}

dependencies {
    api(project(":cinematic-core"))
    implementation("com.google.code.gson:gson:2.15.0")

    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}

tasks.test { useJUnitPlatform() }

tasks.processTestResources {
    from(rootProject.file("examples/cinematics")) {
        include("paths/market.json", "sequences/market.json", "scenes/market.json")
    }
}
