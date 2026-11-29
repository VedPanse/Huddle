package com.kotlinfoundation.koko.data.source.local

import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File

/** Opens the established desktop database; profiles and archives share this durable per-user file. */
class DatabaseProviderImpl(
    private val dataDirectory: File = desktopDatabaseDirectory(),
) : DatabaseProvider {
    override fun provideAppDatabaseBuilder(): RoomDatabase.Builder<AppDatabase> {
        check(dataDirectory.isDirectory || dataDirectory.mkdirs()) { "Could not create local profile storage." }
        return Room
            .databaseBuilder<AppDatabase>(name = File(dataDirectory, DESKTOP_DATABASE_NAME).absolutePath)
            .setDriver(BundledSQLiteDriver())
    }
}

/** These are the existing installation paths; changing them requires preserving the current records. */
internal fun desktopDatabaseDirectory(
    userDirectory: String = System.getProperty("user.home"),
    osName: String = System.getProperty("os.name"),
    localAppData: String? = System.getenv("LOCALAPPDATA"),
): File {
    val os = osName.lowercase()
    return when {
        os.contains("mac") -> File(userDirectory, "Library/Application Support/com.kotlinfoundation.koko")
        os.contains("win") -> File(localAppData ?: userDirectory, "com.kotlinfoundation.koko")
        else -> File(userDirectory, ".local/share/com.kotlinfoundation.koko")
    }
}

private const val DESKTOP_DATABASE_NAME = "huddle-nearby.db"
