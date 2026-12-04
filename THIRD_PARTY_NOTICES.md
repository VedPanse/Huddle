# Huddle third-party notices

Reviewed November 28, 2026. Current Huddle distributions target Android, iOS and JVM desktop. Huddle originated in the Kotlin Foundation contest starter kit. The original [MIT license and copyright notices](LICENSE) are preserved. This inventory records bundled assets, directly reviewed runtime components and the pinned Swift native dependency sources; it is not a claim that every possible destination-OS dependency has been audited.

## Fonts and icons

| Component | Bundled source | Notice |
| --- | --- | --- |
| Poppins 4.004, Regular/Medium/SemiBold/Bold | `MobileApp/designsystem/src/commonMain/composeResources/font/poppins_*.ttf` | Copyright 2020 The Poppins Project Authors; [SIL OFL 1.1 text](MobileApp/designsystem/src/commonMain/composeResources/files/licenses/Poppins-OFL.txt) |
| Inter 4.001 | `MobileApp/designsystem/src/androidMain/res/font/inter_*.ttf` | Copyright 2016 The Inter Project Authors; [preserved SIL OFL 1.1](MobileApp/shared/src/commonMain/composeResources/files/licenses/Inter-OFL.txt) |
| IBM Plex Mono 2.3 | `MobileApp/shared/src/commonMain/composeResources/font/ibm_plex_mono_regular.ttf` | Copyright 2017 IBM Corp.; [preserved SIL OFL 1.1, including Reserved Font Name](MobileApp/shared/src/commonMain/composeResources/files/licenses/IBM-Plex-Mono-OFL.txt) |
| Lucide vector resources | `MobileApp/shared/src/commonMain/composeResources/drawable/orbital_*.xml` | [ISC and applicable Feather-derived MIT notices](MobileApp/shared/src/commonMain/composeResources/files/licenses/Lucide-ISC.txt) |

Font family/version/copyright/license fields were read from the bundled font name tables. The added Poppins notice matches their 2020 copyright and was copied unchanged from [Google Fonts' upstream OFL file](https://github.com/google/fonts/blob/main/ofl/poppins/OFL.txt). The font binaries and existing Inter/Plex/Lucide notices were not modified. Retained starter vector files remain in the original MIT-licensed project history; no new third-party authorship claim is inferred from unlabeled XML.

## Directly reviewed runtime libraries

- [Liquid 1.1.1](https://github.com/FletchMcKee/liquid/tree/1.1.1), copyright 2025 Colin McKee, supplies the frosted backdrop effect under [Apache 2.0](MobileApp/shared/src/commonMain/composeResources/files/licenses/Liquid-Apache-2.0.txt). Huddle uses its library, not its sample photographs. The upstream [README](https://github.com/FletchMcKee/liquid/blob/1.1.1/README.md) retains the author's acknowledgements.
- [FileKit 0.15.0](https://github.com/vinceglb/FileKit/tree/0.15.0), copyright 2026 Vincent Guillebaud, supplies local file/dialog APIs under its [MIT license](MobileApp/shared/src/commonMain/composeResources/files/licenses/FileKit-MIT.txt).
- [UUID 0.8.4](https://github.com/benasher44/uuid/tree/0.8.4) retains its upstream [MIT license](MobileApp/shared/src/commonMain/composeResources/files/licenses/Uuid-MIT.txt).
- Kotlin, Compose/AndroidX, Room/SQLite drivers, Ktor, Koin, kotlinx libraries, Napier and Coil retain their publisher licenses and notices. Exact declared versions are in [the version catalog](MobileApp/gradle/libs.versions.toml) and dependency declarations. Test/build tools are distinct from shipped runtime components.
- Android's Google Play services Nearby SDK is governed by Google's applicable SDK/API terms, separately from the open-source C++/Swift library below. Its [official overview](https://developers.google.com/nearby/connections/overview) documents SDK usage/diagnostics collection and the user's system control for that collection. Huddle does not add an application analytics backend.

## Native Nearby dependencies

The Mac helper and physical-iPhone adapter pin Google Nearby to `a2ba4a485152f4ea648e56ab09d4a1a27311487b`. The checked-out revision was verified. Swift package dependencies are pinned in [Package.resolved](MobileApp/nearby-macos/Package.resolved). License texts below were copied from those exact downloaded source trees, preserving their original contents.

| Native component | Source/revision context | Preserved text |
| --- | --- | --- |
| Google Nearby | [Pinned source](https://github.com/google/nearby/tree/a2ba4a485152f4ea648e56ab09d4a1a27311487b), Apache 2.0 | [Apache 2.0](MobileApp/shared/src/commonMain/composeResources/files/licenses/native/Apache-2.0.txt) |
| Abseil SwiftPM | `ecabd65f38702137240fd2599f710b0f5cd89cf1` | [Upstream license](MobileApp/shared/src/commonMain/composeResources/files/licenses/native/Abseil-LICENSE.txt) |
| BoringSSL SwiftPM 0.7.2 | `734a8247442fde37df4364c21f6a0085b6a36728` | [Composite upstream notices](MobileApp/shared/src/commonMain/composeResources/files/licenses/native/BoringSSL-LICENSE.txt), including OpenSSL, Eric Young, Google and other included component notices |
| Protobuf | Included under the pinned Nearby source tree | [BSD license](MobileApp/shared/src/commonMain/composeResources/files/licenses/native/Protobuf-LICENSE.txt) |
| utf8_range | Included by Nearby's Protobuf/Swift package | [MIT notice](MobileApp/shared/src/commonMain/composeResources/files/licenses/native/Utf8Range-LICENSE.txt) |
| Ukey2 | Included by Nearby's Swift package | [Apache 2.0](MobileApp/shared/src/commonMain/composeResources/files/licenses/native/Ukey2-LICENSE.txt) |
| nlohmann/json | Included by Nearby's Swift package | [MIT notice](MobileApp/shared/src/commonMain/composeResources/files/licenses/native/NlohmannJson-MIT.txt) |
| MurmurHash3/smhasher | `MurmurHash3.cpp`, included by Nearby's Swift package | [Original public-domain header](MobileApp/shared/src/commonMain/composeResources/files/licenses/native/Smhasher-PUBLIC-DOMAIN.txt) |

This product includes software developed by the OpenSSL Project for use in the OpenSSL Toolkit. This product includes cryptographic software written by Eric Young. The complete upstream terms and further acknowledgements remain in the BoringSSL composite notice above.

These files are ordinary Compose file resources so application distributions can retain them independently of ignored build/dependency caches. The Native package's own source license/header notices remain in its pinned checkout. Reassess notices when changing native pins, build flags, dependencies or destination-OS packaging; this inventory does not license third-party files under Huddle's MIT license.

## Artwork provenance and final review

The launcher master and export pipeline are described in [the icon provenance record](MobileApp/branding/icons/README.md). Toolbar geometry authored in Kotlin is project source. Freeform/Procreate are layout references; their screenshots and product artwork are not bundled as UI resources.

On November 28, 2026, the entrant confirmed in the contest-readiness chat that the earlier in-app Orbital planet texture/reference images also came from ChatGPT. This is an entrant-supplied source statement; the original generation prompt, model, date and any image inputs were not supplied. It is separate from the new launcher's preserved generation record.

The bundled texture used by `HuddleConnectionArt.kt` is `MobileApp/shared/src/commonMain/composeResources/drawable/orbital_emerald.png`, SHA-256 `af76aa0dd73a241a04eb5ae6657915937920faa45c97f24e663bbe679ac31dfe`. Palette variants and animation use that resource in shared Kotlin. The hash identifies the reviewed bytes; it does not independently prove authorship or licensing.

The remaining entrant review is whether any original reference inputs impose third-party restrictions and whether the entrant can make the required redistribution declaration. The ChatGPT source confirmation alone is not recorded as a blanket rights clearance. No license, attribution or original asset was removed.


## Weave socket implementation groundwork

`MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/data/source/nearby/gatt/WeavePacket.kt`
is a Kotlin adaptation of Google Nearby's `GNSWeavePacket.h`/`.m` at the pinned revision above.
It retains Google's 2020 copyright and Apache 2.0 notice; the full bundled Apache license remains
in `shared/src/commonMain/composeResources/files/licenses/native/Apache-2.0.txt`. Its source KDoc
identifies the upstream path/revision. The new bounded assembler is project code. This socket
implementation does not replace Nearby's secure connection core.

The Windows/Linux desktop helper bundles Bleak, platform bindings, Python, Protobuf, a reduced Java runtime and Google's Java UKEY2 implementation. The package builder collects licenses alongside the helper. The generated Nearby frame schema uses the same Google revision as the Apple adapters. [Nearby license](MobileApp/nearby-gatt/Nearby-LICENSE) · [UKEY2 provenance](MobileApp/nearby-security/README.md)

## Apple Nearby source overlays

Huddle uses Google's Nearby SDK at `a2ba4a485152f4ea648e56ab09d4a1a27311487b` under Apache-2.0. The tracked overlay in `MobileApp/nearby-apple-patches/` makes the existing Apple GATT connection deadline apply when L2CAP is disabled, and extends upstream native regression tests. Original license headers remain intact. The manifest pins the exact revision and upstream/patched file digests; the build preparer refuses unrelated source changes. No additional transport mode or Nearby feature flag is enabled. See [the patch and build instructions](MobileApp/nearby-apple-patches/README.md) and [the pinned upstream license](https://github.com/google/nearby/blob/a2ba4a485152f4ea648e56ab09d4a1a27311487b/LICENSE).

The second tracked overlay, `0002-weave-packet-metrics.patch` (December 2, 2026), adds optional size-only diagnostics to three upstream Apple Weave implementation files. It reports negotiated/current packet sizes only when `HUDDLE_BLE_PACKET_METRICS=1`; it does not change negotiation or delivery. Its separate manifest verifies exact upstream/patched hashes at the same pinned revision. The original Google license headers remain intact.
