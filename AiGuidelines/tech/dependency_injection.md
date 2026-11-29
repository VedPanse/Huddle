# Dependency injection

Huddle uses Koin and constructor injection. The application graph lives in `MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/root/Di.kt`, with platform bindings in each target's `di` package and Room registration in `data/source/local`. Preserve generator insertion markers.

Register concrete repositories directly. Add interfaces only for a current polymorphic boundary with multiple live implementations; native transport is such a boundary. Avoid pass-through use cases and interfaces created solely to mirror every class.

Choose scope by ownership rather than a blanket rule:

- Profile, storage, assets and history repositories are shared services.
- Nearby room/transport owners are created for the owning ViewModel lifecycle and closed with it. Do not convert them to singletons without redesigning shutdown and admission ownership.
- `HuddleViewModel` is registered through Koin's ViewModel DSL.
- Platform bindings supply native transport, permission/media and database capabilities honestly on every retained target.

Inject dependencies, contexts and clocks through constructors where tests need control. Use named arguments when repeated types, nullable dependencies or Boolean parameters obscure meaning. Keep startup lazy with respect to Bluetooth: constructing the graph must not start discovery or request consent.

Do not restore Firebase, authentication, billing, ads, analytics or AI clients from starter examples. No cloud keys are required. Adding DI modules merely to reproduce an obsolete starter layout is unnecessary; split only when responsibilities genuinely warrant it.
