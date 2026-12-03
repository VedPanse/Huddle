package com.kotlinfoundation.koko.root

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasBranchRepository
import com.kotlinfoundation.koko.data.repository.CanvasHuddleLineageRepository
import com.kotlinfoundation.koko.data.repository.CanvasRecoveryCheckpointRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.CanvasTransferCheckpointRepository
import com.kotlinfoundation.koko.data.repository.HuddleHistoryRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.repository.PeerProfileRepository
import com.kotlinfoundation.koko.data.repository.ProfilePhotoLoader
import com.kotlinfoundation.koko.data.source.local.databaseModule
import com.kotlinfoundation.koko.di.nearbyPlatformModule
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleViewModel
import com.kotlinfoundation.koko.util.defaultAsyncDispatcher
import com.kotlinfoundation.koko.util.logging.Logger
import com.kotlinfoundation.koko.util.logging.NapierLogger
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Local data and presentation graph; platform modules provide Room and native Nearby adapters. */
private val huddleModule =
    module {
        single<Logger> { NapierLogger() }
        single { PeerProfileRepository(get(), BackgroundExecutor(defaultAsyncDispatcher)) }
        single { HuddleHistoryRepository(get(), BackgroundExecutor(defaultAsyncDispatcher)) }
        single { CanvasStorageRepository(get(), BackgroundExecutor(defaultAsyncDispatcher)) }
        single { CanvasAssetRepository(get(), BackgroundExecutor(defaultAsyncDispatcher)) }
        single { CanvasBranchRepository(get(), BackgroundExecutor(defaultAsyncDispatcher)) }
        single { CanvasHuddleLineageRepository(get(), get(), BackgroundExecutor(defaultAsyncDispatcher)) }
        single { CanvasRecoveryCheckpointRepository(get(), BackgroundExecutor(defaultAsyncDispatcher)) }
        single { CanvasTransferCheckpointRepository(get(), get(), BackgroundExecutor(defaultAsyncDispatcher)) }
        factory { ProfilePhotoLoader(BackgroundExecutor(defaultAsyncDispatcher)) }
        factory {
            NearbyRoomRepository(
                get(),
                get(),
                defaultAsyncDispatcher,
                BackgroundExecutor(defaultAsyncDispatcher),
                historyRepository = get(),
                assets = get(),
                canvasStorage = get(),
                recoveryCheckpoints = get(),
                transferCheckpoints = get(),
                canvasLineages = get(),
            )
        }
        // Add new view models below
        viewModel {
            HuddleViewModel(
                get<NearbyRoomRepository>(),
                get<ProfilePhotoLoader>(),
                get<HuddleHistoryRepository>(),
                get<CanvasStorageRepository>(),
                get<CanvasAssetRepository>(),
                showProfileOnLaunch = AppConfiguration.REPLAY_PROFILE_SETUP_ON_LAUNCH,
                branches = get<CanvasBranchRepository>(),
                lineage = get<CanvasHuddleLineageRepository>(),
            )
        }
    }

internal val appModules: List<Module> = listOf(huddleModule, nearbyPlatformModule, databaseModule)
