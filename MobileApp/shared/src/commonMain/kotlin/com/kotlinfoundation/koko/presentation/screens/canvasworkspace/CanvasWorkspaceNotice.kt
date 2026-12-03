package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import androidx.compose.runtime.Composable

/** Lifecycle-owned feedback shares the editor's lower overlay without changing the canvas geometry. */
class CanvasWorkspaceNotice(
    val isVisible: Boolean,
    val content: @Composable () -> Unit,
)
