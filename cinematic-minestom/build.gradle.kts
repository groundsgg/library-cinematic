plugins {
    kotlin("jvm")
    `java-library`
}

repositories { mavenCentral() }

kotlin {
    jvmToolchain(25)
    explicitApi()
}

dependencies {
    api(project(":cinematic-core"))
    implementation("com.google.code.gson:gson:2.15.0")
    compileOnly("net.minestom:minestom:2026.12.17a-26.4.1")
    testImplementation("net.minestom:minestom:2026.12.17a-26.4.1")
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}

tasks.test { useJUnitPlatform() }

group = "gg.grounds"

version = "0.1.0-SNAPSHOT"

java { withSourcesJar() }

tasks.withType<Jar>().configureEach {
    from(rootProject.file("LICENSE")) { into("META-INF") }
}
