package com.kotlinfoundation.koko.domain.model.drawing

/** The admitted identity attached to every contribution in a room. */
data class Participant(
    val id: String,
    val name: String,
) {
    init {
        requireValidDrawingId(id)
        require(name.isNotBlank() && name.length <= DrawingLimits.MAX_NAME_LENGTH) {
            "A participant name must have between 1 and ${DrawingLimits.MAX_NAME_LENGTH} characters."
        }
        require(name.none { it < ' ' || it == '\u007f' }) {
            "Participant names cannot contain control characters."
        }
    }
}
