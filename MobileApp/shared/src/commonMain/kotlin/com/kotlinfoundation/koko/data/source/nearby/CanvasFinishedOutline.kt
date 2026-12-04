package com.kotlinfoundation.koko.data.source.nearby

internal val NearbyMessage.scopedInk: CanvasInkEnvelope?
    get() =
        when (this) {
            is CanvasPreviewRequest -> ink
            is CanvasPreviewResponse -> ink
            else -> null
        }

internal fun CanvasInkEnvelope.sameGesture(other: CanvasInkEnvelope): Boolean =
    scope == other.scope && gestureId == other.gestureId && gestureOrdinal == other.gestureOrdinal

internal val CanvasInkEnvelope.replaceable: Boolean get() = phase == "update" && finishSequence == null

/** Pack a pending final sample with its original FINISHED fence. No geometry or sequence is synthesized. */
internal fun NearbyMessage.withFinishedOutline(update: NearbyMessage): NearbyMessage? {
    val combined = finishedEnvelope(update) ?: return null
    return when {
        this is CanvasPreviewRequest && update is CanvasPreviewRequest -> pairRequest(update, combined)
        this is CanvasPreviewResponse && update is CanvasPreviewResponse -> pairResponse(update, combined)
        else -> null
    }
}

private fun NearbyMessage.finishedEnvelope(update: NearbyMessage): CanvasInkEnvelope? {
    val end = scopedInk
    val sample = update.scopedInk
    return if (end != null && sample != null && end.canFinish(sample)) sample.copy(finishSequence = end.sequence) else null
}

private fun CanvasInkEnvelope.canFinish(sample: CanvasInkEnvelope): Boolean {
    val end = this
    val canPair = end.phase == "finished" && end.finishSequence == null
    val unsealedUpdate = sample.phase == "update" && sample.finishSequence == null
    val sameEmission = sample.sameGesture(end) && sample.sequence in 1..end.sequence
    return canPair && unsealedUpdate && sameEmission
}

private fun CanvasPreviewRequest.pairRequest(
    update: CanvasPreviewRequest,
    combined: CanvasInkEnvelope,
): CanvasPreviewRequest? {
    val sameDestination = activityId == update.activityId && gameId == update.gameId
    val hasOutline = element == null && update.element != null
    return update.copy(ink = combined).takeIf { sameDestination && hasOutline }
}

private fun CanvasPreviewResponse.pairResponse(
    update: CanvasPreviewResponse,
    combined: CanvasInkEnvelope,
): CanvasPreviewResponse? {
    val sameDestination = personId == update.personId && activityId == update.activityId && gameId == update.gameId
    val hasOutline = element == null && update.element != null
    return update.copy(ink = combined).takeIf { sameDestination && hasOutline }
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

        else -> {
            error("Unexpected ink packet.")
        }
    }
}
