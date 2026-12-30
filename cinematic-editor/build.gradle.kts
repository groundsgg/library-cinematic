plugins { kotlin("jvm") }

kotlin {
    explicitApi()
    jvmToolchain(25)
}

dependencies {
    api(project(":cinematic-story"))

    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}

tasks.test {
    useJUnitPlatform()
}
