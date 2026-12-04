package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.source.local.entity.PeerProfileEntity
import com.kotlinfoundation.koko.data.source.nearby.ProfileMetadataResponse
import com.kotlinfoundation.koko.data.source.nearby.ProfilePhotoChunk
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Actual repository framing and scheduling, with independently controlled logical delivery/receipts. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyMetadataDiscoveryTest {
    @Test
    fun `a silently lost identity metadata message expires and reconnects without a duplicate found`() =
        runTest {
            val network = metadataNetwork()
            val first = network.node("a")
            val second = network.node("b")
            var dropMetadata = true
            network.packetDelivery =
                { packet -> !(dropMetadata && packet.from == "a" && packet.to == "b" && packet.message is ProfileMetadataResponse) }
            try {
                first.discover()
                second.discover()
                runCurrent()
                assertEquals(1, first.repository.peopleState.value.people.size)
                assertTrue(
                    second.repository.peopleState.value.people
                        .isEmpty(),
                )
                advanceTimeBy(14_000)
                runCurrent()
                assertTrue(
                    second.repository.peopleState.value.people
                        .isEmpty(),
                )
                dropMetadata = false
                advanceTimeBy(3_100)
                runCurrent()
                assertEquals(1, first.repository.peopleState.value.people.size)
                assertEquals(1, second.repository.peopleState.value.people.size)
                assertEquals(RoomConnectionStatus.IDLE, first.repository.state.value.status)
                assertEquals(RoomConnectionStatus.IDLE, second.repository.state.value.status)
                assertTrue(network.invites().isEmpty(), "Discovery repair must never manufacture activity consent.")
            } finally {
                network.close()
            }
        }

    @Test
    fun `missing final thumbnail chunk leaves name and invitations immediately usable`() =
        runTest {
            val network = metadataNetwork()
            val photo = profilePhoto(2048)
            val profile =
                FakePeerProfileDao().apply {
                    row.value =
                        PeerProfileEntity(id = "person-a", displayName = "Alex", photoBytes = photo.toByteArray())
                }
            val first = network.node("a", profile)
            val second = network.node("b")
            var dropFinal = true
            network.packetDelivery =
                { packet -> !(dropFinal && packet.message is ProfilePhotoChunk && packet.message.index == 1 && packet.from == "a") }
            try {
                first.discover()
                second.discover()
                runCurrent()
                val person =
                    second.repository.peopleState.value.people
                        .single()
                assertEquals("Alex", person.profile.displayName)
                assertTrue(person.profile.photoBytes.isEmpty())
                first.repository.invite("b").getOrThrow()
                runCurrent()
                val invitation = assertNotNull(second.repository.peopleState.value.invitation)
                assertTrue(
                    invitation.from.profile.photoBytes
                        .isEmpty(),
                )
                dropFinal = false
                advanceTimeBy(16_100)
                runCurrent()
                assertEquals(
                    photo,
                    second.repository.peopleState.value.people
                        .single()
                        .profile.photoBytes,
                )
                assertEquals(
                    invitation.id,
                    second.repository.peopleState.value.invitation
                        ?.id,
                )
                assertEquals(
                    photo,
                    second.repository.peopleState.value.invitation
                        ?.from
                        ?.profile
                        ?.photoBytes,
                )
                assertEquals(RoomConnectionStatus.IDLE, second.repository.state.value.status)
                assertEquals(1, network.invites().size, "Thumbnail completion does not repeat the invitation.")
            } finally {
                network.close()
            }
        }

    @Test
    fun `a slow peer metadata receipt does not hold the collector or other peers discovery`() =
        runTest {
            val network = metadataNetwork()
            val owner = network.node("a")
            val slow = network.node("b")
            val fast = network.node("c")
            network.afterDelivery =
                { packet -> if (packet.message is ProfileMetadataResponse && packet.from == "a" && packet.to == "b") delay(12_000) }
            try {
                listOf(owner, slow, fast).forEach { it.discover() }
                runCurrent()
                assertTrue(
                    owner.repository.peopleState.value.people
                        .any { it.profile.id == fast.id },
                )
                assertTrue(
                    fast.repository.peopleState.value.people
                        .any { it.profile.id == owner.id },
                )
                assertTrue(
                    owner.repository.peopleState.value.people
                        .none { it.profile.id == slow.id },
                    "The slow peer still awaits its own receipt.",
                )
                advanceTimeBy(12_100)
                runCurrent()
                listOf(owner, slow, fast).forEach { assertEquals(2, it.repository.peopleState.value.people.size) }
                assertTrue(network.invites().isEmpty())
            } finally {
                network.close()
            }
        }

    private fun TestScope.metadataNetwork(): GroupNearbyFixture {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return GroupNearbyFixture(dispatcher) { transport, profiles, assets, executor, _ ->
            NearbyRoomRepository(transport, profiles, dispatcher, executor, assets = assets, recoveryClock = { testScheduler.currentTime })
        }
    }
}
