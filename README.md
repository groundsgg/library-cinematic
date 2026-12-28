# Grounds Cinematic

The C0.0 prototype samples a camera flight on JVM 25. The Kotlin core exposes a Java API and has no Minecraft runtime dependency.

Run `./gradlew test`, `./gradlew spotlessApply` and `./gradlew build` from the repository root.

## Sampling a flight

```kotlin
import gg.grounds.cinematic.core.*

val focus = Vec3(8.0, 3.0, 5.0)
val flight = Flight(
    points = listOf(
        Point(Vec3(0.0, 2.0, 0.0), focus),
        Point(Vec3(5.0, 4.0, 1.0), focus, holdSeconds = 1.0),
        Point(Vec3(12.0, 2.0, 3.0), focus)
    ),
    legs = listOf(Leg(speed = 4.0), Leg(seconds = 3.0)),
    totalSeconds = 10.0
)
val pose = flight.sample(2.5)
val preview = flight.polyline(maxDeviation = 0.02)
```

All times use seconds. Positions and targets share one coordinate system in blocks. Translate both by the host anchor. Construct once per edit and sample from elapsed monotonic time. The host owns chunk preparation, orientation, camera control and cleanup.

- Centripetal Catmull-Rom is the default. Choose `Curve.LINEAR` for straight segments. A bounded adaptive chord table approximates travel distance. The preview uses the same curves with a separate spatial tolerance.
- Each leg uses blocks per second or an explicit duration. A requested total scales flexible durations proportionally after reserving holds and fixed durations. Arrival times precede holds. Smoothstep eases each selected leg independently, stopping at its boundaries.
- The target interpolates between adjacent targets using eased travel progress. Sampling clamps to the clip. Invalid parameters or a sampled camera coinciding with its target throw `IllegalArgumentException`. Hosts must release camera ownership on failure.
- Preview vertices approximate geometry. Obtain time markers by sampling at integer seconds. Several seconds can occupy one position during a hold.

## Shared adapter checks

The Gradle test fixtures provide `DemoRoutes.corner()` (five points, 24 seconds) and `DemoRoutes.longFlight()` (512 blocks, 64 seconds). Compare both adapters at identical elapsed times. With a world origin aligned to chunk boundaries the short path crosses x = 16. The long path tests distance numerically. Chunk visibility, camera motion and private editor displays still require in-client verification.

## Use from a standalone Java project

With JDK 25 installed, run these commands from a fresh checkout. Gradle resolves public dependencies and places the snapshot in a local directory inside this checkout.

```sh
./gradlew :cinematic-core:publishAllPublicationsToDemoRepository
./gradlew -p examples/java run
```

The [Java example](examples/java) is a separate Gradle build. It consumes the Maven coordinate `gg.grounds:cinematic-core:0.1.0-SNAPSHOT` from `build/demo-repo`. For your own project, point a Maven repository at the absolute path of that directory and include Maven Central for the Kotlin standard library. The prototype has no hosted release yet.

The core requires no server, player account, Grounds services, private repositories, resource packs or credentials. Supply your own clock and world coordinates. Host-specific playback, permissions and networking belong in separate adapters.

## License

[MIT](LICENSE). See [NOTICE](NOTICE) for the Gradle Wrapper.
