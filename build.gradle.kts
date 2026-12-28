plugins {
    kotlin("jvm") version "2.4.0" apply false
    id("com.diffplug.spotless") version "8.10.4"
}

repositories { mavenCentral() }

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
