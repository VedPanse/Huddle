# Huddle / Orbital app icon

The canonical artwork is `huddle-orbital-source.png`, a transparent emerald glass planet with an orbital ribbon and two gathering points. Emerald is the app's brand color; profile color choices do not alter the launcher icon.

The master was created with the built-in image-generation tool using the existing Orbital emerald image as a material/identity reference. No API keys or remote icon service are involved in the export pipeline. The original generated file is also retained in the tool's generated-images directory; the project uses the copy here.

## Regenerate

From `MobileApp/` on macOS:

```sh
bash scripts/generate_huddle_icons.sh
```

The Swift exporter resizes and composites the same artwork into Android adaptive/legacy PNGs, the mapped iOS AppIcon slots, a macOS iconset, Linux PNG, and a Windows ICO. The wrapper creates the `.icns` and copies the desktop window resource. Android monochrome artwork is a separate single-color vector silhouette. iOS app-icon assets can be inspected without running an iOS build.

Android foreground artwork fits in the central 62 dp of its 108 dp canvas, inside the [documented 66 dp safe area](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive). Desktop package formats follow the [Compose native-distribution icon configuration](https://kotlinlang.org/docs/multiplatform/compose-native-distribution.html).

## Validation

All 25 iOS slots resolve to the mapped dimensions and RGB PNGs without an alpha channel. All five Android foreground densities fit the safe area, and their adaptive XML descriptors retain the themed monochrome layer. The four platform masks and their 48 px exports are shown in `huddle-preview.png`. The ICO has six valid embedded PNG sizes, and the packaged Mac ICNS matches `huddle-macos.icns` byte-for-byte.

Scoped checks passed in `/tmp/huddle-app-icon-validation.log`: Spotless/ktlint, 162 JVM tests, 85 Android host executions, Android debug assembly, and macOS app-image packaging. The packaged app passed deep signature verification and opened successfully; the emulator APK was refreshed and launched. No iOS build was run for this asset update.

## Master generation prompt

> Create one production app-icon master emblem for Huddle, an elegant offline app where nearby people make things together. Use the attached emerald planet ONLY as a material and visual identity reference: deep translucent emerald/turquoise glass, subtle molten marble flow, sparse fine gold mineral veins, luminous creamy upper-left specular rim, a dark rich core. Do not reproduce the reference's black rectangular background. A single emerald glass sphere is centered, with one refined, clearly legible pale mint/ivory optical orbital ribbon tilted gently around its lower-middle latitude, passing behind the sphere then visibly across the front. Two small luminous mint nodes on the orbit hint at people gathering; keep them integrated and restrained. This must be a strong, uncluttered emblem readable at 48 pixels, with broader material forms and restrained detail, not noisy space art. Polished industrial design, physically convincing optical glass, quiet premium feel, balanced crisp silhouette. Composition: one mark, centered on a square canvas, complete mark including ring occupies approximately 78% of the width with generous clear padding all around. Output at least 1024 by 1024. Genuinely transparent background, clean alpha, no icon tile, no drop shadow extending far outside the mark. No typography, no letters, no wordmark, no starfield, no surrounding scene, no mockup, no contact sheet, no watermark. Only one finished app emblem.

Reference: `shared/src/commonMain/composeResources/drawable/orbital_emerald.png`.
