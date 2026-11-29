package com.kotlinfoundation.koko.data.source.local

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.HuddleHistoryRepository
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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

/** Uses real SQLite and Room queries to verify migration, projection, and canonical durability. */
class HuddleHistoryDatabaseTest {
    @Test
    fun `version two profiles survive history migration and accepted canvases survive reopening`() =
        runTest {
            val directory = Files.createTempDirectory("huddle-history-migration")
            val path = directory.resolve("history.db")
            val board =
                DrawingBoard(
                    revision = 1,
                    strokes =
                        listOf(
                            DrawingStroke(
                                "accepted",
                                "local-person",
                                0xffa9f4c5,
                                0.006f,
                                listOf(DrawingPoint(0.1f, 0.2f), DrawingPoint(0.5f, 0.6f), DrawingPoint(0.9f, 0.7f)),
                            ),
                        ),
                )
            val participants = listOf(Participant("local-person", "Alex"), Participant("sam", "Sam"))
            try {
                val schema =
                    Json
                        .parseToJsonElement(
                            Path.of("schemas/com.kotlinfoundation.koko.data.source.local.AppDatabase/2.json").readText(),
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
                    connection.execSQL(
                        "INSERT INTO peer_profile (slot, id, display_name, photo_bytes) VALUES (0, 'local-person', 'Alex', X'')",
                    )
                    connection.execSQL("INSERT INTO example (id, title) VALUES ('keep', 'keep this older work')")
                    connection.execSQL("PRAGMA user_version = 2")
                }
                val database = open(path)
                try {
                    assertEquals("Alex", database.peerProfileDao().getOwn()?.displayName)
                    val repository =
                        HuddleHistoryRepository(
                            database.huddleHistoryDao(),
                            BackgroundExecutor(Dispatchers.Default, reportError = {}),
                        ) { 1_000 }
                    assertNull(repository.get("activity").getOrThrow())
                    repository.save("activity", participants, board).getOrThrow()
                    repository.save("second", participants, DrawingBoard()).getOrThrow()
                    assertEquals(1, repository.observeHistory(limit = 1).first().size)
                    assertEquals(2, repository.observeHistory(limit = 20).first().size)
                } finally {
                    database.close()
                }
                val reopened = open(path)
                try {
                    val repository =
                        HuddleHistoryRepository(
                            reopened.huddleHistoryDao(),
                            BackgroundExecutor(Dispatchers.Default, reportError = {}),
                        ) { 2_000 }
                    assertEquals(board, repository.get("activity").getOrThrow()?.board)
                    assertEquals(participants, repository.get("activity").getOrThrow()?.participants)
                    assertEquals(
                        board,
                        repository
                            .observeHistory()
                            .first()
                            .single { it.id == "activity" }
                            .preview,
                    )
                    assertEquals("Alex", reopened.peerProfileDao().getOwn()?.displayName)
                    assertEquals("keep this older work", legacyExampleTitle(path))
                } finally {
                    reopened.close()
                }
            } finally {
                directory.toFile().deleteRecursively()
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
            .addMigrations(profileMigration, orbitalHistoryMigration, canvasWorkspaceMigration)
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()
}
