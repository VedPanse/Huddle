package com.kotlinfoundation.koko.data.source.local

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.async.executeSQL

/** Existing profiles and legacy drawing archives remain untouched; rich documents use new tables. */
val canvasWorkspaceMigration =
    object : Migration(3, 4) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.executeSQL(
                """
                CREATE TABLE IF NOT EXISTS canvas_saved_work (
                    id TEXT NOT NULL PRIMARY KEY,
                    title TEXT NOT NULL,
                    kind TEXT NOT NULL,
                    owner_id TEXT NOT NULL,
                    participants_json TEXT NOT NULL,
                    document_json TEXT NOT NULL,
                    document_revision INTEGER NOT NULL,
                    element_count INTEGER NOT NULL,
                    asset_ids_json TEXT NOT NULL,
                    started_at_epoch_millis INTEGER NOT NULL,
                    updated_at_epoch_millis INTEGER NOT NULL,
                    preview_json TEXT NOT NULL,
                    replay_json TEXT NOT NULL
                )
                """.trimIndent(),
            )
            connection.executeSQL(
                """
                CREATE TABLE IF NOT EXISTS canvas_asset (
                    id TEXT NOT NULL PRIMARY KEY,
                    name TEXT NOT NULL,
                    mime_type TEXT NOT NULL,
                    width INTEGER NOT NULL,
                    height INTEGER NOT NULL,
                    sha256 TEXT NOT NULL,
                    bytes BLOB NOT NULL,
                    kind TEXT NOT NULL
                )
                """.trimIndent(),
            )
        }
    }
