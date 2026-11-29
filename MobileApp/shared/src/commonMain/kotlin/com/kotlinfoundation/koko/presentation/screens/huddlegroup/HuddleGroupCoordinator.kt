package com.kotlinfoundation.koko.presentation.screens.huddlegroup

import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkCursor
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkPage
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class HuddleGroupPresentation(
    val selectedProfileIds: Set<String> = emptySet(),
    val page: HuddleGroupUiState = HuddleGroupUiState(),
)

/** Pages compatible archives for the host's invited identities; admission remains repository-owned. */
internal class HuddleGroupCoordinator(
    private val scope: CoroutineScope,
    private val people: kotlinx.coroutines.flow.StateFlow<NearbyPeopleState>,
    loadPage: suspend (Set<String>, CanvasSavedWorkCursor?) -> Result<CanvasSavedWorkPage>,
    private val startHuddle: suspend (String, Set<String>, String?) -> Unit,
    private val onStarted: () -> Unit,
) {
    private val mutableState = MutableStateFlow(HuddleGroupPresentation())
    val state = mutableState.asStateFlow()
    private var selected = emptyMap<String, PeerProfile>()
    private var activityId: String? = null
    private var opened = false
    private val history =
        HuddleGroupHistoryPager(
            scope,
            people,
            loadPage,
            isOpened = { opened },
            isStarting = { state.value.page.isStarting },
            memberIds = ::memberIds,
            publish = ::publish,
        )

    init {
        scope.launch { people.collect(::updateSelection) }
    }

    private fun updateSelection(directory: NearbyPeopleState) {
        val activity =
            directory.activity?.takeIf {
                it.hostProfileId == directory.profile?.id && it.phase == NearbyActivityPhase.WAITING
            }
        val changedActivity = activity?.id != activityId
        val previousIds = selected.keys
        activityId = activity?.id
        selected = activity?.invitees.orEmpty().associate { it.profile.id to it.profile }
        if (changedActivity) {
            opened = false
            history.cancelRequest()
            history.reset()
            publish { HuddleGroupUiState() }
        } else {
            publish()
            if (opened && previousIds != selected.keys) history.requestPage(reset = true)
        }
    }

    fun open(): Result<Unit> =
        runCatching {
            updateSelection(people.value)
            check(selectionAvailable()) { "Invite someone nearby first." }
            opened = true
            history.requestPage(reset = true)
        }

    /** Returning to the nearby rail never cancels invitations or admitted waiting-room members. */
    fun close() {
        if (state.value.page.isStarting) return
        opened = false
        history.cancelRequest()
        history.reset()
        publish { HuddleGroupUiState() }
    }

    fun retry() {
        if (opened && !state.value.page.isStarting) history.requestPage(reset = true)
    }

    fun more() {
        if (opened && state.value.page.canLoadHistoryPage && history.hasCursor) history.requestPage(reset = false)
    }

    // Errors from storage/platform preparation become UI state; cancellation always propagates.
    @Suppress("TooGenericExceptionCaught")
    fun start(savedId: String? = null) {
        if (state.value.page.isStarting) return
        val selection =
            beginStart().getOrElse { error ->
                publish { it.copy(error = error.message) }
                return
            }
        scope.launch {
            try {
                startHuddle(selection.activityId, selection.profileIds, savedId)
                val current = people.value.activity
                val sameGroup = current?.invitees?.map { it.profile.id }?.toSet() == selection.profileIds
                if (current?.id == selection.activityId && (current.phase == NearbyActivityPhase.CANVAS || sameGroup)) onStarted()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (activityId == selection.activityId) {
                    publish { it.copy(error = error.message ?: "This huddle could not be opened.") }
                }
            } finally {
                if (activityId == selection.activityId) {
                    publish { it.copy(isStarting = false) }
                    if (opened && history.loadedMembers != memberIds()) history.requestPage(reset = true)
                }
            }
        }
    }

    private fun beginStart(): Result<GroupSelection> =
        runCatching {
            check(opened && selectionAvailable() && !state.value.page.isStarting) { "Invite people before opening this huddle." }
            history.cancelRequest()
            publish { it.copy(isStarting = true, error = null) }
            GroupSelection(requireNotNull(activityId), selected.keys.toSet())
        }

    private fun memberIds(): Set<String> = selected.keys + listOfNotNull(people.value.profile?.id)

    private fun selectionAvailable(): Boolean =
        people.value.isSupported && !people.value.isLoadingProfile && activityId != null &&
            selected.size in 1 until NearbyLimits.MAX_PARTICIPANTS

    private fun publish(transform: (HuddleGroupUiState) -> HuddleGroupUiState = { it }) {
        val page = transform(mutableState.value.page)
        mutableState.value =
            HuddleGroupPresentation(
                selectedProfileIds = selected.keys.toSet(),
                page =
                    page.copy(
                        people = listOfNotNull(people.value.profile) + selected.values,
                        canStart = selectionAvailable() && !page.isStarting,
                    ),
            )
    }

    private data class GroupSelection(
        val activityId: String,
        val profileIds: Set<String>,
    )
}
