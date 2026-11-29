# Huddle shared-source report

Regenerate from the repository root: `python3 MobileApp/scripts/report_shared_code.py > SHARED_CODE_REPORT.md`.

Method: count nonblank lines, including comments and literal data, in authored runtime Kotlin/Swift sources. Apply the same method to every bucket. Include tracked and nonignored new source files. Exclude tests, generated/build output, dependencies/vendor checkouts, build scripts, resources and documentation. Intermediate source sets are shown separately; JS/Wasm are browser backends, not two distinct user platforms.

| Source bucket | Files | Nonblank lines |
| --- | ---: | ---: |
| Common Kotlin (all targets) | 165 | 20,430 |
| Android Kotlin | 11 | 874 |
| Intermediate Kotlin (Android/iOS/JVM) | 1 | 50 |
| Intermediate Kotlin (JS/Wasm browser) | 12 | 403 |
| Intermediate Kotlin (desktop/browser) | 1 | 6 |
| JS-specific Kotlin | 2 | 23 |
| JVM Kotlin | 12 | 1,204 |
| Wasm-specific Kotlin | 2 | 20 |
| iOS Kotlin | 14 | 763 |
| iOS Swift wrapper/nearby adapter | 3 | 496 |
| macOS Swift nearby adapter | 1 | 336 |

Universal `commonMain` Kotlin: **85.9% of authored runtime Kotlin** (20,430/23,773 nonblank lines).
Including the authored Swift adapters in the denominator: **83.0%** (20,430/24,605).

These are reproducible source-sharing measurements, not a contest score, executable coverage, or proof that native capabilities work on a target. See [CONTEST_TODO.md](CONTEST_TODO.md) for platform implementation and physical acceptance boundaries.
