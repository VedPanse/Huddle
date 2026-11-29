# Domain models and rules

The domain root is `MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/domain/`. Canvas geometry, commands, documents, projections and replay models belong in `model/canvas`; host authority and pure game transitions belong in `canvas`.

- Prefer immutable `val` properties and read-only collection interfaces. Private mutation inside an explicitly owned reducer/authority is valid.
- Keep domain free of Compose, platform IO, Room, Ktor and serialization annotations. Wire/storage mapping belongs at data boundaries.
- Validate identity, finite geometry, revisions, generations and resource budgets. Defaults must not hide required invariants.
- Keep transformations deterministic; inject clocks/randomness where relevant.
- Preserve canonical object order, conditional per-person undo, five-second leases and independent cameras.
- A profile, pending invitation or declined invitation does not authorize document access. Current artist clues are private recipient projections.
- Use sealed models for meaningful alternatives. Avoid Boolean combinations that permit invalid states, but do not change existing public/wire behavior during convention-only refactors.

Huddle is accountless and free; no authentication or purchase exceptions belong in the current domain. Concrete repositories live in data. Do not add repository interfaces or pass-through use cases as ceremonial layers.

Test pure invariants with common tests. Cover rejected operations as well as successful ones: unauthorized actors, stale versions/turns, exhausted budgets and safe undo. Keep persistence migration tests and native integration acceptance separate from domain tests.
