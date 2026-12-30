# Changelog

## [0.11.0](https://github.com/groundsgg/library-cinematic/compare/v0.10.0...v0.11.0) (2026-12-30)

### Features

- **example:** run the licensed market story with standalone providers ([#91](https://github.com/groundsgg/library-cinematic/issues/91)) ([aab95ae](https://github.com/groundsgg/library-cinematic/commit/aab95ae86bd5e2db683a638162353ace8c4e63fa)), refs [#77](https://github.com/groundsgg/library-cinematic/issues/77)
- **npc:** support standalone models without package credentials ([#84](https://github.com/groundsgg/library-cinematic/issues/84)) ([9041664](https://github.com/groundsgg/library-cinematic/commit/90416640268a720b9f8a57ac89f33a046738dd8b)), refs [#75](https://github.com/groundsgg/library-cinematic/issues/75)
- **paper:** add independent viewer camera sessions ([#90](https://github.com/groundsgg/library-cinematic/issues/90)) ([d53764f](https://github.com/groundsgg/library-cinematic/commit/d53764f5926f4689ad030354a0cf1e5a5d718b97)), refs [#76](https://github.com/groundsgg/library-cinematic/issues/76)
- **story:** bind viewer services across chapters and dialogue outcomes ([#85](https://github.com/groundsgg/library-cinematic/issues/85)) ([95f09fe](https://github.com/groundsgg/library-cinematic/commit/95f09fe7d78266e5dde0242da7c098cb12600a93)), refs [#74](https://github.com/groundsgg/library-cinematic/issues/74)

### Module changes

- [Portable modules](https://github.com/groundsgg/library-cinematic/pull/82) split scene data, dialogue and story playback from editor tools. Existing package names stay the same. Use `cinematic-story` for JSON documents and branching without editing tools.
- [NPC migration](https://github.com/groundsgg/library-cinematic/pull/84) moves the Grounds model sampler to the optional example. Implement `NpcVisual` with clip durations, local anchors and sampled pose updates.

### Distribution

- [License checks](https://github.com/groundsgg/library-cinematic/pull/83) cover the binary, source and Javadoc archives, POM metadata and the example pack.
- [Independent consumers](https://github.com/groundsgg/library-cinematic/pull/92) verify all eight modules through Java, Kotlin, Minestom and Paper examples.

## [0.10.0](https://github.com/groundsgg/library-cinematic/compare/v0.8.0...v0.10.0) (2026-12-30)

### Features

- **editor:** reference host dialogues and validate scene exits ([#69](https://github.com/groundsgg/library-cinematic/issues/69)) ([3affec6](https://github.com/groundsgg/library-cinematic/commit/3affec619a095ae31a70e69e345bb77add28d95f)), refs [#63](https://github.com/groundsgg/library-cinematic/issues/63)

## [0.8.0](https://github.com/groundsgg/library-cinematic/compare/v0.7.0...v0.8.0) (2026-12-29)

### Features

- **api:** expose Java-compatible callbacks for cinematic playback and editing ([#47](https://github.com/groundsgg/library-cinematic/issues/47)) ([a0aaa66](https://github.com/groundsgg/library-cinematic/commit/a0aaa663afe7806c4cf809433dd585d5fe505936)), refs [#37](https://github.com/groundsgg/library-cinematic/issues/37)
- **editor:** add a portable scene document with embedded camera paths ([#44](https://github.com/groundsgg/library-cinematic/issues/44)) ([35a3d62](https://github.com/groundsgg/library-cinematic/commit/35a3d625fbae0aee35ae351b951fed30dcb26799)), refs [#35](https://github.com/groundsgg/library-cinematic/issues/35)
- **editor:** bind typed slots across portable story chapters ([#52](https://github.com/groundsgg/library-cinematic/issues/52)) ([070883f](https://github.com/groundsgg/library-cinematic/commit/070883fdc67e0f50de247be73e284d72adacd9cd)), refs [#40](https://github.com/groundsgg/library-cinematic/issues/40)
- **editor:** persist audio and visual tracks with renderer preflight ([#51](https://github.com/groundsgg/library-cinematic/issues/51)) ([41d1d98](https://github.com/groundsgg/library-cinematic/commit/41d1d982d535ba07bd03fb62c4cc8d3bfbebdf5b)), refs [#39](https://github.com/groundsgg/library-cinematic/issues/39)
- **editor:** validate portable scenes and save them atomically ([#46](https://github.com/groundsgg/library-cinematic/issues/46)) ([22403c9](https://github.com/groundsgg/library-cinematic/commit/22403c9707ddf88e4e9ca69252cf4a7e98af9d04)), refs [#36](https://github.com/groundsgg/library-cinematic/issues/36)
- **playback:** apply decision fallbacks and chapter handoff policies ([#53](https://github.com/groundsgg/library-cinematic/issues/53)) ([0fe9a19](https://github.com/groundsgg/library-cinematic/commit/0fe9a1961d7224e90d7df97e37e491d6ec63c5f0)), refs [#41](https://github.com/groundsgg/library-cinematic/issues/41)
- **story:** load localized dialogue and branching chapters from scene documents ([#50](https://github.com/groundsgg/library-cinematic/issues/50)) ([592cc37](https://github.com/groundsgg/library-cinematic/commit/592cc370f12eaa7c9439857913ed778de8661d79)), refs [#38](https://github.com/groundsgg/library-cinematic/issues/38)

## [0.7.0](https://github.com/groundsgg/library-cinematic/compare/v0.6.0...v0.7.0) (2026-12-29)

### Features

- coordinate shared camera edits and synchronized previews ([#33](https://github.com/groundsgg/library-cinematic/issues/33)) ([87fac71](https://github.com/groundsgg/library-cinematic/commit/87fac7128a712e6fb0f97f01aeaf473aaf9b8aca)), refs [#19](https://github.com/groundsgg/library-cinematic/issues/19)

## [0.6.0](https://github.com/groundsgg/library-cinematic/compare/v0.5.0...v0.6.0) (2026-12-29)

### Features

- instantiate reusable scenes with typed bindings and shared transforms ([#31](https://github.com/groundsgg/library-cinematic/issues/31)) ([1cf5c5f](https://github.com/groundsgg/library-cinematic/commit/1cf5c5f1fe7e489cdaffef2348105c489e9bca6d)), refs [#18](https://github.com/groundsgg/library-cinematic/issues/18)

## [0.5.0](https://github.com/groundsgg/library-cinematic/compare/v0.4.0...v0.5.0) (2026-12-29)

### Features

- compose visual presets with viewer-specific fallbacks ([#29](https://github.com/groundsgg/library-cinematic/issues/29)) ([e61cbbd](https://github.com/groundsgg/library-cinematic/commit/e61cbbd297259d2ab4a68f3488fc027e6d80be09)), refs [#17](https://github.com/groundsgg/library-cinematic/issues/17)
- schedule localized spatial audio on the scene clock ([#28](https://github.com/groundsgg/library-cinematic/issues/28)) ([30b2ef0](https://github.com/groundsgg/library-cinematic/commit/30b2ef0df41bbe646edbcbb12d58c04e7494bd82)), refs [#16](https://github.com/groundsgg/library-cinematic/issues/16)

## [0.4.0](https://github.com/groundsgg/library-cinematic/compare/v0.3.0...v0.4.0) (2026-12-29)

### Features

- hand off localized dialogue without releasing the camera ([#23](https://github.com/groundsgg/library-cinematic/issues/23)) ([8b85f43](https://github.com/groundsgg/library-cinematic/commit/8b85f43d2fcd6aa9064a9b5a1c240fce38a265ba)), refs [#14](https://github.com/groundsgg/library-cinematic/issues/14)
- resolve story decisions and join sequences on one camera ([#24](https://github.com/groundsgg/library-cinematic/issues/24)) ([9b192db](https://github.com/groundsgg/library-cinematic/commit/9b192db851c6a206bb5aaa274e53225f7e0fd5d8)), refs [#15](https://github.com/groundsgg/library-cinematic/issues/15)

### Bug Fixes

- carry camera speed across smooth waypoints ([#26](https://github.com/groundsgg/library-cinematic/issues/26)) ([0537ceb](https://github.com/groundsgg/library-cinematic/commit/0537cebbb6c757708d4d2e47eb03623c4e04f8d3)), refs [#25](https://github.com/groundsgg/library-cinematic/issues/25)

## [0.3.0](https://github.com/groundsgg/library-cinematic/compare/v0.1.0...v0.3.0) (2026-12-28)

### Features

- add scene actors and cinematic studio editing ([#21](https://github.com/groundsgg/library-cinematic/issues/21)) ([6ee14b2](https://github.com/groundsgg/library-cinematic/commit/6ee14b26ec51cb11cd304525977c80705a5040ed))

## 0.1.0 (2026-12-28)

### Features

- add cinematic authoring, synchronized playback and Minestom support ([6c4738e](https://github.com/groundsgg/library-cinematic/commit/6c4738ed1b879c90c464c4e2cadc4f1c50a9d899))
- **core:** add standalone JVM camera paths and timing with Java demo ([3f1e6e6](https://github.com/groundsgg/library-cinematic/commit/3f1e6e63eb1c3ffb9c1a0fa1b41c15efa697a05c))
