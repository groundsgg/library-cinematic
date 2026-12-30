import java.util.zip.ZipFile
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
        target(
            "cinematic-*/src/**/*.kt",
            "examples/minestom/src/**/*.kt",
            "examples/grounds-npc/src/**/*.kt",
            "examples/kotlin/src/**/*.kt",
        )
        ktfmt("0.63").kotlinlangStyle()
    }
    kotlinGradle {
        target(
            "*.gradle.kts",
            "cinematic-*/*.gradle.kts",
            "examples/*/*.gradle.kts",
            "examples/*.gradle.kts",
        )
        ktfmt("0.63").kotlinlangStyle()
    }
}

tasks.register("verifyDemoArchives") {
    group = "verification"
    description = "Check license metadata, sources and Dokka pages in local publications."
    val notices =
        listOf("LICENSE", "NOTICE").associateWith { layout.projectDirectory.file(it).asFile }
    inputs.files(notices.values)
    val pack =
        project(":examples:minestom").layout.buildDirectory.file("packs/cinematic-pack-26.4.1.zip")
    dependsOn(":examples:minestom:cinematicPack")
    val publishedVersion = project.version.toString()
    val repo = layout.buildDirectory.dir("demo-repo/gg/grounds")
    val expected =
        mapOf(
            "cinematic-core" to ("core/Flight.kt" to "core/Flight.html"),
            "cinematic-scene" to ("scene/Cinematic.kt" to "scene/Cinematic.html"),
            "cinematic-dialogue" to ("dialogue/Dialogue.kt" to "dialogue/DialogueTrack.html"),
            "cinematic-editor" to ("editor/RouteEditor.kt" to "editor/RouteEditor.html"),
            "cinematic-story" to ("asset/SceneDocument.kt" to "asset/SceneDocument.html"),
            "cinematic-minestom" to
                ("minestom/playback/Camera.kt" to "minestom/playback/Playback.html"),
            "cinematic-paper" to ("paper/PaperCamera.kt" to "paper/PaperCamera.html"),
            "cinematic-npc" to ("npc/NpcActors.kt" to "npc/NpcActors.html"),
        )
    dependsOn(expected.keys.map { ":$it:publishAllPublicationsToDemoRepository" })
    doLast {
        fun verifyNotice(zip: ZipFile, path: String, source: File) {
            val entry = requireNotNull(zip.getEntry(path)) { "Missing $path in ${zip.name}" }
            zip.getInputStream(entry).use {
                check(it.readBytes().contentEquals(source.readBytes())) {
                    "Incorrect $path in ${zip.name}"
                }
            }
        }
        ZipFile(pack.get().asFile).use { zip ->
            verifyNotice(zip, "LICENSE", notices.getValue("LICENSE"))
        }
        for ((module, paths) in expected) {
            val base = "$module/$publishedVersion/$module-$publishedVersion"
            val pom = repo.get().file("$base.pom").asFile.readText()
            check(
                "<name>MIT License</name>" in pom &&
                    "<url>https://opensource.org/license/mit</url>" in pom
            ) {
                "Incorrect MIT metadata for $module"
            }
            for (suffix in listOf("", "-sources", "-javadoc")) {
                ZipFile(repo.get().file("$base$suffix.jar").asFile).use { zip ->
                    notices.forEach { (name, source) ->
                        verifyNotice(zip, "META-INF/$name", source)
                    }
                }
            }
            for ((classifier, file) in
                listOf("sources" to paths.first, "javadoc" to paths.second)) {
                val archive =
                    repo
                        .get()
                        .file("$module/$publishedVersion/$module-$publishedVersion-$classifier.jar")
                        .asFile
                ZipFile(archive).use { zip ->
                    val entry = zip.getEntry("gg/grounds/cinematic/$file")
                    check(entry != null && entry.size > 0) { "Missing $file in $archive" }
                }
            }
        }
    }
}
