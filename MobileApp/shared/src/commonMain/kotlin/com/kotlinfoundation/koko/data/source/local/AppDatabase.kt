package com.kotlinfoundation.koko.data.source.local

import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import com.kotlinfoundation.koko.data.source.local.dao.CanvasAssetDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasBranchDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasHuddleLineageDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasRecoveryCheckpointDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasSavedWorkDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasTransferCheckpointDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasTransferChunkDao
import com.kotlinfoundation.koko.data.source.local.dao.HuddleHistoryDao
import com.kotlinfoundation.koko.data.source.local.dao.PeerProfileDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasAssetEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasBranchEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasHuddleLineageEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasRecoveryCheckpointEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasTransferCheckpointEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasTransferChunkEntity
import com.kotlinfoundation.koko.data.source.local.entity.CreditTransactionEntity
import com.kotlinfoundation.koko.data.source.local.entity.ExampleEntity
import com.kotlinfoundation.koko.data.source.local.entity.GenerationOutputEntity
import com.kotlinfoundation.koko.data.source.local.entity.HuddleHistoryEntity
import com.kotlinfoundation.koko.data.source.local.entity.PeerProfileEntity

// Keep the three retired starter entities as raw compatibility tables. Existing user data is preserved.
// Schema changes require a versioned migration; missing migrations fail without deleting data.
@Database(
    entities = [
        CanvasRecoveryCheckpointEntity::class,
        CanvasTransferChunkEntity::class,
        CanvasHuddleLineageEntity::class,
        CanvasTransferCheckpointEntity::class,
        CanvasBranchEntity::class,
        CanvasAssetEntity::class,
        CanvasSavedWorkEntity::class,
        HuddleHistoryEntity::class,
        PeerProfileEntity::class,
        GenerationOutputEntity::class,
        CreditTransactionEntity::class,
        ExampleEntity::class,
    ],
    version = 6,
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun peerProfileDao(): PeerProfileDao

    abstract fun huddleHistoryDao(): HuddleHistoryDao

    abstract fun canvasSavedWorkDao(): CanvasSavedWorkDao

    abstract fun canvasAssetDao(): CanvasAssetDao

    abstract fun canvasBranchDao(): CanvasBranchDao

    abstract fun canvasTransferCheckpointDao(): CanvasTransferCheckpointDao

    abstract fun canvasHuddleLineageDao(): CanvasHuddleLineageDao

    abstract fun canvasTransferChunkDao(): CanvasTransferChunkDao

    abstract fun canvasRecoveryCheckpointDao(): CanvasRecoveryCheckpointDao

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
