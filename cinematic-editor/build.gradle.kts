plugins { kotlin("jvm") }

kotlin { jvmToolchain(25) }

dependencies {
    api(project(":cinematic-core"))
    implementation("com.google.code.gson:gson:2.15.0")
}
