#!/usr/bin/env bash
# Scaffold Screen + UiState/events + ViewModel and register the ViewModel in Huddle DI.
# Run sequentially: every invocation updates the shared root/Di.kt insertion marker.
# Existing feature files are preserved; HuddleStage/event integration is explicit follow-up work.
# Usage: ./scripts/generate_screen.sh FeatureName
set -euo pipefail

SCREEN_INPUT="${1:-}"
if [[ $# -ne 1 || ! "$SCREEN_INPUT" =~ ^[A-Za-z][A-Za-z0-9]*$ ]]; then
  echo 'Usage: ./scripts/generate_screen.sh FeatureName (letters and digits, starting with a letter)' >&2
  exit 2
fi
if ! command -v python3 >/dev/null 2>&1; then
  echo 'Screen scaffolding requires python3.' >&2
  exit 1
fi

python3 - "${BASH_SOURCE[0]}" "$SCREEN_INPUT" <<'PY'
from pathlib import Path
import re
import sys

app_directory = Path(sys.argv[1]).resolve().parent.parent
screen_base = sys.argv[2][0].upper() + sys.argv[2][1:]
if screen_base.lower() in {
    "as", "break", "class", "continue", "do", "else", "false", "for", "fun", "if", "in",
    "interface", "is", "null", "object", "package", "return", "super", "this", "throw", "true",
    "try", "typealias", "typeof", "val", "var", "when", "while",
}:
    sys.exit("Choose a feature name that is not a Kotlin keyword.")
base_package = "com.kotlinfoundation.koko"
base_directory = app_directory / "shared/src/commonMain/kotlin" / base_package.replace(".", "/")
feature_package = f"{base_package}.presentation.screens.{screen_base.lower()}"
feature_directory = base_directory / "presentation/screens" / screen_base.lower()
state_class = f"{screen_base}UiState"
event_class = f"{screen_base}UiEvent"
view_model_class = f"{screen_base}ViewModel"
screen_class = f"{screen_base}Screen"
di_file = base_directory / "root/Di.kt"
marker = "// Add new view models below"

# Validate shared wiring before creating any files, so missing markers cannot leave a partial scaffold.
if not di_file.is_file():
    sys.exit(f"Cannot scaffold a screen: {di_file} is missing.")
di_source = di_file.read_text()
marker_lines = [line for line in di_source.splitlines() if line.strip().startswith(marker)]
if len(marker_lines) != 1:
    sys.exit(f"Cannot scaffold a screen: {di_file} must contain exactly one '{marker}' marker inside its Koin module.")


def add_import(source, qualified_name):
    statement = f"import {qualified_name}"
    lines = source.splitlines()
    if statement in lines:
        return source
    imports = [index for index, line in enumerate(lines) if line.startswith("import ")]
    if imports:
        index = next((index for index in imports if lines[index] > statement), imports[-1] + 1)
        lines.insert(index, statement)
    else:
        package_index = next((index for index, line in enumerate(lines) if line.startswith("package ")), None)
        if package_index is None:
            sys.exit(f"Cannot update {di_file}: Kotlin package declaration is missing.")
        lines[package_index + 1:package_index + 1] = ["", statement]
    return "\n".join(lines) + "\n"


# Recognize both the generated binding and a manually customized constructor registration.
registered = re.search(rf"\bviewModelOf\s*\(\s*::{view_model_class}\s*\)|\b{view_model_class}\s*\(", di_source) is not None
updated_di = add_import(di_source, f"{feature_package}.{view_model_class}")
if not registered:
    updated_di = add_import(updated_di, "org.koin.core.module.dsl.viewModelOf")
    lines = updated_di.splitlines()
    marker_index = next(index for index, line in enumerate(lines) if line.strip().startswith(marker))
    indentation = lines[marker_index][:len(lines[marker_index]) - len(lines[marker_index].lstrip())]
    lines.insert(marker_index, f"{indentation}viewModelOf(::{view_model_class})")
    updated_di = "\n".join(lines) + "\n"

files = {
    f"{state_class}.kt": f'''package {feature_package}

/** Immutable rendering inputs; tool, camera, and edit drafts belong to their owning feature. */
data class {state_class}(
    val isLoading: Boolean = false,
    val error: String? = null,
)

sealed interface {event_class} {{
    data object DismissError : {event_class}
}}
''',
    f"{view_model_class}.kt": f'''package {feature_package}

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class {view_model_class} : ViewModel() {{
    private val mutableUiState = MutableStateFlow({state_class}())
    val uiState: StateFlow<{state_class}> = mutableUiState.asStateFlow()

    fun onUiEvent(event: {event_class}) {{
        when (event) {{
            {event_class}.DismissError -> mutableUiState.update {{ it.copy(error = null) }}
        }}
    }}
}}
''',
    f"{screen_class}.kt": f'''package {feature_package}

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun {screen_class}(
    viewModel: {view_model_class},
    modifier: Modifier = Modifier,
) {{
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    {screen_class}(uiState = uiState, onUiEvent = viewModel::onUiEvent, modifier = modifier)
}}

/** Pure UI: render state and forward user input; repositories and editor logic stay with the owner. */
@Composable
fun {screen_class}(
    uiState: {state_class},
    onUiEvent: ({event_class}) -> Unit,
    modifier: Modifier = Modifier,
) {{
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {{
        if (uiState.isLoading) CircularProgressIndicator()
        uiState.error?.let {{ Text(it) }}
        // Implement the feature's controls here and forward their actions through onUiEvent.
    }}
}}
''',
}

feature_directory.mkdir(parents=True, exist_ok=True)
for name, content in files.items():
    destination = feature_directory / name
    if destination.exists():
        print(f"Preserved existing: {destination.relative_to(app_directory)}")
    else:
        destination.write_text(content)
        print(f"Created: {destination.relative_to(app_directory)}")
if updated_di != di_source:
    di_file.write_text(updated_di)
    print(f"Updated: {di_file.relative_to(app_directory)}")
else:
    print("Preserved existing DI registration.")
print(f"Scaffolded {screen_base}. Integrate its pure screen with HuddleStage/HuddleUiEvent before considering the feature complete.")
PY
