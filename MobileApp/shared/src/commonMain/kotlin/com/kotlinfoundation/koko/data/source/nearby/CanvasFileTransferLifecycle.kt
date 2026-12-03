package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus

/** Reconnect keeps bytes only for the same admitted identity and document generation. */
internal class CanvasFileTransferLifecycle(
    private val session: CanvasFileTransferSession,
    private val requests: CanvasFileRequests,
) {
    suspend fun disconnected(
        endpoint: String,
        revoked: Boolean,
    ) {
        if (revoked && !session.context().isHost && endpoint == session.context().hostEndpoint) session.persistence.revoke()
        val peerId = session.context().peerId(endpoint)
        session.chunks.forget(endpoint)
        session.deferred.entries.removeAll { it.value.endpoint == endpoint || (revoked && it.value.peerId == peerId) }
        disconnectIncoming(endpoint, peerId, revoked)
        disconnectOutgoing(endpoint, peerId, revoked)
        if (!session.context().isHost && endpoint == session.context().hostEndpoint) disconnectHost(revoked)
    }

    private fun disconnectIncoming(
        endpoint: String,
        peerId: String?,
        revoked: Boolean,
    ) {
        session.incoming.values.filter { it.endpoint == endpoint || (revoked && it.peerId == peerId) }.toList().forEach { file ->
            if (revoked) {
                session.retire(file.transferId, file.peerId)
                session.incoming.remove(file.manifest.assetId)
                session.requests.remove(file.manifest.assetId)
                session.progress(file, CanvasAssetTransferStatus.FAILED, "This participant left the huddle.")
            } else {
                file.endpoint = null
                file.lastActivityMillis = session.nowMillis()
                session.progress(file, CanvasAssetTransferStatus.PAUSED)
            }
        }
    }

    private fun disconnectOutgoing(
        endpoint: String,
        peerId: String?,
        revoked: Boolean,
    ) {
        session.outgoing.entries.filter { it.endpoint == endpoint || (revoked && it.peerId == peerId) }.forEach {
            if (it.upload && !revoked) {
                it.endpoint = null
                it.lastActivityMillis = session.nowMillis()
            } else {
                session.outgoing.remove(it)
            }
        }
    }

    private fun disconnectHost(revoked: Boolean) {
        session.awaitingSnapshot = true
        if (revoked) {
            session.requests.clear()
            session.state.value = session.state.value.copy(assetTransfers = emptyMap())
        } else {
            val all =
                session.state.value.assetTransfers.mapValues { (_, value) ->
                    if (value.status == CanvasAssetTransferStatus.RECEIVING) {
                        value.copy(status = CanvasAssetTransferStatus.PAUSED)
                    } else {
                        value
                    }
                }
            session.state.value = session.state.value.copy(assetTransfers = all)
        }
    }

    suspend fun synchronize(
        freshSnapshot: Boolean,
        reconnecting: Boolean,
    ) {
        if (reconnecting) session.awaitingSnapshot = true
        val generation = session.context().generation
        val ids = session.state.value.document.assetIds
        pruneIncoming(generation, ids)
        pruneQueuedTransfers(generation, ids)
        session.persistence.synchronize(freshSnapshot)
        session.state.value =
            session.state.value.copy(
                availableFileIds =
                    session.state.value.availableFileIds
                        .intersect(ids),
                assetTransfers =
                    session.state.value.assetTransfers
                        .filterKeys { it in ids || it in session.incoming },
            )
        if (freshSnapshot && session.awaitingSnapshot) {
            session.awaitingSnapshot = false
            requests.resume()
        }
    }

    private fun pruneIncoming(
        generation: Long,
        ids: Set<String>,
    ) {
        val context = session.context()
        session.incoming.values
            .filter {
                it.generation != generation ||
                    (!context.isHost && (it.manifest.assetId !in ids || it.peerId != context.hostProfileId))
            }.toList()
            .forEach { session.incoming.remove(it.manifest.assetId) }
    }

    private fun pruneQueuedTransfers(
        generation: Long,
        ids: Set<String>,
    ) {
        session.requests.values
            .filter {
                it.generation != generation || it.assetId !in ids || it.peerId != session.context().hostProfileId
            }.toList()
            .forEach { session.requests.remove(it.assetId) }
        session.outgoing.entries
            .filter { it.generation != generation || (!it.upload && it.asset.id !in ids) }
            .forEach { session.outgoing.remove(it) }
        session.deferred.entries.removeAll { it.value.packet.generation != generation || it.value.packet.assetId !in ids }
    }

    fun tick() {
        val now = session.nowMillis()
        session.incoming.values.filter { now - it.lastActivityMillis >= FILE_IDLE_TIMEOUT_MILLIS }.toList().forEach { file ->
            if (file.checkpointId != null) {
                file.endpoint = null
                file.lastActivityMillis = now
                session.progress(
                    file,
                    CanvasAssetTransferStatus.PAUSED,
                    "The file download paused. Retry or rejoin the huddle to continue.",
                )
            } else {
                session.retire(file.transferId, file.peerId)
                session.incoming.remove(file.manifest.assetId)
                session.requests.remove(file.manifest.assetId)
                session.progress(file, CanvasAssetTransferStatus.FAILED, "The file transfer expired. Retry to start again.")
            }
        }
        session.requests.values
            .filter { it.assetId !in session.incoming && now - it.lastActivityMillis >= FILE_IDLE_TIMEOUT_MILLIS }
            .toList()
            .forEach {
                session.requests.remove(it.assetId)
                session.state.value.assetTransfers[it.assetId]?.let { progress ->
                    session.publish(
                        progress.copy(status = CanvasAssetTransferStatus.FAILED, error = "The file request expired. Retry to start again."),
                    )
                }
            }
        session.outgoing.entries
            .filter { now - it.lastActivityMillis >= FILE_IDLE_TIMEOUT_MILLIS }
            .forEach { session.outgoing.remove(it) }
        session.deferred.entries.removeAll { now - it.value.lastActivityMillis >= FILE_IDLE_TIMEOUT_MILLIS }
    }

    suspend fun cancel(id: String) {
        session.persistence.cancel(id)
        val intent = session.requests.remove(id)
        session.state.value =
            session.state.value.copy(
                assetTransfers = session.state.value.assetTransfers - id,
                error =
                    session.state.value.error
                        .takeUnless { it == UNAVAILABLE_MEDIA_MESSAGE },
            )
        if (intent != null) cancelSource(intent)
        session.persistence.synchronize(advance = true)
    }

    private suspend fun cancelSource(intent: CanvasFileTransferSession.DownloadIntent) {
        val id = intent.assetId
        val file = session.incoming[id]?.takeIf { it.peerId == intent.peerId && it.generation == intent.generation }
        if (file != null) session.incoming.remove(id)
        session.retire(intent.transferId, intent.peerId)
        file?.let { session.retire(it.transferId, it.peerId) }
        val endpoint = file?.endpoint ?: session.context().hostEndpoint
        if (endpoint != null && session.context().isAllowed(endpoint) && !session.awaitingSnapshot) {
            session.send(endpoint, CanvasFileCancelRequest(session.context().activityId, intent.transferId, id, intent.generation))
        }
    }
}

private const val FILE_IDLE_TIMEOUT_MILLIS = 120_000L
