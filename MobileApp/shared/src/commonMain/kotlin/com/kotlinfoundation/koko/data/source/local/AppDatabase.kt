package com.kotlinfoundation.koko.data.source.local

import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import com.kotlinfoundation.koko.data.source.local.dao.CanvasAssetDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasSavedWorkDao
import com.kotlinfoundation.koko.data.source.local.dao.CreditTransactionDao
import com.kotlinfoundation.koko.data.source.local.dao.ExampleDao
import com.kotlinfoundation.koko.data.source.local.dao.GenerationOutputDao
import com.kotlinfoundation.koko.data.source.local.dao.HuddleHistoryDao
import com.kotlinfoundation.koko.data.source.local.dao.PeerProfileDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasAssetEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.data.source.local.entity.CreditTransactionEntity
import com.kotlinfoundation.koko.data.source.local.entity.ExampleEntity
import com.kotlinfoundation.koko.data.source.local.entity.GenerationOutputEntity
import com.kotlinfoundation.koko.data.source.local.entity.HuddleHistoryEntity
import com.kotlinfoundation.koko.data.source.local.entity.PeerProfileEntity

// The app's Room 3 database (lives in commonMain). Bump `version` and add a Migration when you
// change the schema after shipping; otherwise DatabaseModule drops all tables on schema change.
@Database(
    entities = [CanvasAssetEntity::class, CanvasSavedWorkEntity::class, HuddleHistoryEntity::class, PeerProfileEntity::class, GenerationOutputEntity::class, CreditTransactionEntity::class, ExampleEntity::class],
    version = 4,
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun generationOutputDao(): GenerationOutputDao
    abstract fun creditTransactionDao(): CreditTransactionDao
    abstract fun exampleDao(): ExampleDao

    abstract fun peerProfileDao(): PeerProfileDao
    abstract fun huddleHistoryDao(): HuddleHistoryDao
    abstract fun canvasSavedWorkDao(): CanvasSavedWorkDao
    abstract fun canvasAssetDao(): CanvasAssetDao
    // Add new DAOs above — make_local.sh inserts here.
}

// Each platform supplies a DatabaseProvider actual that picks the right SQLite driver
// (bundled native on Android/iOS/JVM, web-worker on js/wasmJs).
interface DatabaseProvider {
    fun provideAppDatabaseBuilder(): RoomDatabase.Builder<AppDatabase>
}

// The Room compiler generates the `actual` implementations.
@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}
