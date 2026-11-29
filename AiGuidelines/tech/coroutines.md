# Coroutines and concurrency

Keep work structured and owned. ViewModel work uses `viewModelScope`; repository-owned scopes are closed with their owner. Inject the coroutine context/dispatcher and clocks where scheduling or timing needs deterministic tests. Do not add `GlobalScope` or a detached application scope merely to avoid cancellation.

Use the existing `BackgroundExecutor` for repository/platform IO. Its `scope` argument is a `CoroutineContext`, not a separately owned `CoroutineScope`. It uses `withContext`, reports exceptions and returns `Result.failure`, while rethrowing `CancellationException`. Do not copy a catch-all sample that swallows cancellation or redundantly wraps this boundary.

- Preserve cancellation in suspending catch blocks; use `finally` for cleanup. A narrow `NonCancellable` cleanup must remain bounded and justified.
- Use `Mutex` or the established serialized owner for shared activity state. Do not introduce a second unsynchronized mutation path.
- Inject an appropriate dispatcher for blocking IO and CPU work. Platform defaults belong at composition boundaries.
- A channel capacity alone does not bound suspended senders. Preserve admission limits, byte budgets and queue ownership.
- Conflate only replaceable transient previews. Completed canonical operations and explicit clear semantics must survive backpressure.
- Coroutine timeouts cannot interrupt arbitrary blocking native IO. Preserve the macOS pipe watchdog and its independent deadline owner.
- Preserve flush-before-leave and error reporting; launching a save without awaiting it is not a successful flush.

Use `runTest`, injected test dispatchers and virtual time for common behavior. Use narrow real-process tests where OS pipe blocking is the behavior under test. Native Bluetooth and filesystem-provider acceptance remain separate.
