package com.kotlinfoundation.koko.data.source.local

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.async.executeSQL

/** Adds merge provenance without rewriting existing profiles, assets, drafts or archives. */
val canvasBranchMigration =
    object : Migration(4, 5) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.executeSQL(
                """
                CREATE TABLE IF NOT EXISTS canvas_branch (
                    id TEXT NOT NULL PRIMARY KEY,
                    source_activity_id TEXT NOT NULL,
                    source_document_id TEXT NOT NULL,
                    source_host_profile_id TEXT NOT NULL,
                    owner_id TEXT NOT NULL,
                    base_document_json TEXT NOT NULL,
                    base_sha256 TEXT NOT NULL,
                    created_at_epoch_millis INTEGER NOT NULL,
                    merged_local_revision INTEGER,
                    merged_shared_revision INTEGER,
                    FOREIGN KEY(id) REFERENCES canvas_saved_work(id) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            connection.executeSQL(
                "CREATE INDEX IF NOT EXISTS index_canvas_branch_source_activity_id_owner_id ON canvas_branch(source_activity_id, owner_id)",
            )
        }
    }
