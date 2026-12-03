package com.kotlinfoundation.koko.data.repository

import kotlinx.coroutines.sync.withLock

/** A terminal promise is compacted only after its full public document survives an exact archive readback. */
internal suspend fun NearbyCrashRecovery.sealTerminal(context: NearbyCrashRecoveryContext) {
    val value =
        operations.withLock {
            require(context.value?.terminal != null)
            requireNotNull(context.value)
        }
    if (!context.terminalArchived) {
        binding.archive(value.document, context.configuration.members, value.ancestors, value.documentHostProfileId)
        val hash = operations.withLock { requireNotNull(context.row).acceptedValueSha256 }
        checkpoints.compact(context.configuration.groupId, hash).getOrThrow()
        operations.withLock { context.terminalArchived = true }
    }
}
