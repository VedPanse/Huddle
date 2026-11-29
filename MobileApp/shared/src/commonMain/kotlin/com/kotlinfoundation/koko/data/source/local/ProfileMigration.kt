package com.kotlinfoundation.koko.data.source.local

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.async.executeSQL

/** Adds the chosen public profile without deleting existing local app data. */
val profileMigration =
    object : Migration(1, 2) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.executeSQL(
                "CREATE TABLE IF NOT EXISTS peer_profile (slot INTEGER NOT NULL, id TEXT NOT NULL, display_name " +
                    "TEXT NOT NULL, photo_bytes BLOB NOT NULL, PRIMARY KEY(slot))",
            )
        }
    }

/** Keeps existing profiles and creates the local accepted-session archive. */
val orbitalHistoryMigration =
    object : Migration(2, 3) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.executeSQL("ALTER TABLE peer_profile ADD COLUMN orb_color TEXT NOT NULL DEFAULT 'emerald'")
            connection.executeSQL(
                "CREATE TABLE IF NOT EXISTS huddle_history (id TEXT NOT NULL, title TEXT NOT NULL, " +
                    "participants_json TEXT NOT NULL, board_json TEXT NOT NULL, preview_json TEXT NOT NULL, " +
                    "board_revision INTEGER NOT NULL, stroke_count INTEGER NOT NULL, started_at_epoch_millis " +
                    "INTEGER NOT NULL, updated_at_epoch_millis INTEGER NOT NULL, PRIMARY KEY(id))",
            )
            connection.executeSQL(
                "CREATE INDEX IF NOT EXISTS index_huddle_history_updated_at_epoch_millis ON huddle_history (updated_at_epoch_millis)",
            )
        }
    }
