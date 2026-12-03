package com.kotlinfoundation.koko.data.source.local

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.async.executeSQL

/** Adds restart recovery state without rewriting existing profiles, accepted archives, media or private copies. */
val canvasRecoveryMigration =
    object : Migration(5, 6) {
        override suspend fun migrate(connection: SQLiteConnection) {
            recoverySchemaStatements.forEach { connection.executeSQL(it) }
        }
    }

private val recoverySchemaStatements =
    listOf(
        """
        CREATE TABLE IF NOT EXISTS canvas_transfer_checkpoint (
            id TEXT NOT NULL PRIMARY KEY,
            owner_profile_id TEXT NOT NULL,
            activity_id TEXT NOT NULL,
            document_id TEXT NOT NULL,
            generation INTEGER NOT NULL,
            host_profile_id TEXT NOT NULL,
            asset_id TEXT NOT NULL,
            file_name TEXT NOT NULL,
            mime_type TEXT NOT NULL,
            total_bytes INTEGER NOT NULL,
            expected_sha256 TEXT,
            source_peer_id TEXT,
            received_bytes INTEGER NOT NULL,
            created_at_epoch_millis INTEGER NOT NULL,
            updated_at_epoch_millis INTEGER NOT NULL
        )
        """.trimIndent(),
        """
        CREATE UNIQUE INDEX IF NOT EXISTS
        index_canvas_transfer_checkpoint_owner_profile_id_activity_id_document_id_generation_host_profile_id_asset_id
        ON canvas_transfer_checkpoint(owner_profile_id,activity_id,document_id,generation,host_profile_id,asset_id)
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS canvas_transfer_chunk (
            checkpoint_id TEXT NOT NULL,
            offset INTEGER NOT NULL,
            bytes BLOB NOT NULL,
            sha256 TEXT NOT NULL,
            PRIMARY KEY(checkpoint_id,offset),
            FOREIGN KEY(checkpoint_id) REFERENCES canvas_transfer_checkpoint(id) ON UPDATE NO ACTION ON DELETE CASCADE
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS canvas_huddle_lineage (
            id TEXT NOT NULL PRIMARY KEY,
            owner_id TEXT NOT NULL,
            host_profile_id TEXT NOT NULL,
            ancestors_json TEXT NOT NULL,
            created_at_epoch_millis INTEGER NOT NULL
        )
        """.trimIndent(),
        "ALTER TABLE canvas_branch ADD COLUMN merged_target_document_id TEXT",
        "CREATE INDEX IF NOT EXISTS index_canvas_branch_source_document_id_owner_id ON canvas_branch(source_document_id,owner_id)",
        """
        CREATE TABLE IF NOT EXISTS canvas_recovery_checkpoint (
            id TEXT NOT NULL PRIMARY KEY,
            owner_profile_id TEXT NOT NULL,
            configuration_json TEXT NOT NULL,
            configuration_sha256 TEXT NOT NULL,
            promised_round INTEGER NOT NULL,
            promised_candidate_id TEXT NOT NULL,
            accepted_round INTEGER NOT NULL,
            accepted_candidate_id TEXT NOT NULL,
            accepted_sequence INTEGER NOT NULL,
            accepted_value_json TEXT NOT NULL,
            accepted_value_sha256 TEXT NOT NULL,
            committed_sequence INTEGER NOT NULL,
            committed_value_json TEXT NOT NULL,
            committed_value_sha256 TEXT NOT NULL,
            status TEXT NOT NULL,
            updated_at_epoch_millis INTEGER NOT NULL
        )
        """.trimIndent(),
    )
