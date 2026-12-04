package com.kotlinfoundation.koko.nearby

import androidx.lifecycle.ViewModelStore
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.repository.ProfilePhotoLoader
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleViewModel
import com.kotlinfoundation.koko.presentation.screens.huddle.showsProfile
import com.kotlinfoundation.koko.root.AppConfiguration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises first-use recovery storage and a fresh ViewModel/repository launch with the saved identity. */
@OptIn(ExperimentalCoroutinesApi::class)
class HuddleProfileLaunchTest {
    @Test
    fun `new device setup has no premature discovery error and later launches retain identity without repeating setup`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val directory = Files.createTempDirectory("huddle-profile-launch")
            val durable = DurableRecoveryStore(directory.resolve("device.db"), dispatcher) { testScheduler.currentTime }
            val executor = BackgroundExecutor(dispatcher, reportError = {})
            val network =
                GroupNearbyFixture(dispatcher) { transport, profiles, _, background, _ ->
                    NearbyRoomRepository(
                        transport,
                        profiles,
                        dispatcher,
                        background,
                        recoveryCheckpoints = durable.recovery,
                        canvasStorage = durable.storage,
                        recoveryClock = { testScheduler.currentTime },
                    )
                }
            val owners = ViewModelStore()

            fun launch(repository: NearbyRoomRepository): HuddleViewModel =
                HuddleViewModel(
                    repository,
                    ProfilePhotoLoader(executor),
                    showProfileOnLaunch = AppConfiguration.REPLAY_PROFILE_SETUP_ON_LAUNCH,
                ).also { owners.put("app", it) }
            try {
                val first = network.node("device")
                first.profile.row.value = null
                val setup = launch(first.repository)
                runCurrent()
                assertFirstUseNeedsProfile(first.repository, setup)

                setup.onUiEvent(HuddleUiEvent.NameChanged("Ved iPad"))
                setup.onUiEvent(HuddleUiEvent.ProfileOrbColorSelected(OrbColor.VIOLET))
                setup.onUiEvent(HuddleUiEvent.SaveProfile)
                runCurrent()
                val saved = assertNotNull(first.repository.peopleState.value.profile)
                assertFalse(setup.uiState.value.showsProfile())
                assertNull(setup.uiState.value.actionError)
                owners.clear()
                runCurrent()

                val second = network.node("device", first.profile)
                val returning = launch(second.repository)
                runCurrent()
                assertEquals(saved, second.repository.peopleState.value.profile)
                assertEquals(HuddleStage.NEARBY, returning.uiState.value.stage)
                assertFalse(returning.uiState.value.showsProfile())
                assertNull(returning.uiState.value.actionError)
                checkExplicitProfileEditing(returning)
                assertEquals(
                    saved.id,
                    second.repository.peopleState.value.profile
                        ?.id,
                )
            } finally {
                owners.clear()
                network.close()
                runCurrent()
                durable.database.close()
                directory.toFile().deleteRecursively()
                Dispatchers.resetMain()
            }
        }

    private fun assertFirstUseNeedsProfile(
        repository: NearbyRoomRepository,
        setup: HuddleViewModel,
    ) {
        assertNull(repository.peopleState.value.profile)
        assertNull(repository.peopleState.value.error)
        assertNull(setup.uiState.value.actionError)
        assertTrue(setup.uiState.value.showsProfile())
        assertFalse(repository.peopleState.value.isDiscovering)
    }

    private suspend fun TestScope.checkExplicitProfileEditing(returning: HuddleViewModel) {
        returning.onUiEvent(HuddleUiEvent.EditProfile)
        runCurrent()
        assertTrue(returning.uiState.value.showsProfile())
        assertEquals("Ved iPad", returning.uiState.value.displayName)
        assertEquals(OrbColor.VIOLET, returning.uiState.value.profileOrbColor)
        returning.onUiEvent(HuddleUiEvent.DismissProfile)
        runCurrent()
        assertFalse(returning.uiState.value.showsProfile())
    }
}
