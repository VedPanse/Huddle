# Repositories and persistence

Repositories live in `MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/data/repository/`. They coordinate retained data sources and map wire/entities to domain values. Prefer concrete classes and constructor injection. Add a separate policy component only when it owns actual policy, not a one-line forwarding layer.

Use `BackgroundExecutor.execute` for repository/platform IO. It already logs exceptions and returns failures while preserving cancellation. Extra catch blocks must implement specific recovery, rollback or cleanup; do not duplicate generic wrapping. In-memory state changes need no artificial asynchronous layer. Room and filesystem work remain suspending/background operations.

Expose suspend operations and read-only `Flow`/`StateFlow`. Keep mutable collections and flows private. Document who serializes access and owns scope shutdown. Preserve the nearby operation lock and bridge mutex boundaries when extracting helpers.

## Stable local data

Room 3 uses `androidx.room3`. The database is version 5 with migrations 1→2→3→4→5; the latest migration adds offline-branch provenance. Preserve the filename, application ID, all stored records, legacy raw tables and generator markers. Never use destructive migration as cleanup. A new stored model requires the sequential `MobileApp/scripts/make_local.sh ModelName` workflow plus a real versioned migration.

Private drafts and accepted archives are distinct. Archives reopen read-only and fork for editing. A live native draft must not be privately edited under its active checkpoint ID. Save coalescing belongs to the checkpoint journal; explicit leave awaits a flush and surfaces failure. Abrupt process death cannot guarantee the latest pending write.

Page lightweight summaries; do not decode full documents/media merely to render history. Bound previews and replay memory while retaining full saved records. Photo display caches are bounded; exports resolve durable assets. File-card bytes are fetched only after explicit download.

## Verification

Test storage/domain mapping, real SQLite reopen/migrations, save failure propagation, paging, flush-before-leave and archive immutability. Transport tests must verify admission and recipient privacy as well as delivery. No repository requires server-first persistence, a cloud account or an online connectivity check.
