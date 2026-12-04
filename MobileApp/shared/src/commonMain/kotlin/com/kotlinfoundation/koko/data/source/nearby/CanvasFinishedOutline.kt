package com.kotlinfoundation.koko.data.source.nearby

internal val NearbyMessage.scopedInk: CanvasInkEnvelope?
    get() = when (this) {
        is CanvasPreviewRequest -> ink
        is CanvasPreviewResponse -> ink
        else -> null
    }

internal fun CanvasInkEnvelope.sameGesture(other: CanvasInkEnvelope): Boolean =
    scope == other.scope && gestureId == other.gestureId && gestureOrdinal == other.gestureOrdinal

internal val CanvasInkEnvelope.replaceable: Boolean get() = phase == "update" && finishSequence == null

/** Pack a pending final sample with its original FINISHED fence. No geometry or sequence is synthesized. */
internal fun NearbyMessage.withFinishedOutline(update: NearbyMessage): NearbyMessage? {
    val end = scopedInk ?: return null
    val sample = update.scopedInk ?: return null
    if (end.phase != "finished" || end.finishSequence != null || sample.phase != "update" || sample.finishSequence != null ||
        !sample.sameGesture(end) ||
        sample.sequence !in 1..end.sequence
    ) return null
    val combined = sample.copy(finishSequence = end.sequence)
    return when {
        this is CanvasPreviewRequest && update is CanvasPreviewRequest &&
            activityId == update.activityId && gameId == update.gameId && element == null && update.element != null ->
            update.copy(ink = combined)
        this is CanvasPreviewResponse && update is CanvasPreviewResponse && personId == update.personId &&
            activityId == update.activityId && gameId == update.gameId && element == null && update.element != null ->
            update.copy(ink = combined)
        else -> null
    }
}

/** Both events enter the ordinary admission and gesture lifecycle checks in wire order under the receive lock. */
internal inline fun CanvasWireMessage.dispatchCanvasFrames(dispatch: (CanvasWireMessage) -> Unit) {
    val info = scopedInk
    val finish = info?.finishSequence
    if (info == null || finish == null) {
        dispatch(this)
        return
    }
    require(info.phase == "update" && info.sequence in 1..finish)
    val update = info.copy(finishSequence = null)
    val terminal = update.copy(sequence = finish, phase = "finished")
    when (this) {
        is CanvasPreviewRequest -> {
            require(element != null)
            dispatch(copy(ink = update))
            dispatch(copy(element = null, ink = terminal))
        }
        is CanvasPreviewResponse -> {
            require(element != null)
            dispatch(copy(ink = update))
            dispatch(copy(element = null, ink = terminal))
        }
        else -> error("Unexpected ink packet.")
    }
}
