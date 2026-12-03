package com.kotlinfoundation.koko.data.source.local

import com.kotlinfoundation.koko.util.defaultAsyncDispatcher
import org.koin.dsl.module

// Koin wiring for the database + DAOs. The single AppDatabase is built from the platform's
// DatabaseProvider.
val databaseModule =
    module {
        single<AppDatabase> {
            get<DatabaseProvider>()
                .provideAppDatabaseBuilder()
                .addMigrations(
                    profileMigration,
                    orbitalHistoryMigration,
                    canvasWorkspaceMigration,
                    canvasBranchMigration,
                    canvasRecoveryMigration,
                ).setQueryCoroutineContext(defaultAsyncDispatcher)
                .build()
        }
        single { get<AppDatabase>().peerProfileDao() }
        single { get<AppDatabase>().huddleHistoryDao() }
        single { get<AppDatabase>().canvasSavedWorkDao() }
        single { get<AppDatabase>().canvasAssetDao() }
        single { get<AppDatabase>().canvasBranchDao() }
        single { get<AppDatabase>().canvasTransferCheckpointDao() }
        single { get<AppDatabase>().canvasHuddleLineageDao() }
        single { get<AppDatabase>().canvasTransferChunkDao() }
        single { get<AppDatabase>().canvasRecoveryCheckpointDao() }
        // Add new DAO accessors above — make_local.sh inserts here.
    }
