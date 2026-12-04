package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Clears only the most recent native failure after matching recovery evidence, under repository ownership. */
internal class NearbyDiscoveryErrors(
    private val people: MutableStateFlow<NearbyPeopleState>,
) {
    private var failure: NearbyTransportEvent.Failure? = null

    fun record(event: NearbyTransportEvent.Failure) {
        val bounded = event.copy(message = event.message.take(200))
        failure = bounded
        people.update { it.copy(error = bounded.message) }
    }

    fun discoveryReady() = recover(null)

    fun peerReady(endpoint: String) = recover(endpoint)

    /** An unrelated operation error supersedes the native failure even if its text happens to match. */
    fun supersede() {
        failure = null
    }

    private fun recover(endpoint: String?) {
        val pending = failure ?: return
        if (pending.endpointId != endpoint) return
        people.update { if (it.error == pending.message) it.copy(error = null) else it }
        failure = null
    }
}
