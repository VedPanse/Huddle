# Utilities and platform boundaries

Utilities live in `MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/util/`, grouped by actual purpose: `canvas`, `permissions`, `logging` and focused extensions. Keep domain policy in domain and entity/DTO mapping beside its data boundary.

Prefer a focused pure function or narrowly visible extension for stateless behavior. Use a class when dependencies or lifecycle ownership warrant it. Avoid broad `Utils`/`Manager` catch-all objects, unnecessary singleton state and wrappers around existing language/Compose APIs.

Platform implementations belong in the appropriate `androidMain`, `jvmMain` or `iosMain` source set. Use the established expect/actual boundaries and platform suffixes for files with top-level declarations. Never put Android framework APIs in common helpers. Preserve every retained native target and report unsupported capability honestly.

- Use `BackgroundExecutor` rather than copying an alternate exception wrapper; cancellation must propagate.
- Log actionable diagnostics without raw peer frames, resume credentials, imported bytes or private clues.
- Bound caches by relevant count/bytes and give their owner a cleanup lifecycle. A concurrent map alone is not a bounded cache.
- Keep image validation/preparation, SHA-256 and explicit save results consistent with current media contracts.
- Keep clock/randomness and async context injectable where tests need determinism.
- Avoid Java-21 inline helpers in source compiled for Java 17. Tests/desktop runtime may require JDK 21 for dependency bytecode.

Do not add analytics, auth, online connectivity checks, in-app review or notification utilities from retired starter examples. Creative inspiration does not authorize new sensors or permissions.

Test meaningful boundary behavior and failure/cancellation cases. Do not write tests that merely repeat a trivial helper's implementation. Keep native provider and physical-device acceptance separate from pure helper tests.
