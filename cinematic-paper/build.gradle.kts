plugins { kotlin("jvm") }

kotlin {
    jvmToolchain(25)
    explicitApi()
}

repositories {
    maven("https://repo.papermc.io/repository/maven-public/") {
        content {
            includeGroup("io.papermc.paper")
            includeGroup("com.mojang")
            includeGroup("net.md-5")
        }
    }
}

dependencies {
    api(project(":cinematic-scene"))
    val paper = "io.papermc.paper:paper-api:26.3.build.214-stable"
    compileOnly(paper)
    testImplementation(paper)
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}

tasks.test { useJUnitPlatform() }
