@file:OptIn(ExperimentalTime::class, ExperimentalUuidApi::class)

package com.kotlinfoundation.koko.data.source.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Compatibility-only row; the legacy ledger remains intact without an active credit feature. */
@Entity(
    tableName = "credit_transaction",
    indices = [Index(value = ["created_at"])],
)
data class CreditTransactionEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String = Uuid.random().toString(),
    @ColumnInfo(name = "type") val type: String,
    @ColumnInfo(name = "amount") val amount: Int,
    @ColumnInfo(name = "description") val description: String? = null,
    @ColumnInfo("created_at") val createdAt: Long = Clock.System.now().toEpochMilliseconds(),
)
