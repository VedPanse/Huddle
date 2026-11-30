package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.local.dao.CanvasAssetDao
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import com.kotlinfoundation.koko.domain.model.copyCanvasAssetBytes
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.immutableCanvasAssetBytes
import com.kotlinfoundation.koko.domain.model.ownedCanvasAssetBytes
import com.kotlinfoundation.koko.util.canvas.canvasSafeFilename
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import com.kotlinfoundation.koko.util.canvas.prepareCanvasImage
import com.kotlinfoundation.koko.util.canvas.readCanvasSource
import com.kotlinfoundation.koko.util.canvas.saveCanvasBytes
import com.kotlinfoundation.koko.util.canvas.validateCanvasAsset
import com.kotlinfoundation.koko.util.canvas.validateCanvasPng
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.name
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Local asset IO only. A manifest or file card never opens a file or writes a download. */
class CanvasAssetRepository(
    private val dao: CanvasAssetDao,
    private val backgroundExecutor: BackgroundExecutor,
) {
    private val edits = Mutex()

    suspend fun importPhoto(file: PlatformFile): Result<CanvasAsset> =
        backgroundExecutor.execute {
            val source = readCanvasSource(file, CanvasAssetLimits.MAX_SOURCE_BYTES)
            val prepared = prepareCanvasImage(source)
            val hash = canvasSha256(prepared.bytes)
            val name = canvasSafeFilename(file.name.substringBeforeLast('.', file.name) + ".jpg")
            val asset = CanvasAsset("asset-$hash", name, "image/jpeg", prepared.width, prepared.height, hash, prepared.bytes.toList())
            storeReceived(asset).getOrThrow()
            Result.success(asset)
        }

    suspend fun importFile(file: PlatformFile): Result<CanvasAsset> =
        backgroundExecutor.execute {
            val bytes = readCanvasSource(file, CanvasAssetLimits.MAX_FILE_BYTES)
            val name = canvasSafeFilename(file.name)
            val mime =
                when (name.substringAfterLast('.', "").lowercase()) {
                    "pdf" -> {
                        require(bytes.size >= 5 && bytes.copyOfRange(0, 5).decodeToString() == "%PDF-") { "This file is not a PDF." }
                        "application/pdf"
                    }

                    "txt" -> {
                        "text/plain"
                    }

                    else -> {
                        "application/octet-stream"
                    }
                }
            val hash = canvasSha256(bytes)
            val asset = CanvasAsset("asset-$hash", name, mime, 0, 0, hash, ownedCanvasAssetBytes(bytes), CanvasAssetKind.FILE)
            storeReceived(asset).getOrThrow()
            Result.success(asset)
        }

    /** Validation completes before the single BLOB upsert, so incomplete transfers never become assets. */
    suspend fun storeReceived(asset: CanvasAsset): Result<Unit> =
        backgroundExecutor.execute {
            val copy = asset.copy(bytes = asset.bytes.immutableCanvasAssetBytes())
            validateCanvasAsset(copy)
            edits.withLock {
                val old = dao.getById(copy.id)
                require(old == null || (old.sha256 == copy.sha256 && old.kind == copy.kind.name)) {
                    "This asset identifier is already used for different content."
                }
                dao.upsert(copy.toEntity())
            }
            Result.success(Unit)
        }

    suspend fun get(id: String): Result<CanvasAsset?> =
        backgroundExecutor.execute {
            Result.success(dao.getById(id)?.toModel()?.also(::validateCanvasAsset))
        }

    /** Lightweight durable readiness; no attachment bytes are read for progress polling. */
    suspend fun exists(id: String): Result<Boolean> =
        backgroundExecutor.execute {
            requireValidDrawingId(id)
            Result.success(dao.exists(id))
        }

    /** Resume preparation checks only durable PHOTO metadata; FILE bytes require an explicit save. */
    suspend fun requirePhotosAvailable(ids: Set<String>): Result<Unit> =
        backgroundExecutor.execute {
            validateAvailabilityIds(ids)
            if (ids.isNotEmpty()) {
                val available = dao.availableIds(ids.sorted(), CanvasAssetKind.PHOTO.name).toSet()
                require(available.containsAll(ids)) { "Some photos for this saved board are not stored on this device." }
            }
            Result.success(Unit)
        }

    /** FILE presence can be inspected without reading or transferring attachment bytes. */
    suspend fun availableFileIds(ids: Set<String>): Result<Set<String>> =
        backgroundExecutor.execute {
            validateAvailabilityIds(ids)
            Result.success(if (ids.isEmpty()) emptySet() else dao.availableIds(ids.sorted(), CanvasAssetKind.FILE.name).toSet())
        }

    private fun validateAvailabilityIds(ids: Set<String>) {
        require(ids.size <= MAX_SAVED_ASSETS) { "This saved board has too many media assets." }
        ids.forEach(::requireValidDrawingId)
    }

    /**
     * Only a deliberate action opens the save picker. [beforeSave] runs on the background context
     * after the asset is available, immediately before handing it to the platform. Picker cancellation is false.
     */
    suspend fun download(
        id: String,
        beforeSave: suspend () -> Unit = {},
    ): Result<Boolean> =
        backgroundExecutor.execute {
            val asset = get(id).getOrThrow() ?: error("This file has not finished downloading into Huddle yet.")
            currentCoroutineContext().ensureActive()
            beforeSave()
            currentCoroutineContext().ensureActive()
            Result.success(saveCanvasBytes(asset.bytes.copyCanvasAssetBytes(), asset.name))
        }

    /**
     * The shared renderer supplies PNG bytes; [beforeSave] guards the final validated platform handoff
     * on the background context. Neither a failed render nor a cancelled guard opens a destination.
     */
    suspend fun exportPng(
        name: String,
        beforeSave: suspend () -> Unit = {},
        render: suspend () -> ByteArray,
    ): Result<Boolean> =
        backgroundExecutor.execute {
            val bytes = render()
            validateCanvasPng(bytes)
            currentCoroutineContext().ensureActive()
            beforeSave()
            currentCoroutineContext().ensureActive()
            Result.success(saveCanvasBytes(bytes, canvasSafeFilename(name.substringBeforeLast('.', name) + ".png")))
        }
}

private const val MAX_SAVED_ASSETS = 256
