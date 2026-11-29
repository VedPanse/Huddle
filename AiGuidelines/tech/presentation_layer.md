# Presentation layer

Presentation lives under `MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/presentation/`. Organize screens/components by feature. Use the current Huddle stage and typed-event flow; do not restore the removed starter Navigation 3 application.

## Responsibility boundaries

- Screens accept immutable UI state and typed events. An entry overload may collect a ViewModel with lifecycle awareness and adapt permissions.
- Required state/event inputs precede `modifier: Modifier = Modifier`.
- `HuddleViewModel` owns lifecycle and navigation, delegates the retained drawing queue to `HuddleStrokeController` and rich editing effects to `HuddleCanvasRuntime`, and closes its native owner.
- `CanvasEditorController` maps gestures and tools to deterministic intents. It owns no database, picker or transport.
- Composables render and emit events; platform IO and canonical authority stay outside composition.
- Split cohesive collaborators when responsibilities diverge. Do not expose private mutable state or create generic frameworks simply to shorten files.

Use sealed events and meaningful defaults. Expose read-only state. Use named arguments for ambiguous primitive/Boolean/repeated nullable inputs. Unit-returning composables use PascalCase; value-returning composable helpers use lower camel case. Use `androidx.compose.ui.tooling.preview.Preview`.

## UI policy

Follow `AiGuidelines/project/ui_ux.md` and `MobileApp/CANVAS.md`. Use local resource strings, the Orbital palette, real identities and honest empty states. Enabled interactive desktop controls use the hand pointer; disabled controls retain the normal pointer. Keep state understandable without motion/color alone. Pause animation with lifecycle, respect reduced motion and avoid per-frame recomposition of whole screens.

Provide readable labels, semantics, keyboard/back handling, appropriate touch targets and scrolling for short screens/keyboards. Avoid routine connectivity badges. Preserve foreground/lazy Bluetooth permission behavior. No account, cloud, paywall, quiz, analytics or notification setup is part of presentation.

## Verification

Pure state/event overloads support headless behavior tests and previews. After UI changes, record and inspect actual phone/desktop PNGs using the repo workflow. A passing compiler or screenshot generator alone does not establish appearance, accessibility, native permissions or physical radio behavior. Keep preview fixtures isolated from production peers and persistence.
