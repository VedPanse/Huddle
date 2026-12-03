package com.kotlinfoundation.koko.data.source.local

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.entity.PeerProfileEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.di.nearbyPlatformModule
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.koin.dsl.koinApplication
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Exercises the actual desktop binding and Room file, without changing system properties or user data. */
class DesktopDatabaseProviderTest {
    @Test
    fun `desktop DI uses the durable provider without starting a radio or opening a database`() {
        val application = koinApplication { modules(nearbyPlatformModule) }
        try {
            assertIs<DatabaseProviderImpl>(application.koin.get<DatabaseProvider>())
        } finally {
            application.close()
        }
    }

    @Test
    fun `desktop storage locations preserve existing mac windows and linux installations`() {
        val home = File("profile-root").absolutePath
        val local = File("local-app-data").absolutePath
        assertEquals(
            File(home, "Library/Application Support/com.kotlinfoundation.koko"),
            desktopDatabaseDirectory(home, "Mac OS X", local),
        )
        assertEquals(File(local, "com.kotlinfoundation.koko"), desktopDatabaseDirectory(home, "Windows 11", local))
        assertEquals(File(home, "com.kotlinfoundation.koko"), desktopDatabaseDirectory(home, "Windows 11", null))
        assertEquals(File(home, ".local/share/com.kotlinfoundation.koko"), desktopDatabaseDirectory(home, "Linux", local))
    }

    @Test
    fun `the established database retains the same profile and archive when the provider is recreated`() =
        runTest {
            val root = Files.createTempDirectory("huddle-desktop-database").toFile()
            val directory = File(root, "application-data")
            val executor = BackgroundExecutor(Dispatchers.Default, reportError = {})
            try {
                val first = open(directory)
                val profile = PeerProfileEntity(id = "same-person", displayName = "Ved", orbColor = "lava")
                val archived = previousHuddle(profile.id)
                try {
                    first.peerProfileDao().upsert(profile)
                    CanvasStorageRepository(first.canvasSavedWorkDao(), executor) { 0 }.save(archived).getOrThrow()
                } finally {
                    first.close()
                }
                assertTrue(File(directory, "huddle-nearby.db").isFile)
                val reopened = open(directory)
                try {
                    assertEquals(profile.toModel(), assertNotNull(reopened.peerProfileDao().getOwn()).toModel())
                    assertEquals(archived, CanvasStorageRepository(reopened.canvasSavedWorkDao(), executor).get(archived.id).getOrThrow())
                } finally {
                    reopened.close()
                }
            } finally {
                root.deleteRecursively()
            }
        }

    @Test
    fun `an unavailable data directory fails without creating a replacement database`() {
        val file = Files.createTempFile("huddle-storage-conflict", ".txt").toFile()
        val content = "Preserve this existing file"
        try {
            file.writeText(content)
            val failure = assertFailsWith<IllegalStateException> { DatabaseProviderImpl(file).provideAppDatabaseBuilder() }
            assertEquals("Could not create local profile storage.", failure.message)
            assertEquals(content, file.readText())
        } finally {
            file.delete()
        }
    }

    private fun open(directory: File): AppDatabase =
        DatabaseProviderImpl(directory)
            .provideAppDatabaseBuilder()
            .addMigrations(
                profileMigration,
                orbitalHistoryMigration,
                canvasWorkspaceMigration,
                canvasBranchMigration,
                canvasRecoveryMigration,
            ).setQueryCoroutineContext(Dispatchers.Default)
            .build()

    private fun previousHuddle(ownerId: String): CanvasSavedWork =
        CanvasSavedWork(
            id = "previous-huddle",
            title = "Yesterday's canvas",
            kind = CanvasSavedWorkKind.HUDDLE,
            ownerId = ownerId,
            participants = listOf(Participant(ownerId, "Ved"), Participant("another-person", "Alex")),
            documentJson = CanvasDocumentCodec.encode(CanvasDocument(id = "previous-huddle")),
            startedAtEpochMillis = 0,
            updatedAtEpochMillis = 0,
        )
}
