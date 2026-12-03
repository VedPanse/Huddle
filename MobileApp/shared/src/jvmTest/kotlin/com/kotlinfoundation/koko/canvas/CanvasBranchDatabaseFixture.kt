package com.kotlinfoundation.koko.canvas

import androidx.room3.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasBranchRepository
import com.kotlinfoundation.koko.data.source.local.AppDatabase
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.canvasBranchMigration
import com.kotlinfoundation.koko.data.source.local.canvasRecoveryMigration
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.domain.model.CanvasBranchSource
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.readText

internal fun branchAssetBytes(): ByteArray = "Saved attachment".encodeToByteArray()

internal fun branchSource(
    owner: String = "owner",
    base: CanvasDocument = mergeTestBase(mergeTestElement("note", "Accepted input", "owner")),
): CanvasBranchSource =
    CanvasBranchSource(base, "activity", "host", owner, "Offline canvas", listOf(Participant(owner, owner), Participant("host", "Host")))

internal fun branchArchive(): CanvasSavedWork {
    val file = CanvasContent.FileCard("stored-asset", "saved.txt", "text/plain", branchAssetBytes().size.toLong())
    val document =
        mergeTestBase(
            mergeTestElement("note", "Accepted input", "owner"),
            mergeTestElement("file", "Unused").copy(content = file),
        )
    return CanvasSavedWork(
        document.id,
        "Accepted archive",
        CanvasSavedWorkKind.HUDDLE,
        "owner",
        branchSource().participants,
        CanvasDocumentCodec.encode(document),
        10,
        20,
        document.assetIds.sorted(),
    )
}

internal fun openBranchDatabase(
    path: Path,
    driver: SQLiteDriver = BundledSQLiteDriver(),
): AppDatabase =
    Room
        .databaseBuilder<AppDatabase>(name = path.toString())
        .setDriver(driver)
        .addMigrations(canvasBranchMigration, canvasRecoveryMigration)
        .setQueryCoroutineContext(Dispatchers.Default)
        .build()

internal fun branchRepository(database: AppDatabase): CanvasBranchRepository =
    CanvasBranchRepository(database.canvasBranchDao(), BackgroundExecutor(Dispatchers.Default, reportError = {})) { 1_000 }

internal suspend fun withBranchDatabase(
    driver: SQLiteDriver = BundledSQLiteDriver(),
    block: suspend (AppDatabase, CanvasBranchRepository, Path) -> Unit,
) {
    val directory = Files.createTempDirectory("huddle-branch-test")
    val path = directory.resolve("canvas.db")
    val database = openBranchDatabase(path, driver)
    try {
        block(database, branchRepository(database), path)
    } finally {
        database.close()
        directory.toFile().deleteRecursively()
    }
}

/** Records actual prepared SQL while retaining the pinned driver's real transactions and byte storage. */
internal class BranchRecordingDriver(
    private val delegate: SQLiteDriver = BundledSQLiteDriver(),
) : SQLiteDriver by delegate {
    val queries = CopyOnWriteArrayList<String>()
    val executions = CopyOnWriteArrayList<String>()

    override fun open(fileName: String): SQLiteConnection {
        val connection = delegate.open(fileName)
        return object : SQLiteConnection by connection {
            override fun prepare(sql: String): SQLiteStatement {
                queries += sql
                val statement = connection.prepare(sql)
                return object : SQLiteStatement by statement {
                    override fun step(): Boolean {
                        executions += sql
                        return statement.step()
                    }
                }
            }
        }
    }
}

internal fun branchExecute(
    path: Path,
    sql: String,
) {
    BundledSQLiteDriver().open(path.toString()).use { it.execSQL(sql) }
}

internal fun branchRetiredRows(path: Path): List<String> =
    BundledSQLiteDriver().open(path.toString()).use { connection ->
        listOf("generation_outputs" to "user_input", "credit_transaction" to "description", "example" to "title").map { (table, column) ->
            connection.prepare("SELECT $column FROM $table WHERE id = 'keep'").use { statement ->
                check(statement.step()) { "Migration removed a retired compatibility row." }
                statement.getText(0)
            }
        }
    }

/** Builds a genuine version-four database from the committed Room schema, without inventing older columns. */
internal fun seedBranchVersionFour(
    path: Path,
    archive: CanvasSavedWorkEntity,
) {
    val schema =
        Json
            .parseToJsonElement(
                Path.of("schemas/com.kotlinfoundation.koko.data.source.local.AppDatabase/4.json").readText(),
            ).jsonObject
            .getValue("database")
            .jsonObject
    BundledSQLiteDriver().open(path.toString()).use { connection ->
        schema.getValue("entities").jsonArray.forEach { entity ->
            val table = entity.jsonObject
            val name = table.getValue("tableName").jsonPrimitive.content
            connection.execSQL(
                table
                    .getValue("createSql")
                    .jsonPrimitive.content
                    .replace("${'$'}{TABLE_NAME}", name),
            )
            table["indices"]?.jsonArray.orEmpty().forEach { index ->
                connection.execSQL(
                    index.jsonObject
                        .getValue("createSql")
                        .jsonPrimitive.content
                        .replace("${'$'}{TABLE_NAME}", name),
                )
            }
        }
        connection.execSQL(
            "INSERT INTO peer_profile (slot,id,display_name,photo_bytes,orb_color) VALUES (0,'owner','Saved person',X'010203','glacier')",
        )
        connection.execSQL(
            """
            INSERT INTO generation_outputs (id,user_input,input_params_as_string,created_at)
            VALUES ('keep','older output','{}',1)
            """.trimIndent(),
        )
        connection.execSQL(
            "INSERT INTO credit_transaction (id,type,amount,description,created_at) VALUES ('keep','old',2,'older credit',1)",
        )
        connection.execSQL("INSERT INTO example (id,title) VALUES ('keep','older example')")
        seedBranchAsset(connection)
        seedBranchArchive(connection, archive)
        connection.execSQL("PRAGMA user_version = 4")
    }
}

private fun seedBranchAsset(connection: SQLiteConnection) {
    connection
        .prepare(
            """
            INSERT INTO canvas_asset (id,name,mime_type,width,height,sha256,bytes,kind)
            VALUES ('stored-asset','saved.txt','text/plain',0,0,?,?,'FILE')
            """.trimIndent(),
        ).use { statement ->
            statement.bindText(1, canvasSha256(branchAssetBytes()))
            statement.bindBlob(2, branchAssetBytes())
            statement.step()
        }
}

private fun seedBranchArchive(
    connection: SQLiteConnection,
    archive: CanvasSavedWorkEntity,
) {
    connection
        .prepare(
            """
            INSERT INTO canvas_saved_work (
                id,title,kind,owner_id,participants_json,document_json,document_revision,element_count,
                asset_ids_json,started_at_epoch_millis,updated_at_epoch_millis,preview_json,replay_json
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
            """.trimIndent(),
        ).use { statement ->
            statement.bindText(1, archive.id)
            statement.bindText(2, archive.title)
            statement.bindText(3, archive.kind)
            statement.bindText(4, archive.ownerId)
            statement.bindText(5, archive.participantsJson)
            statement.bindText(6, archive.documentJson)
            statement.bindLong(7, archive.documentRevision)
            statement.bindLong(8, archive.elementCount.toLong())
            statement.bindText(9, archive.assetIdsJson)
            statement.bindLong(10, archive.startedAtEpochMillis)
            statement.bindLong(11, archive.updatedAtEpochMillis)
            statement.bindText(12, archive.previewJson)
            statement.bindText(13, archive.replayJson)
            statement.step()
        }
}
