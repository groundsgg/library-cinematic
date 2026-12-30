# Contributing to Cinematic

Use JDK 25 and the Gradle wrapper. Keep the core independent of server APIs and Grounds services. Document public Kotlin declarations in English with KDoc. Explain units, lifecycle and failure behavior where relevant. Include a regression test for behavior changes and exercise Java callers when changing the API.

```sh
./gradlew test
./gradlew spotlessApply
./gradlew build verifyDemoArchives
./gradlew -p examples/java run
./gradlew -p examples/kotlin run
./gradlew -p examples/consumer run
./gradlew -p examples/paper run
```

Open a pull request with a Conventional Commit title and describe how you tested it. For visual changes, include the client version, pack state and reproduction steps.

## Check a release candidate locally

Use the same version for the local Maven repository and all four consumers.
For example, to check the first stable version before the release PR changes `version.txt`, run

```sh
candidate=1.0.0
./gradlew build verifyDemoArchives -PversionOverride="$candidate"
for example in java kotlin consumer paper; do
  ./gradlew -p "examples/$example" run -PcinematicVersion="$candidate"
done
```

These checks use `build/demo-repo`. With [NPC package access](examples/PACKAGES.md#verify-packaged-modules),
add `-PwithNpc` to the build to check the optional Grounds model example too.
Review the [1.x compatibility policy](COMPATIBILITY.md) before approving a release.

Release Please prepares version changes on main. Maintainers review the release PR before publication. See the [maintainer guide](https://github.com/groundsgg/docs/blob/5ab4f089cdc63cf477aae3de3da65fc30b69026d/reference/libraries/cinematic/contributing.mdx) for package verification.
