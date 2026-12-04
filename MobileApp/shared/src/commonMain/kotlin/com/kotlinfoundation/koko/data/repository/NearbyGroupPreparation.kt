package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityAnswerRequest
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Offers a fresh studio without exposing it as admitted until its initial delivery succeeds. */
internal class NearbyGroupPreparation(
    private val operations: Mutex,
    private val operationRunner: NearbyOperationRunner,
    private val groupStart: NearbyGroupStart,
    private val ownProfile: () -> PeerProfile,
    private val publishPeople: () -> Unit,
    private val hasDiscovery: () -> Boolean,
    private val isIdle: () -> Boolean,
    private val hasPendingInvites: () -> Boolean,
    private val requireHistoryCapacity: suspend () -> Unit,
    private val promote: (NearbyHostedActivity) -> Unit,
    private val publishHosted: suspend () -> Unit,
    private val receiveAnswer: suspend (String, ActivityAnswerRequest) -> Unit,
    private val clearError: () -> Unit,
) {
    var activity: NearbyHostedActivity? = null
        private set
    private val preparingAnswers = linkedMapOf<String, Pair<String, ActivityAnswerRequest>>()

    fun deferAnswer(
        endpoint: String,
        answer: ActivityAnswerRequest,
    ) {
        if (answer.id !in preparingAnswers) preparingAnswers[answer.id] = endpoint to answer
    }

    /** Starts a fresh group from a blank/saved board; earlier activity credentials never carry over. */
    suspend fun start(
        profileIds: Set<String>,
        initialDocument: CanvasDocument? = null,
    ): Result<Unit> {
        var staged: NearbyHostedActivity? = null
        try {
            return operationRunner.operation(awaitDelivery = true, afterDelivery = {
                val activity = requireNotNull(staged)
                check(this@NearbyGroupPreparation.activity === activity) { "This group preparation changed." }
                promote(activity)
                this@NearbyGroupPreparation.activity = null
                publishHosted()
                val answers = preparingAnswers.values.toList()
                preparingAnswers.clear()
                answers.forEach { (endpoint, answer) -> receiveAnswer(endpoint, answer) }
                clearError()
            }) {
                require(hasDiscovery()) {
                    "Start nearby discovery before creating a huddle."
                }
                require(isIdle() && activity == null) {
                    "Leave the current huddle before starting another."
                }
                require(!hasPendingInvites()) {
                    "Finish the pending invitations before starting another huddle."
                }
                requireHistoryCapacity()
                groupStart.start(ownProfile(), profileIds, initialDocument) { activity ->
                    staged = activity
                    this@NearbyGroupPreparation.activity = activity
                }
            }
        } finally {
            withContext(NonCancellable) {
                operations.withLock {
                    staged?.takeIf { activity === it }?.let { activity ->
                        this@NearbyGroupPreparation.activity = null
                        preparingAnswers.clear()
                        groupStart.rollback(activity.id)
                        publishPeople()
                    }
                }
            }
        }
    }
}
