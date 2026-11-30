package com.kotlinfoundation.koko.data.source.local

import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import com.kotlinfoundation.koko.data.source.local.dao.CanvasAssetDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasBranchDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasSavedWorkDao
import com.kotlinfoundation.koko.data.source.local.dao.HuddleHistoryDao
import com.kotlinfoundation.koko.data.source.local.dao.PeerProfileDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasAssetEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasBranchEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.data.source.local.entity.CreditTransactionEntity
import com.kotlinfoundation.koko.data.source.local.entity.ExampleEntity
import com.kotlinfoundation.koko.data.source.local.entity.GenerationOutputEntity
import com.kotlinfoundation.koko.data.source.local.entity.HuddleHistoryEntity
import com.kotlinfoundation.koko.data.source.local.entity.PeerProfileEntity

// Keep the three retired starter entities as raw compatibility tables. Existing user data is preserved.
// Schema changes require a versioned migration; missing migrations fail without deleting data.
@Database(
    entities = [
        CanvasBranchEntity::class,
        CanvasAssetEntity::class,
        CanvasSavedWorkEntity::class,
        HuddleHistoryEntity::class,
        PeerProfileEntity::class,
        GenerationOutputEntity::class,
        CreditTransactionEntity::class,
        ExampleEntity::class,
    ],
    version = 5,
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun peerProfileDao(): PeerProfileDao

    abstract fun huddleHistoryDao(): HuddleHistoryDao

    abstract fun canvasSavedWorkDao(): CanvasSavedWorkDao

    abstract fun canvasAssetDao(): CanvasAssetDao

    abstract fun canvasBranchDao(): CanvasBranchDao
    // Add new DAOs above — make_local.sh inserts here.
}

// Each platform supplies the database path; Android/iOS/JVM all use bundled SQLite.
interface DatabaseProvider {
    fun provideAppDatabaseBuilder(): RoomDatabase.Builder<AppDatabase>
}

// Room generates the actual implementations; this is the IDE exemption prescribed in its KMP setup guide.
@Suppress("NO_ACTUAL_FOR_EXPECT", "KotlinNoActualForExpect")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}
