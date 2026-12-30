val released = providers.gradleProperty("released").orNull == "true"

repositories {
    exclusiveContent {
        forRepository {
            maven {
                if (released) {
                    url = uri("https://maven.pkg.github.com/groundsgg/library-cinematic")
                    credentials {
                        username =
                            System.getenv("GITHUB_ACTOR")
                                ?: providers.gradleProperty("github.user").orNull
                        password =
                            System.getenv("GITHUB_TOKEN")
                                ?: providers.gradleProperty("github.token").orNull
                    }
                } else url = uri("../../build/demo-repo")
            }
        }
        filter { includeGroup("gg.grounds") }
    }
    mavenCentral()
}
