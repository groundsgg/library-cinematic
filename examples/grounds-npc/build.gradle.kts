plugins { kotlin("jvm") }

kotlin {
    explicitApi()
    jvmToolchain(25)
}

repositories {
    mavenCentral()
    exclusiveContent {
        forRepository {
            maven {
                url = uri("https://maven.pkg.github.com/groundsgg/library-npc")
                credentials {
                    username =
                        providers.gradleProperty("github.user").orNull
                            ?: System.getenv("GITHUB_ACTOR")
                    password =
                        providers.gradleProperty("github.token").orNull
                            ?: System.getenv("GITHUB_TOKEN")
                }
            }
        }
        filter { includeModule("gg.grounds", "npc-core") }
    }
}

dependencies {
    implementation(project(":cinematic-npc"))
    implementation("gg.grounds:npc-core:2.1.0")
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}

tasks.test { useJUnitPlatform() }
