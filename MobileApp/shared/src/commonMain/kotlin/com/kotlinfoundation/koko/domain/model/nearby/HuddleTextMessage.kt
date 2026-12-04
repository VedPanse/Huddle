package com.kotlinfoundation.koko.domain.model.nearby

/** An ephemeral message attributed by the current host to its admitted sender. */
data class HuddleTextMessage(
    val id: String,
    val authorId: String,
    val authorName: String,
    val text: String,
) {
    companion object {
        const val MAX_LENGTH = 500
        internal const val HISTORY_LIMIT = 64
    }
}
