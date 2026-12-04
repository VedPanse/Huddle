package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.authorizeRead
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyRecoveryPublicationRaceTest {
    @Test
    fun `timer and automatic photo read cannot campaign between durable commit and canonical publication`() =
        runTest {
            val fixture = RecoveryPublicationFixture(this)
            val release = CompletableDeferred<Unit>()
            try {
                fixture.open()
                val edit = fixture.photoEdit()
                val previousBallot = fixture.context.promisedBallot
                val publication =
                    async {
                        fixture.recovery.replicateAndPublish(edit) {
                            release.await()
                            fixture.publish(edit)
                        }
                    }
                runCurrent()
                assertEquals(edit.next, fixture.context.value?.document)
                assertEquals(edit.previous, fixture.document)
                val read = async { fixture.recovery.authorizeRead("host") }

                advanceTimeBy(2_100)
                runCurrent()

                assertFalse(read.isCompleted)
                assertTrue(fixture.context.publishing)
                assertFalse(fixture.context.needsRepair)
                assertNull(fixture.context.election)
                assertEquals(previousBallot, fixture.context.promisedBallot)
                release.complete(Unit)
                runCurrent()
                assertTrue(publication.await().accepted)
                assertEquals(edit.next.id, read.await().activityId)
                assertEquals(edit.next, fixture.document)
                assertEquals(previousBallot, fixture.context.promisedBallot)
                assertTrue(fixture.ready)
                assertTrue(fixture.errors.isEmpty())
            } finally {
                release.complete(Unit)
                fixture.close()
            }
        }

    @Test
    fun `queued repair rechecks suspicion after drain instead of fencing a completed publication`() =
        runTest {
            val fixture = RecoveryPublicationFixture(this)
            try {
                fixture.open()
                val edit = fixture.photoEdit()
                fixture.recovery.replicate(edit)
                val previousBallot = fixture.context.promisedBallot
                fixture.allowPause = CompletableDeferred()
                fixture.operations.withLock { fixture.recovery.election.tick() }
                runCurrent()
                assertTrue(fixture.pauseEntered.isCompleted)
                assertFalse(fixture.ready)

                fixture.publish(edit)
                assertNotNull(fixture.allowPause).complete(Unit)
                runCurrent()

                assertEquals(previousBallot, fixture.context.promisedBallot)
                assertNull(fixture.context.election)
                assertFalse(fixture.context.needsRepair)
                assertTrue(fixture.ready)
                assertTrue(fixture.errors.isEmpty())
            } finally {
                fixture.close()
            }
        }

    @Test
    fun `failed canonical publication remains durable and eligible for repair after publication guard exits`() =
        runTest {
            val fixture = RecoveryPublicationFixture(this)
            try {
                fixture.open()
                val edit = fixture.photoEdit()
                val failure =
                    runCatching {
                        fixture.recovery.replicateAndPublish(edit) { error("Canonical publication interrupted") }
                    }.exceptionOrNull()

                assertIs<IllegalStateException>(failure)
                assertFalse(fixture.context.publishing)
                assertTrue(fixture.context.needsRepair)
                assertFalse(fixture.ready)
                assertEquals(edit.previous, fixture.document)
                assertEquals(edit.next, fixture.context.value?.document)
                val durable = assertNotNull(fixture.checkpoints.get(fixture.context.configuration.groupId).getOrThrow())
                assertEquals(durable.acceptedSequence, durable.committedSequence)
                assertEquals(fixture.context.row, durable)
            } finally {
                fixture.close()
            }
        }
}
