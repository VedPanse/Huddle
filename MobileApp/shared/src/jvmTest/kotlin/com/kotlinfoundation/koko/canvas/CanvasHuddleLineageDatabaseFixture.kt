package com.kotlinfoundation.koko.canvas

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasHuddleLineageRepository
import com.kotlinfoundation.koko.data.source.local.AppDatabase
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Path
import kotlin.io.path.readText

internal fun lineageRepository(database: AppDatabase): CanvasHuddleLineageRepository =
    CanvasHuddleLineageRepository(
        database.canvasHuddleLineageDao(),
        database.canvasSavedWorkDao(),
        BackgroundExecutor(Dispatchers.Default, reportError = {}),
    ) { 2_000 }

internal fun lineageArchive(document: CanvasDocument = mergeTestBase()): CanvasSavedWork =
    CanvasSavedWork(
        document.id,
        "Accepted group canvas",
        CanvasSavedWorkKind.HUDDLE,
        "owner",
        lineageParticipants(),
        CanvasDocumentCodec.encode(document),
        10,
        20,
        document.assetIds.sorted(),
    )

/** Starts from the actual version-four records, then creates only the version-five branch table from its committed schema. */
internal fun seedLineageVersionFive(path: Path) {
    val archive = branchArchive()
    val base = CanvasDocumentCodec.decode(archive.documentJson)
    seedBranchVersionFour(path, archive.toEntity(base.revision, base.elements.size))
    val schema =
        Json
            .parseToJsonElement(Path.of("schemas/com.kotlinfoundation.koko.data.source.local.AppDatabase/5.json").readText())
            .jsonObject
            .getValue("database")
            .jsonObject
            .getValue("entities")
            .jsonArray
            .single {
                it.jsonObject
                    .getValue("tableName")
                    .jsonPrimitive.content == "canvas_branch"
            }.jsonObject
    BundledSQLiteDriver().open(path.toString()).use { connection ->
        connection.execSQL(
            schema
                .getValue("createSql")
                .jsonPrimitive.content
                .replace("${'$'}{TABLE_NAME}", "canvas_branch"),
        )
        schema.getValue("indices").jsonArray.forEach {
            connection.execSQL(
                it.jsonObject
                    .getValue("createSql")
                    .jsonPrimitive.content
                    .replace("${'$'}{TABLE_NAME}", "canvas_branch"),
            )
        }
        seedLineagePrivateFork(connection, base, archive.documentJson)
        connection.execSQL("PRAGMA user_version = 5")
    }
}

private fun seedLineagePrivateFork(
    connection: SQLiteConnection,
    base: CanvasDocument,
    baseDocumentJson: String,
) {
    connection.execSQL(
        """
        INSERT INTO canvas_saved_work (
            id,title,kind,owner_id,participants_json,document_json,document_revision,element_count,
            asset_ids_json,started_at_epoch_millis,updated_at_epoch_millis,preview_json,replay_json
        ) SELECT 'private-fork',title,'DRAFT',owner_id,participants_json,document_json,document_revision,element_count,
            asset_ids_json,started_at_epoch_millis,updated_at_epoch_millis,preview_json,replay_json
            FROM canvas_saved_work WHERE id = 'shared'
        """.trimIndent(),
    )
    connection.prepare("UPDATE canvas_saved_work SET document_json = ? WHERE id = 'private-fork'").use {
        it.bindText(1, CanvasDocumentCodec.encode(base.copy(id = "private-fork")))
        it.step()
    }
    connection
        .prepare(
            """
            INSERT INTO canvas_branch (id,source_activity_id,source_document_id,source_host_profile_id,owner_id,
                base_document_json,base_sha256,created_at_epoch_millis,merged_local_revision,merged_shared_revision)
                VALUES ('private-fork','shared','shared','host','owner',?,?,10,10,11)
            """.trimIndent(),
        ).use {
            it.bindText(1, baseDocumentJson)
            it.bindText(2, lineageDigest(base))
            it.step()
        }
}
