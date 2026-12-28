plugins { application }

java { toolchain.languageVersion.set(JavaLanguageVersion.of(25)) }

repositories {
    exclusiveContent {
        forRepository { maven { url = uri("../../build/demo-repo") } }
        filter { includeGroup("gg.grounds") }
    }
    mavenCentral()
}

dependencies { implementation("gg.grounds:cinematic-core:0.1.0-SNAPSHOT") }

application { mainClass.set("CameraDemo") }
