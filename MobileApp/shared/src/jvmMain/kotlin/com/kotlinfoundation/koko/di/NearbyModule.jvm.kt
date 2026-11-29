package com.kotlinfoundation.koko.di

import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kotlinfoundation.koko.data.source.local.AppDatabase
import com.kotlinfoundation.koko.data.source.local.DatabaseProvider
import com.kotlinfoundation.koko.data.source.nearby.MacNearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.util.defaultAsyncDispatcher
import org.koin.dsl.module
import java.io.File

actual val nearbyPlatformModule =
    module {
        single<DatabaseProvider> { PersistentProfileDatabaseProvider() }
        factory<NearbyTransport> { MacNearbyTransport(defaultAsyncDispatcher) }
    }

private class PersistentProfileDatabaseProvider : DatabaseProvider {
    override fun provideAppDatabaseBuilder(): RoomDatabase.Builder<AppDatabase> {
        val userDirectory = System.getProperty("user.home")
        val os = System.getProperty("os.name").lowercase()
        val dataDirectory =
            when {
                os.contains("mac") -> File(userDirectory, "Library/Application Support/com.kotlinfoundation.koko")
                os.contains("win") -> File(System.getenv("LOCALAPPDATA") ?: userDirectory, "com.kotlinfoundation.koko")
                else -> File(userDirectory, ".local/share/com.kotlinfoundation.koko")
            }
        check(dataDirectory.isDirectory || dataDirectory.mkdirs()) { "Could not create local profile storage." }
        return Room
            .databaseBuilder<AppDatabase>(name = File(dataDirectory, "huddle-nearby.db").absolutePath)
            .setDriver(BundledSQLiteDriver())
    }
}
