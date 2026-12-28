# Contributing to Cinematic

Use JDK 25 and the Gradle wrapper. Keep the core independent of server APIs and Grounds services. Document public Kotlin declarations in English with KDoc. Explain units, lifecycle and failure behavior where relevant. Include a regression test for behavior changes and exercise Java callers when changing the API.

```sh
./gradlew test
./gradlew spotlessApply
./gradlew build publishAllPublicationsToDemoRepository
./gradlew -p examples/java run
./gradlew -p examples/consumer run
```

Open a pull request with a Conventional Commit title and describe how you tested it. For visual changes, include the client version, pack state and reproduction steps.

Release Please prepares version changes on main. Maintainers review the release PR before publication. See the [maintainer guide](https://github.com/groundsgg/docs/blob/9548cefe2f15cc18aabc7d43344cc7a443883a21/reference/libraries/cinematic/contributing.mdx) for package verification.
