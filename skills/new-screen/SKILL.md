---
name: new-screen
description: Scaffold a new Huddle feature screen with immutable UI state, typed events, a pure Compose overload, and ViewModel registration. Use when adding a screen or page; use existing components for changes within an existing screen.
---

# Add a Huddle screen

Read the current project requirements and the nearest `AGENTS.md`, then run from `MobileApp/`:

```bash
./scripts/generate_screen.sh FeatureName
```

Run scaffold scripts sequentially because they update the same DI file. Implementation may run in parallel when each agent owns different feature files; shared DI, resources, and Huddle routing remain with the orchestrator.

The script preserves existing files and creates:

- `presentation/screens/featurename/FeatureNameScreen.kt`: a ViewModel adapter and the pure `FeatureNameScreen(uiState, onUiEvent, modifier)` overload.
- `FeatureNameUiState.kt`: immutable rendering inputs and typed `FeatureNameUiEvent` actions.
- `FeatureNameViewModel.kt`: the feature state owner, registered with `viewModelOf` in `root/Di.kt`.

The DI insertion point is `// Add new view models below`. Keep exactly one marker inside the Koin module. The script checks it before creating files, supports repeated runs, and leaves customized feature files intact. It requires Python 3.

## Integrate with the app

Huddle renders from `HuddleStage` through `HuddleScreen`; it has no starter Navigation 3 route graph. Do not recreate `Routes.kt`, `AppNavigation.kt`, starter tabs, or an onboarding flow to add a feature.

Choose the state owner that matches the feature:

- A screen participating in the current room/editor session should expose its immutable state and typed events through `HuddleUiState`/`HuddleUiEvent`. Let `HuddleViewModel` coordinate the feature's controller and repositories; have the corresponding `HuddleStage` branch render the pure screen. Remove the generated standalone ViewModel, its adapter overload, and DI binding if they are unused.
- An independent screen can use its generated ViewModel adapter from the relevant Huddle stage. Inject real dependencies through the ViewModel constructor and update its DI binding when constructor parameters cannot be inferred.

Keep rendering and input forwarding in composables. Put validation, editor reducers, effects, and repository orchestration in the owning ViewModel or a feature controller. Keep feature-specific helper components/controllers under `presentation/components/<feature>/`, with rendering contracts beside the feature's UI state. Do not scatter feature logic into shared utilities or move network/persistence work into the pure screen.

Implement real controls and their state transitions before marking the feature complete. Put product copy in Compose resources; the generated loading/error rendering is scaffolding, not finished product UI. Define Back/close behavior and preserve the room session when the flow requires it.

Verify meaningful behavior using the pure overload and the [verify-ui](../verify-ui/SKILL.md) workflow. Add focused desktop/phone previews with `androidx.compose.ui.tooling.preview.Preview`, inspect the rendered output, and run the scoped [quality gates](../run-quality-gates/SKILL.md) through the orchestrator after integration. Subagents do not run Gradle.
