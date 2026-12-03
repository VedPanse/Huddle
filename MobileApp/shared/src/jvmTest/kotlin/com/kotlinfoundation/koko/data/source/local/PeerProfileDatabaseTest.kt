package com.kotlinfoundation.koko.data.source.local

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.kotlinfoundation.koko.data.source.local.entity.PeerProfileEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PeerProfileDatabaseTest {
    @Test
    fun `version one data survives profile migration and profile edits survive reopening`() =
        runTest {
            val directory = Files.createTempDirectory("huddle-profile-migration")
            val path = directory.resolve("profile.db")
            try {
                createOldSchema(path, 1, "INSERT INTO example (id, title) VALUES ('keep', 'saved before upgrade')")
                val database = open(path)
                try {
                    assertEquals("saved before upgrade", legacyExampleTitle(path))
                    assertNull(database.peerProfileDao().getOwn())
                    database.peerProfileDao().upsert(PeerProfileEntity(id = "own-id", displayName = "Alex"))
                    database.peerProfileDao().upsert(PeerProfileEntity(id = "own-id", displayName = "Alex edited"))
                } finally {
                    database.close()
                }
                val reopened = open(path)
                try {
                    assertEquals("own-id", reopened.peerProfileDao().getOwn()?.id)
                    assertEquals("Alex edited", reopened.peerProfileDao().getOwn()?.displayName)
                    assertEquals("saved before upgrade", legacyExampleTitle(path))
                } finally {
                    reopened.close()
                }
            } finally {
                directory.toFile().deleteRecursively()
            }
        }

    @Test
    fun `version two profiles keep identity and default emerald then retain the chosen color`() =
        runTest {
            val directory = Files.createTempDirectory("huddle-orb-upgrade")
            val path = directory.resolve("profile.db")
            try {
                createOldSchema(path, 2, "INSERT INTO peer_profile (slot, id, display_name, photo_bytes) VALUES (0, 'own-id', 'Ved', X'')")
                val database = open(path)
                try {
                    val old = requireNotNull(database.peerProfileDao().getOwn())
                    assertEquals("own-id", old.id)
                    assertEquals("Ved", old.displayName)
                    assertEquals("emerald", old.orbColor)
                    database.peerProfileDao().upsert(old.copy(orbColor = "lava"))
                } finally {
                    database.close()
                }
                val reopened = open(path)
                try {
                    assertEquals("own-id", reopened.peerProfileDao().getOwn()?.id)
                    assertEquals("lava", reopened.peerProfileDao().getOwn()?.orbColor)
                } finally {
                    reopened.close()
                }
            } finally {
                directory.toFile().deleteRecursively()
            }
        }

    private fun createOldSchema(
        path: Path,
        version: Int,
        seedSql: String,
    ) {
        val schema =
            Json
                .parseToJsonElement(
                    Path.of("schemas/com.kotlinfoundation.koko.data.source.local.AppDatabase/$version.json").readText(),
                ).jsonObject
                .getValue("database")
                .jsonObject
        BundledSQLiteDriver().open(path.toString()).use { connection ->
            schema.getValue("entities").jsonArray.forEach { entity ->
                val table = entity.jsonObject
                val tableName = table.getValue("tableName").jsonPrimitive.content
                connection.execSQL(
                    table
                        .getValue("createSql")
                        .jsonPrimitive.content
                        .replace("${'$'}{TABLE_NAME}", tableName),
                )
                table["indices"]?.jsonArray.orEmpty().forEach { index ->
                    connection.execSQL(
                        index.jsonObject
                            .getValue("createSql")
                            .jsonPrimitive.content
                            .replace("${'$'}{TABLE_NAME}", tableName),
                    )
                }
            }
            connection.execSQL(seedSql)
            connection.execSQL("PRAGMA user_version = $version")
        }
    }

    private fun legacyExampleTitle(path: Path): String? =
        BundledSQLiteDriver().open(path.toString()).use { connection ->
            connection.prepare("SELECT title FROM example WHERE id = 'keep'").use { statement ->
                if (statement.step()) statement.getText(0) else null
            }
        }

    private fun open(path: Path): AppDatabase =
        Room
            .databaseBuilder<AppDatabase>(name = path.toString())
            .setDriver(BundledSQLiteDriver())
            .addMigrations(
                profileMigration,
                orbitalHistoryMigration,
                canvasWorkspaceMigration,
                canvasBranchMigration,
                canvasRecoveryMigration,
            ).setQueryCoroutineContext(Dispatchers.Default)
            .build()
}
