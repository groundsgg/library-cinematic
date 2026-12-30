# The market guard

Run the story on JDK 25 from the repository root. The build downloads public dependencies. Neither a Grounds account nor a package token is required.

```sh
./gradlew :examples:minestom:installDist
cd examples/minestom/build/install/minestom
./bin/minestom
```

Connect a Java Edition 26.4.1 client to `127.0.0.1:25589`. Keep this demonstration server on loopback.

1. Run `/story`. Follow the guard through the gate. The unpacked version uses particles.
2. At second seven, click a response in chat or enter `/gate` for a camera move or `/square` for a cut. Both paths retain the guard.
3. Replay to try the other path. Shift stops a flight. A second viewer can make a different choice.
4. To try the vignette, copy `cinematic-pack-26.4.1.zip` from the installation directory to your client’s resource pack folder. Enable it and wait for the reload to finish before using `/storypack`.

The [scene document](../cinematics/scenes/market.json) contains the paths, role, audio cues, question, effects and exits. [Demo.kt](src/main/kotlin/Demo.kt) connects the public providers. [MarketGuard](src/main/kotlin/MarketGuard.kt) draws a viewer-private character with vanilla equipment. [MarketDialogue](src/main/kotlin/MarketDialogue.kt) supplies English fallbacks and German translations.

The [pack sources](../cinematic-pack) and generated camera effects use the repository’s [MIT license](../../LICENSE). Keep the copyright and license notice with redistributed copies. The example references vanilla sounds and items by ID. It contains no extracted game textures, sound files or Grounds artwork.
