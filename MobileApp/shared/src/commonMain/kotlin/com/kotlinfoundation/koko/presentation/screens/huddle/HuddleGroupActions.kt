package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupUiEvent

/** Group events are routed by the existing Huddle owner rather than a second session ViewModel. */
internal fun HuddleGroupUiEvent.isStartAction(): Boolean {
    val startsNewHuddle = this == HuddleGroupUiEvent.StartNew
    return startsNewHuddle || this is HuddleGroupUiEvent.Restart
}
