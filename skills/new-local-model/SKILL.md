---
name: new-local-model
description: Scaffold a locally-persisted model end-to-end - domain model, Room 3 entity with mappers, DAO, database registration, and Koin singleton. Use whenever the user asks to store a new model/table locally - never hand-create these files.
---

# Add a locally-stored model (Room 3)

Run from `MobileApp/`:

```bash
./scripts/make_local.sh ModelName
```

The script is idempotent (safe to re-run). It scaffolds in `shared/src/commonMain`:

- Domain model in `domain/model/` (skipped if it already exists)
- `@Entity` in `data/source/local/entity/` with `toModel()` / `toEntity()` extension-function mappers
- `@Dao` in `data/source/local/dao/` with the standard CRUD surface (suspend + Flow)
- Registers the entity in `@Database(entities = [...])` and adds the abstract DAO accessor on `AppDatabase`
- Registers a Koin singleton in `DatabaseModule.kt`

Insertion points are marked `// Add new ... — make_local.sh inserts here.` — never remove or move those markers.

## After running

1. Edit the generated entity to add real columns, then update both mappers.
2. Bump `@Database(version = ...)` and add a versioned `Migration`; preserve all existing records and raw retired tables.
3. Rules: use `androidx.room3.*` imports (never `androidx.room.*`); DAO functions must be `suspend` or return `Flow<T>`; repositories inject DAOs directly (no LocalDataSource abstraction).
4. DAO tests go in `shared/src/jvmTest/` using the pinned Room 3 and `BundledSQLiteDriver` — see `CanvasGroupHistoryDatabaseTest.kt` for a real database pattern.
5. Validate with the `run-quality-gates` skill.

**Huddle keeps this model local.** Cloud sync is outside the current accountless, offline product.
Only an explicit new product decision can introduce it; `sync-data-firebase` is a dormant starter
reference for that future work. Do not add a cloud SDK, startup, account or key as scaffolding.

---

*Phase 1 · First Run building block — part of the [getting-started](../getting-started/SKILL.md) guide.*
