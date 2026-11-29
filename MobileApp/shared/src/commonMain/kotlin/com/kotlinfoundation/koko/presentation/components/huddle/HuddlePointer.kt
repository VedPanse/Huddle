package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon

/** Enabled pointer actions advertise a hand; disabled controls retain the normal cursor. */
fun Modifier.huddlePointer(enabled: Boolean = true): Modifier =
    pointerHoverIcon(
        if (enabled) PointerIcon.Hand else PointerIcon.Default,
    )
