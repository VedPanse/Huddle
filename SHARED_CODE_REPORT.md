# Huddle shared-source report

Regenerate from the repository root: `python3 MobileApp/scripts/report_shared_code.py > SHARED_CODE_REPORT.md`.

Method: count nonblank lines, including comments and literal data, in authored runtime Kotlin/Swift sources. Apply the same method to every bucket. Include tracked and nonignored new source files. Exclude tests, generated/build output, dependencies/vendor checkouts, build scripts, resources and documentation. The retained targets are Android, iOS and JVM desktop; intermediate source sets are shown separately.

| Source bucket | Files | Nonblank lines |
| --- | ---: | ---: |
| Common Kotlin (all targets) | 353 | 40,300 |
| Android Kotlin | 12 | 973 |
| JVM Kotlin | 14 | 1,288 |
| iOS Kotlin | 14 | 822 |
| iOS Swift wrapper/nearby adapter | 3 | 496 |
| macOS Swift nearby adapter | 1 | 336 |

Universal `commonMain` Kotlin: **92.9% of authored runtime Kotlin** (40,300/43,383 nonblank lines).
Including the authored Swift adapters in the denominator: **91.1%** (40,300/44,215).

These are reproducible source-sharing measurements, not a contest score, executable coverage, or proof that native capabilities work on a target. See [CONTEST_ACCEPTANCE.md](CONTEST_ACCEPTANCE.md) for platform implementation and physical acceptance boundaries.
