package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPersonUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import kotlinx.coroutines.channels.Channel
import kotlin.time.Clock

/** Interactive in-memory fixture. Simulated selections never start discovery or write local data. */
@Composable
fun HuddleNearbyDemo(
    showProfileOnLaunch: Boolean = false,
    onState: (HuddleUiState) -> Unit = {},
) {
    var state by remember { mutableStateOf(nearbyDemoState().copy(isEditingProfile = showProfileOnLaunch)) }
    var document by remember { mutableStateOf(CanvasDocument(id = "demo-canvas")) }
    var authority by remember { mutableStateOf(CanvasHost("demo-self", document, setOf("demo-self"))) }
    val effects = remember { Channel<CanvasWorkspaceEffect>(256) }
    val editor = remember { CanvasEditorController { effect -> effects.trySend(effect) } }
    val workspace by editor.uiState.collectAsStateWithLifecycle()
    SideEffect { onState(state.copy(workspace = workspace)) }
    val profile = state.nearby?.profile
    LaunchedEffect(document, state.isConnected, profile) {
        editor.updateShared(
            CanvasWorkspaceSharedState(
                document = document,
                userId = "demo-self",
                people =
                    listOf(
                        CanvasPersonUiState("demo-self", profile?.displayName ?: "Ved", profile?.orbColor ?: state.profileOrbColor),
                    ),
                canUndo = authority.canUndo("demo-self"),
                canRedo = authority.canRedo("demo-self"),
                isConnected = state.isConnected,
                isHost = true,
            ),
        )
    }
    LaunchedEffect(editor) {
        for (effect in effects) {
            when (effect) {
                is CanvasWorkspaceEffect.Commit -> {
                    applyDemoEdit(authority, document, effect.command)
                        .onSuccess { document = it }
                        .onFailure { editor.reportError(it.message ?: "This demo edit could not be applied.") }
                }

                CanvasWorkspaceEffect.Leave -> {
                    state = state.withNearbyDemoEvent(HuddleUiEvent.Leave)
                    document = CanvasDocument(id = "demo-canvas")
                    authority = CanvasHost("demo-self", document, setOf("demo-self"))
                }

                CanvasWorkspaceEffect.OpenHistory -> {
                    state = state.withNearbyDemoEvent(HuddleUiEvent.OpenNearby)
                }

                is CanvasWorkspaceEffect.InkPreview, is CanvasWorkspaceEffect.PresenceChanged -> {}

                else -> {
                    editor.reportError(
                        "This visual demo keeps work in memory. Use Huddle to save, import, export, or play with admitted people.",
                    )
                }
            }
        }
    }
    HuddleScreen(
        uiState = state.copy(workspace = workspace),
        onUiEvent = { event ->
            if (event is HuddleUiEvent.Workspace) editor.onUiEvent(event.event) else state = state.withNearbyDemoEvent(event)
        },
    )
}

private fun applyDemoEdit(
    authority: CanvasHost,
    document: CanvasDocument,
    command: CanvasCommand,
): Result<CanvasDocument> =
    runCatching {
        authority.apply(
            CanvasOperation(uuid4().toString(), document.generation, command),
            "demo-self",
            Clock.System.now().toEpochMilliseconds(),
        )
    }

@Preview(device = "spec:width=1200dp,height=840dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleNearbyInteractivePreview() = HuddleNearbyDemo()
