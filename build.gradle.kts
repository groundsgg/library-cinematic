import org.jetbrains.dokka.gradle.DokkaExtension
import org.jetbrains.dokka.gradle.tasks.DokkaGeneratePublicationTask

plugins {
    base
    id("org.jetbrains.dokka") version "2.2.0" apply false
    id("org.jetbrains.dokka-javadoc") version "2.2.0" apply false
    kotlin("jvm") version "2.4.0" apply false
    id("com.diffplug.spotless") version "8.10.4"
}

repositories { mavenCentral() }

group = "gg.grounds"

version =
    providers
        .gradleProperty("versionOverride")
        .orElse(
            providers.fileContents(layout.projectDirectory.file("version.txt")).asText.map {
                it.trim()
            }
        )
        .get()

subprojects {
    if (!name.startsWith("cinematic-")) return@subprojects
    apply(plugin = "org.jetbrains.kotlin.jvm")
    apply(plugin = "java-library")
    apply(plugin = "maven-publish")
    apply(plugin = "org.jetbrains.dokka")
    apply(plugin = "org.jetbrains.dokka-javadoc")
    group = rootProject.group
    version = rootProject.version
    repositories { mavenCentral() }
    extensions.configure<JavaPluginExtension> {
        withSourcesJar()
        withJavadocJar()
    }
    extensions.configure<DokkaExtension> {
        dokkaPublications.configureEach {
            offlineMode.set(true)
            failOnWarning.set(true)
        }
        dokkaSourceSets.configureEach {
            reportUndocumented.set(true)
            enableJdkDocumentationLink.set(false)
            enableKotlinStdLibDocumentationLink.set(false)
        }
    }
    val html = tasks.named<DokkaGeneratePublicationTask>("dokkaGeneratePublicationHtml")
    tasks.named("check") { dependsOn(html) }
    tasks.named<Jar>("javadocJar") {
        from(
            tasks.named<DokkaGeneratePublicationTask>("dokkaGeneratePublicationJavadoc").flatMap {
                it.outputDirectory
            }
        )
    }
    tasks.withType<Jar>().configureEach {
        from(listOf(rootProject.file("LICENSE"), rootProject.file("NOTICE"))) { into("META-INF") }
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }
    extensions.configure<PublishingExtension> {
        publications.create<MavenPublication>("library") {
            from(components["java"])
            pom {
                name.set(project.name)
                description.set("Camera paths, cinematic editing and playback for the JVM")
                url.set("https://github.com/groundsgg/library-cinematic")
                licenses {
                    license {
                        name.set("MIT License")
                        url.set("https://opensource.org/license/mit")
                    }
                }
            }
        }
        repositories {
            maven {
                name = "GitHubPackages"
                url = uri("https://maven.pkg.github.com/groundsgg/library-cinematic")
                credentials {
                    username = System.getenv("GITHUB_ACTOR")
                    password = System.getenv("GITHUB_TOKEN")
                }
            }
            maven {
                name = "demo"
                url = rootProject.layout.buildDirectory.dir("demo-repo").get().asFile.toURI()
            }
        }
    }
}

spotless {
    java {
        target("cinematic-core/src/**/*.java", "examples/**/*.java")
        googleJavaFormat()
    }
    kotlin {
        target("cinematic-*/src/**/*.kt", "examples/minestom/src/**/*.kt")
        ktfmt("0.63").kotlinlangStyle()
    }
    kotlinGradle {
        target("*.gradle.kts", "cinematic-*/*.gradle.kts", "examples/*/*.gradle.kts")
        ktfmt("0.63").kotlinlangStyle()
    }
}
