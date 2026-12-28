plugins {
    kotlin("jvm")
    `java-library`
    `maven-publish`
    `java-test-fixtures`
}

group = "gg.grounds"

version = "0.1.0-SNAPSHOT"

repositories { mavenCentral() }

kotlin {
    explicitApi()
    jvmToolchain(25)
    compilerOptions { javaParameters.set(true) }
}

java { withSourcesJar() }

dependencies {
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test { useJUnitPlatform() }

tasks.withType<Jar>().configureEach {
    from(rootProject.file("LICENSE")) { into("META-INF") }
}

publishing {
    publications {
        create<MavenPublication>("library") {
            from(components["java"])
            pom {
                name.set("Grounds Cinematic Core")
                description.set("Platform-independent camera paths and timing for the JVM")
                licenses {
                    license {
                        name.set("MIT License")
                        url.set("https://opensource.org/license/mit")
                    }
                }
            }
        }
    }
    repositories {
        maven {
            name = "demo"
            url = rootProject.layout.buildDirectory.dir("demo-repo").get().asFile.toURI()
        }
    }
}
