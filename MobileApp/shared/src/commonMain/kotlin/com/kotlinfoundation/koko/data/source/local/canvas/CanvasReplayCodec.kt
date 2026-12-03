package com.kotlinfoundation.koko.data.source.local.canvas

import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplayStep
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Versioned local replay format, separate from native messages and current document checkpoints. */
object CanvasReplayCodec {
    const val MAX_BYTES = 8 * 1024 * 1024

    fun encode(replay: CanvasReplay): String =
        DrawingProtocol.json.encodeToString(replay.asResponse()).also {
            require(it.encodeToByteArray().size <= MAX_BYTES) { "The saved replay is too large." }
        }

    fun decode(value: String): CanvasReplay {
        require(value.encodeToByteArray().size in 1..MAX_BYTES) { "Invalid saved replay size." }
        val response = DrawingProtocol.json.decodeFromString<CanvasReplayResponse>(value)
        require(response.schemaVersion == 1 && response.steps.size <= CanvasReplay.MAX_STEPS) { "Unsupported saved replay." }
        val base = CanvasDocumentCodec.decode(response.base)
        val steps =
            response.steps.map { step ->
                val changes = CanvasDocumentCodec.decode(step.changes)
                require(changes.id == base.id && changes.revision == step.revision && changes.generation == step.generation)
                CanvasReplayStep(step.revision, step.generation, changes.elements, step.deleted.toSet(), step.title)
            }
        return CanvasReplay(base, steps).also { it.frame(it.frameCount - 1) }
    }

    /** Retains recent observations within both the transition count and serialized byte budget. */
    fun appendBounded(
        previous: CanvasReplay?,
        document: CanvasDocument,
    ): CanvasReplay {
        var replay = previous?.append(document) ?: CanvasReplay(document)
        while (true) {
            try {
                encode(replay)
                return replay
            } catch (error: IllegalArgumentException) {
                if (replay.steps.isEmpty()) throw error
                replay = replay.trimFirst()
            }
        }
    }

    private fun CanvasReplay.asResponse() =
        CanvasReplayResponse(
            base = CanvasDocumentCodec.encode(base),
            steps =
                steps.map { step ->
                    CanvasReplayStepResponse(
                        step.revision,
                        step.generation,
                        CanvasDocumentCodec.encode(CanvasDocument(base.id, step.revision, step.generation, step.changed)),
                        step.deleted.sorted(),
                        step.title,
                    )
                },
        )
}

@Serializable
private data class CanvasReplayResponse(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    @SerialName("base") val base: String,
    @SerialName("steps") val steps: List<CanvasReplayStepResponse>,
)

@Serializable
private data class CanvasReplayStepResponse(
    @SerialName("revision") val revision: Long,
    @SerialName("generation") val generation: Long,
    @SerialName("changes") val changes: String,
    @SerialName("deleted") val deleted: List<String>,
    @SerialName("title") val title: String? = null,
)
