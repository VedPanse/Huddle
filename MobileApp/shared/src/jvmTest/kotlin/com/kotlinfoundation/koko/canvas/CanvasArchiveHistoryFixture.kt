package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.Dispatchers
import java.nio.file.Files

/** Each reopen replaces Room and its repository; former membership cannot survive through an in-memory journal cache. */
internal class CanvasArchiveHistoryFixture {
    private val directory = Files.createTempDirectory("huddle-archive-history")
    private val path = directory.resolve("canvas.db")
    var database = openBranchDatabase(path)
        private set

    val storage: CanvasStorageRepository
        get() = CanvasStorageRepository(database.canvasSavedWorkDao(), BackgroundExecutor(Dispatchers.Default, reportError = {})) { 2_000 }

    fun reopen() {
        database.close()
        database = openBranchDatabase(path)
    }

    fun close() {
        database.close()
        directory.toFile().deleteRecursively()
    }
}

internal suspend fun withArchiveHistoryDatabase(action: suspend CanvasArchiveHistoryFixture.() -> Unit) {
    val fixture = CanvasArchiveHistoryFixture()
    try {
        fixture.action()
    } finally {
        fixture.close()
    }
}

internal fun archiveHistoryDocument(revision: Long = 1): CanvasDocument =
    CanvasDocument(
        "accepted-archive",
        revision = revision,
        elements =
            listOf(
                CanvasElement(
                    "shared-note",
                    "former",
                    CanvasBounds(20.0, 30.0, 180.0, 120.0),
                    CanvasContent.Note("Keep our shared work"),
                    version = revision,
                ),
            ),
    )

internal fun archiveHistoryPeople(): List<Participant> =
    listOf(
        Participant("owner", "Earlier owner name"),
        Participant("former", "Former collaborator"),
        Participant("active", "Earlier active name"),
    )

internal fun archiveHistoryWork(
    document: CanvasDocument = archiveHistoryDocument(),
    participants: List<Participant> = archiveHistoryPeople(),
    kind: CanvasSavedWorkKind = CanvasSavedWorkKind.HUDDLE,
): CanvasSavedWork =
    CanvasSavedWork(
        document.id,
        "Design sketches",
        kind,
        "owner",
        participants,
        CanvasDocumentCodec.encode(document),
        100,
        100,
    )
