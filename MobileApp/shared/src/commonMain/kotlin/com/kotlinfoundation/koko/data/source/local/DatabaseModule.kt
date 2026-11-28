package com.kotlinfoundation.koko.data.source.local

import com.kotlinfoundation.koko.util.defaultAsyncDispatcher
import org.koin.dsl.module

// Koin wiring for the database + DAOs. The single AppDatabase is built from the platform's
// DatabaseProvider.
val databaseModule = module {
    single<AppDatabase> {
        get<DatabaseProvider>()
            .provideAppDatabaseBuilder()
            .addMigrations(profileMigration, orbitalHistoryMigration, canvasWorkspaceMigration)
            // Preserve the profile through known upgrades. Unknown development schemas retain
            // the starter kit's destructive fallback until a release migration is supplied.
            .fallbackToDestructiveMigration(dropAllTables = true)
            .setQueryCoroutineContext(defaultAsyncDispatcher)
            .build()
    }
    single { get<AppDatabase>().exampleDao() }
    single { get<AppDatabase>().creditTransactionDao() }
    single { get<AppDatabase>().generationOutputDao() }
    single { get<AppDatabase>().peerProfileDao() }
    single { get<AppDatabase>().huddleHistoryDao() }
    single { get<AppDatabase>().canvasSavedWorkDao() }
    single { get<AppDatabase>().canvasAssetDao() }
    // Add new DAO accessors above — make_local.sh inserts here.
}
