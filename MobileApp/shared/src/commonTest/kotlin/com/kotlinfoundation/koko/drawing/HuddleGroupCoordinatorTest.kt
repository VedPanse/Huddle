package com.kotlinfoundation.koko.drawing

import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkCursor
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkPage
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitee
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HuddleGroupCoordinatorTest {
    @Test
    fun `invited source identities determine history across acceptance reconnect and rename`() =
        runTest {
            val people = MutableStateFlow(directory("alex", "mia"))
            val queries = mutableListOf<Set<String>>()
            val starts = mutableListOf<Triple<String, Set<String>, String?>>()
            var opened = 0
            val groups =
                HuddleGroupCoordinator(
                    scope = backgroundScope,
                    people = people,
                    loadPage = { ids, _ ->
                        queries += ids
                        Result.success(page("yesterday"))
                    },
                    startHuddle = { activity, ids, saved -> starts += Triple(activity, ids, saved) },
                    onStarted = { opened++ },
                )
            runCurrent()
            assertEquals(setOf("alex", "mia"), groups.state.value.selectedProfileIds)
            assertTrue(starts.isEmpty())
            groups.open().getOrThrow()
            runCurrent()
            assertEquals(listOf(setOf("self", "alex", "mia")), queries)
            val renamed = person("alex-new", "alex", "Alex renamed")
            people.value =
                people.value.copy(
                    people = listOf(renamed, person("mia-new", "mia", "Mia")),
                    activity =
                        requireNotNull(people.value.activity).copy(
                            invitees =
                                listOf(
                                    NearbyInvitee(renamed.profile, NearbyInvitationStatus.JOINED),
                                    NearbyInvitee(PeerProfile("mia", "Mia"), NearbyInvitationStatus.INVITED),
                                ),
                        ),
                )
            runCurrent()
            assertEquals(
                "Alex renamed",
                groups.state.value.page.people
                    .first { it.id == "alex" }
                    .displayName,
            )
            assertTrue(groups.state.value.page.canStart)
            assertEquals(1, queries.size)
            groups.start("yesterday")
            runCurrent()
            assertEquals(listOf<Triple<String, Set<String>, String?>>(Triple("studio", setOf("alex", "mia"), "yesterday")), starts)
            assertEquals(1, opened)
            assertEquals(setOf("alex", "mia"), groups.state.value.selectedProfileIds)
        }

    @Test
    fun `late storage response cannot replace the current invited group's history`() =
        runTest {
            val people = MutableStateFlow(directory("alex"))
            val old = CompletableDeferred<CanvasSavedWorkPage>()
            val groups =
                HuddleGroupCoordinator(
                    backgroundScope,
                    people,
                    loadPage = { ids, _ ->
                        Result.success(if ("alex" in ids) withContext(NonCancellable) { old.await() } else page("with-mia"))
                    },
                    startHuddle = { _, _, _ -> },
                    onStarted = {},
                )
            runCurrent()
            groups.open().getOrThrow()
            runCurrent()
            groups.close()
            people.value = directory("mia")
            runCurrent()
            groups.open().getOrThrow()
            runCurrent()
            old.complete(page("with-alex"))
            runCurrent()
            assertEquals(
                listOf("with-mia"),
                groups.state.value.page.history
                    .map { it.id },
            )
            assertFalse(groups.state.value.page.isLoading)
        }

    @Test
    fun `an unavailable invited target preserves the group and does not block canvas opening`() =
        runTest {
            val people = MutableStateFlow(directory("alex"))
            val starts = mutableListOf<Set<String>>()
            val groups =
                HuddleGroupCoordinator(
                    backgroundScope,
                    people,
                    loadPage = { _, _ -> Result.success(page("yesterday")) },
                    startHuddle = { _, ids, _ -> starts += ids },
                    onStarted = {},
                )
            runCurrent()
            groups.open().getOrThrow()
            runCurrent()
            people.value =
                people.value.copy(
                    people = emptyList(),
                    activity =
                        requireNotNull(people.value.activity).copy(
                            invitees = listOf(NearbyInvitee(PeerProfile("alex", "Alex"), NearbyInvitationStatus.UNAVAILABLE)),
                        ),
                )
            runCurrent()
            assertTrue(groups.state.value.page.canStart)
            assertEquals(
                listOf("yesterday"),
                groups.state.value.page.history
                    .map { it.id },
            )
            groups.start("yesterday")
            runCurrent()
            assertEquals(listOf(setOf("alex")), starts)
            groups.close()
            assertEquals(setOf("alex"), groups.state.value.selectedProfileIds)
        }

    @Test
    fun `duplicate start is ignored and cancellation permits an explicit retry`() =
        runTest {
            val people = MutableStateFlow(directory("alex"))
            val pending = CompletableDeferred<Unit>()
            var attempts = 0
            var opened = 0
            val groups =
                HuddleGroupCoordinator(
                    backgroundScope,
                    people,
                    loadPage = { _, _ -> Result.success(page("yesterday")) },
                    startHuddle = { _, _, _ ->
                        attempts++
                        if (attempts == 1) {
                            pending.await()
                            throw CancellationException("cancelled")
                        }
                    },
                    onStarted = { opened++ },
                )
            runCurrent()
            groups.open().getOrThrow()
            runCurrent()
            groups.start()
            groups.start()
            runCurrent()
            assertEquals(1, attempts)
            assertTrue(groups.state.value.page.isStarting)
            assertNull(groups.state.value.page.error)
            pending.complete(Unit)
            runCurrent()
            assertFalse(groups.state.value.page.isStarting)
            assertNull(groups.state.value.page.error)
            groups.start()
            runCurrent()
            assertEquals(2, attempts)
            assertEquals(1, opened)
        }

    @Test
    fun `failed board preparation keeps invited targets and permits another board choice`() =
        runTest {
            val people = MutableStateFlow(directory("alex"))
            var attempts = 0
            var opened = 0
            val groups =
                HuddleGroupCoordinator(
                    backgroundScope,
                    people,
                    loadPage = { _, _ -> Result.success(page("yesterday")) },
                    startHuddle = { _, _, saved ->
                        attempts++
                        check(saved == null) { "The saved photo is unavailable." }
                    },
                    onStarted = { opened++ },
                )
            runCurrent()
            groups.open().getOrThrow()
            runCurrent()
            groups.start("yesterday")
            runCurrent()
            assertEquals(0, opened)
            assertEquals(setOf("alex"), groups.state.value.selectedProfileIds)
            assertTrue(
                groups.state.value.page.error
                    .orEmpty()
                    .contains("photo"),
            )
            assertFalse(groups.state.value.page.isStarting)
            groups.start()
            runCurrent()
            assertEquals(2, attempts)
            assertEquals(1, opened)
        }

    @Test
    fun `a late start completion cannot open a replacement studio`() =
        runTest {
            val people = MutableStateFlow(directory("alex"))
            val pending = CompletableDeferred<Unit>()
            var opened = 0
            val groups =
                HuddleGroupCoordinator(
                    backgroundScope,
                    people,
                    loadPage = { ids, _ -> Result.success(page(if ("alex" in ids) "with-alex" else "with-mia")) },
                    startHuddle = { _, _, _ -> withContext(NonCancellable) { pending.await() } },
                    onStarted = { opened++ },
                )
            runCurrent()
            groups.open().getOrThrow()
            runCurrent()
            groups.start()
            runCurrent()
            val replacement = directory("mia")
            people.value = replacement.copy(activity = requireNotNull(replacement.activity).copy(id = "replacement"))
            runCurrent()
            pending.complete(Unit)
            runCurrent()
            assertEquals(0, opened)
            assertEquals(setOf("mia"), groups.state.value.selectedProfileIds)
            assertFalse(groups.state.value.page.isStarting)
            assertNull(groups.state.value.page.error)
        }

    @Test
    fun `more uses the returned cursor and retains only distinct metadata records`() =
        runTest {
            val after = CanvasSavedWorkCursor(10, "first")
            val cursors = mutableListOf<CanvasSavedWorkCursor?>()
            val groups =
                HuddleGroupCoordinator(
                    backgroundScope,
                    MutableStateFlow(directory("alex")),
                    loadPage = { _, cursor ->
                        cursors += cursor
                        Result.success(if (cursor == null) page("first").copy(nextCursor = after) else page("second"))
                    },
                    startHuddle = { _, _, _ -> },
                    onStarted = {},
                )
            runCurrent()
            groups.open().getOrThrow()
            runCurrent()
            groups.more()
            groups.more()
            runCurrent()
            assertEquals(listOf(null, after), cursors)
            assertEquals(
                listOf("first", "second"),
                groups.state.value.page.history
                    .map { it.id },
            )
            assertFalse(groups.state.value.page.canLoadMore)
        }

    private fun directory(vararg invited: String): NearbyPeopleState {
        val nearby = listOf(person("alex-today", "alex", "Alex"), person("mia-today", "mia", "Mia"))
        return NearbyPeopleState(
            profile = PeerProfile("self", "Ved"),
            people = nearby,
            isLoadingProfile = false,
            activity =
                NearbyActivityState(
                    id = "studio",
                    hostProfileId = "self",
                    phase = NearbyActivityPhase.WAITING,
                    invitees =
                        invited.map { id ->
                            NearbyInvitee(nearby.single { it.profile.id == id }.profile, NearbyInvitationStatus.INVITED)
                        },
                ),
        )
    }

    private fun person(
        endpoint: String,
        id: String,
        name: String,
    ) = NearbyPerson(endpoint, PeerProfile(id, name))

    private fun page(id: String) =
        CanvasSavedWorkPage(
            works =
                listOf(
                    CanvasSavedWorkSummary(
                        id = id,
                        title = "Yesterday",
                        kind = CanvasSavedWorkKind.HUDDLE,
                        ownerId = "self",
                        participants = listOf(Participant("self", "Ved")),
                        startedAtEpochMillis = 1,
                        updatedAtEpochMillis = 10,
                        elementCount = 1,
                    ),
                ),
            nextCursor = null,
        )
}
