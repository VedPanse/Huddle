# Huddle app icon — Shared cursive h

The approved icon is a warm cream cursive lowercase **h**, joined to a coral incoming stroke and a mint outgoing stroke on black. It represents drawing together. The animated Orbital identities inside the app remain independent of the launcher icon.

## Artwork provenance

Created on 2026-11-28 with the built-in `image_gen.imagegen` tool. The initial shared-doodle concept was generated from text; the user requested a cursive h refinement and explicitly approved it for every platform. `concepts/huddle-cursive-approved.png` is that unchanged approved tool output. `generation.json` records the exact original/refinement prompts, input relationships and transparent-master hash.

Two generated transparency extractions contained visible residue and were discarded. `scripts/prepare_huddle_icon.swift` instead mechanically separates the approved image's connected bright three-color stroke from its dark presentation tile, retaining its geometry and colors. It removes disconnected mockup pixels and preserves antialiased edges. No external artwork was used as an image input. Earlier gathering concepts and their provenance remain in `concepts/`.

The transparent master keeps the established filename `huddle-orbital-source.png` for export compatibility. Android's themed icon is an authored single-color vector counterpart of the cursive h and connected waves.

## Regenerate

From `MobileApp/` on macOS:

```sh
swift scripts/prepare_huddle_icon.swift
bash scripts/generate_huddle_icons.sh
```

The Swift/CoreGraphics/ImageIO exporter generates:

- Android adaptive foregrounds, square and round legacy icons at five densities, with a black adaptive background.
- All existing iPhone/iPad/App Store mappings as opaque RGB PNGs.
- iOS's `HuddleLaunchIcon` 120 pt launch logo at 1×, 2× and 3× with transparency.
- macOS PNG/iconset/ICNS, Linux PNG, Windows ICO and the desktop window icon.
- Platform-mask and actual 24–64 px readability previews.

Android raster artwork fits a radius of 31 dp, inside the adaptive icon's central 66 dp safe area. Keep `androidApp/src/main/res/drawable/ic_launcher_monochrome.xml` in sync with the mark. Existing platform entry points already reference these asset paths.

![Platform masks and actual small-size exports](huddle-readability.png)

## Validation

Web exports were retired at the entrant’s request on November 28, 2026. Dated browser build results below are historical; regeneration emits only native assets.

Inspect the actual generated readability sheet after regeneration. Validate iOS mapping dimensions/opaque marketing PNG, Android density dimensions and safe bounds, transparent splash dimensions, ICO/ICNS decoding and desktop window-icon equality. Android assembly and desktop packaging are the build gates; no device installation or iOS runtime acceptance is implied by asset checks.

Validated 2026-11-28: 25 iOS mappings resolve to 19 opaque PNGs; all 15 Android images, three web images, three transparent launch-logo sizes and six ICO sizes pass native ImageIO checks. Adaptive visible radii are 30.70–31.16 dp after rasterization. ICNS decodes successfully and matches the packaged Mac resource; the desktop window PNG matches its master. Both production web distributions contain the new icon bytes. The themed vector and small-size/masked previews were rendered and inspected.

`/tmp/huddle-cursive-gates.log` passed strict lint, 248 JVM tests, 140 Android host tests, preview generation, Android assembly and desktop packaging in 56 seconds. `/tmp/huddle-cursive-final-assets.log` passed final Android resource assembly, strict lint and both browser production distributions in five seconds. The Mac package passes deep strict signature verification. No iOS build, destination Windows/Linux package run or device installation was performed.

The native iOS launch screen now explicitly references `HuddleLaunchIcon.imageset` and `HuddleLaunchBackground.colorset`, with black in both appearances. The dedicated Huddle asset names replace the starter names. The exporter writes the named launch images at 120/240/360 px. `actool` successfully compiled the full iPhone/iPad asset catalog, and `assetutil` confirmed all three launch-image renditions; plist references, scale mappings and background colors were checked. This is native asset compilation, not an observed cold launch on an installed phone.

## Drawn together startup animation

The selected 480×480, 60-frame, 20 fps GIF is retained at `concepts/huddle-drawn-together.gif`. It was made by progressively revealing the approved icon through a stroke mask, without generating new logo artwork.

Playback lives entirely in `shared/src/commonMain/kotlin/com/kotlinfoundation/koko/root/HuddleStartup.kt`, wrapped around the common `App` entry point used by Android, iOS and desktop. The same centered icon animation, Huddle wordmark, black background and 2.5-second one-shot timing apply everywhere. Compose motion-duration scaling supports reduced motion with a completed still frame and short hold. App content begins after startup; recomposition does not replay it.

The portable PNG atlas contains the first 50 GIF frames, ending with a complete-icon hold instead of the preview loop fade. It decodes to a bounded 2400×1200 image (about 12 MB), requires no platform GIF decoder and is released when startup leaves composition. To regenerate from the selected GIF, run from `MobileApp/`:

```sh
swift scripts/export_huddle_startup.swift
```

Native iOS and Android launch screens remain static until the shared UI begins. The iOS-only animated player/data asset has been removed; `ContentView.swift` only hosts the shared controller. Update the GIF/atlas separately if changing the launcher artwork.

Common-startup validation: two controlled-clock JVM tests pass for one-shot timing/wordmark and reduced motion. Phone and desktop final-frame PNGs plus the partial-drawing PNG were inspected. Android assembly, JVM/Android host tests, JS/Wasm compilation/distributions, desktop packaging/signature and the signed physical-iPhone build pass. Both browser bundles and the iPhone app contain the exact shared atlas. Windows/Linux use the same JVM common component; this pass did not execute destination-OS packages.
