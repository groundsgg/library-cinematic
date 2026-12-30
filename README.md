# Grounds Cinematic

A Kotlin camera library for JVM 25 with a Java API. The core samples camera paths and pans without a Minecraft server or Grounds services. Optional modules add JSON editing and Minestom playback.

## Quick start

Build with JDK 25 and run the [Minestom demo](examples/minestom). The default build uses public dependencies and needs no GitHub token. The NPC adapter accepts your own models. Only the optional Grounds model example needs separate package access.

```sh
./gradlew build
./gradlew :examples:minestom:run
```

Connect a Java Edition 26.4.1 client to `127.0.0.1:25589` and try [`/story`](examples/minestom/README.md) for a branching conversation or `/sequence reprise` for a flight. Press Shift to stop.

For a standalone application, follow the [local Maven and Java/Kotlin examples](examples/PACKAGES.md#verify-packaged-modules). Downloading published binaries from GitHub Packages requires authentication.

[Library and Java example](https://github.com/groundsgg/docs/blob/5ab4f089cdc63cf477aae3de3da65fc30b69026d/reference/libraries/cinematic/index.mdx) · [Minestom guide](https://github.com/groundsgg/docs/blob/5ab4f089cdc63cf477aae3de3da65fc30b69026d/reference/libraries/cinematic/minestom.mdx) · [JSON formats](https://github.com/groundsgg/docs/blob/5ab4f089cdc63cf477aae3de3da65fc30b69026d/reference/libraries/cinematic/formats.mdx)

[1.x compatibility](COMPATIBILITY.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [MIT license](LICENSE) · [Third-party notices](NOTICE)
