plugins {
    kotlin("jvm")
    `java-library`
}

group = "gg.grounds"

version = "0.1.0-SNAPSHOT"

repositories { mavenCentral() }

kotlin { jvmToolchain(25) }

dependencies {
    api(project(":cinematic-core"))
    implementation("com.google.code.gson:gson:2.15.0")
}

java { withSourcesJar() }

tasks.withType<Jar>().configureEach {
    from(rootProject.file("LICENSE")) { into("META-INF") }
}
