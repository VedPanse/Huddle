package com.kotlinfoundation.koko.domain.model

import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId

/** Durable public acceptor state. Native endpoints and admission credentials remain process-local. */
data class CanvasRecoveryCheckpoint(
    val id: String,
    val ownerProfileId: String,
    val configurationJson: String,
    val configurationSha256: String,
    val promisedRound: Long,
    val promisedCandidateId: String,
    val acceptedRound: Long,
    val acceptedCandidateId: String,
    val acceptedSequence: Long,
    val acceptedValueJson: String,
    val acceptedValueSha256: String,
    val committedSequence: Long = -1,
    val committedValueJson: String = "",
    val committedValueSha256: String = "",
    val status: CanvasRecoveryStatus = CanvasRecoveryStatus.FORMING,
    val updatedAtEpochMillis: Long,
) {
    init {
        listOf(id, ownerProfileId, promisedCandidateId, acceptedCandidateId).forEach(::requireValidDrawingId)
        require(promisedRound >= 0 && acceptedRound >= 0 && acceptedSequence >= 0)
        require(promisedRound >= acceptedRound)
        if (promisedRound == acceptedRound) require(promisedCandidateId >= acceptedCandidateId)
        require(committedSequence in -1..acceptedSequence)
        require(
            configurationJson.isNotBlank() && configurationJson.encodeToByteArray().size <= CanvasRecoveryLimits.MAX_CONFIGURATION_BYTES,
        )
        requireRecoveryDigest(configurationSha256)
        val compacted = status in COMPACTABLE_RECOVERY_STATUSES && acceptedValueJson.isEmpty()
        if (compacted) requireRecoveryDigest(acceptedValueSha256) else requireRecoveryValue(acceptedValueJson, acceptedValueSha256)
        if (committedSequence < 0) {
            require(committedValueJson.isEmpty() && committedValueSha256.isEmpty())
        } else {
            if (compacted) {
                require(committedValueJson.isEmpty())
                requireRecoveryDigest(committedValueSha256)
            } else {
                requireRecoveryValue(committedValueJson, committedValueSha256)
            }
        }
        require(updatedAtEpochMillis >= 0)
    }
}

/** Terminal markers cannot be cleared by a restart, a duplicate packet, or a newer public profile. */
enum class CanvasRecoveryStatus { FORMING, ACTIVE, FENCED, TERMINAL, LEFT, HANDOFF_COMMITTED }

object CanvasRecoveryLimits {
    const val MAX_CONFIGURATION_BYTES = 16 * 1024
    const val MAX_VALUE_BYTES = 8 * 1024 * 1024 + 64 * 1024
    const val MAX_GROUPS = 64
}

private fun requireRecoveryValue(
    json: String,
    digest: String,
) {
    require(json.isNotBlank() && json.encodeToByteArray().size <= CanvasRecoveryLimits.MAX_VALUE_BYTES)
    requireRecoveryDigest(digest)
}

private fun requireRecoveryDigest(value: String) {
    require(value.length == CanvasAssetLimits.SHA256_HEX_LENGTH && value.all { it in '0'..'9' || it in 'a'..'f' }) {
        "Invalid recovery checkpoint digest."
    }
}

private val COMPACTABLE_RECOVERY_STATUSES =
    setOf(CanvasRecoveryStatus.TERMINAL, CanvasRecoveryStatus.LEFT, CanvasRecoveryStatus.HANDOFF_COMMITTED)
