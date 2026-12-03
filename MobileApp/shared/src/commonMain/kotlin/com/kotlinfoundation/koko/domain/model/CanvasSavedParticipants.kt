package com.kotlinfoundation.koko.domain.model

/** Accepted archives retain former collaborators across roster changes; current profile names take precedence. */
internal fun CanvasSavedWork.withHistoricalParticipants(previous: CanvasSavedWork?): CanvasSavedWork {
    if (kind != CanvasSavedWorkKind.HUDDLE || previous?.kind != CanvasSavedWorkKind.HUDDLE) return this
    require(id == previous.id && ownerId == previous.ownerId) { "Historical participants belong to another saved canvas." }
    val people = (participants + previous.participants).distinctBy { it.id }.take(SavedWorkLimits.MAX_PARTICIPANTS)
    return copy(participants = people)
}
