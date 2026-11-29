package com.kotlinfoundation.koko.domain.model.canvas

import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard

/** Accepted shared content only. Tool selection, camera position, and edit drafts stay local. */
data class CanvasDocument(
    val id: String = "canvas",
    val revision: Long = 0,
    val generation: Long = 0,
    val elements: List<CanvasElement> = emptyList(),
) {
    init {
        requireCanvasId(id)
        require(revision >= 0 && generation in 0..revision) { "Invalid canvas revision." }
        require(
            elements.size <= CanvasLimits.MAX_ELEMENTS && elements
                .map {
                    it.id
                }.distinct()
                .size == elements.size,
        ) { "The canvas contains too many elements or duplicate identifiers." }
        require(
            elements.sumOf {
                (it.content as? CanvasContent.Ink)?.points?.size ?: 0
            } <= CanvasLimits.MAX_TOTAL_POINTS,
        ) { "The canvas contains too much ink." }
    }

    val assetIds: Set<String> get() =
        elements
            .mapNotNull {
                when (val content = it.content) {
                    is CanvasContent.Photo -> content.assetId
                    is CanvasContent.FileCard -> content.assetId
                    else -> null
                }
            }.toSet()

    companion object {
        /** Preserves the original 4:3 coordinate system and line widths without flattening old work. */
        fun fromLegacy(
            board: DrawingBoard,
            id: String = "canvas",
        ): CanvasDocument =
            CanvasDocument(
                id = id,
                revision = board.revision,
                generation = board.generation,
                elements =
                    board.strokes.mapIndexed { index, stroke ->
                        CanvasElement(
                            id = stroke.id,
                            authorId = stroke.authorId,
                            bounds = CanvasBounds(0.0, 0.0, 1024.0, 768.0),
                            content =
                                CanvasContent.Ink(
                                    stroke.points.map { CanvasPoint(it.x.toDouble(), it.y.toDouble()) },
                                    stroke.colorArgb,
                                    stroke.width.toDouble() * 1024,
                                ),
                            zIndex = index,
                            version = 1,
                        )
                    },
            )
    }
}

/** A bounded, individually revisioned object; IDs survive editing, grouping, undo, and persistence. */
data class CanvasElement(
    val id: String,
    val authorId: String,
    val bounds: CanvasBounds,
    val content: CanvasContent,
    val rotationDegrees: Double = 0.0,
    val zIndex: Int = 0,
    val version: Long = 0,
    val groupId: String? = null,
) {
    init {
        requireCanvasId(id)
        requireCanvasId(authorId)
        groupId?.let(::requireCanvasId)
        require(rotationDegrees.isFinite() && kotlin.math.abs(rotationDegrees) <= 1_000_000 && version >= 0) {
            "Invalid canvas element transform or version."
        }
    }
}

/** Typed payloads keep the shared renderer and host validation explicit. No payload embeds files. */
sealed interface CanvasContent {
    /** Points are local normalized coordinates within the element bounds; width is in world units. */
    data class Ink(
        val points: List<CanvasPoint>,
        val colorArgb: Long,
        val width: Double,
    ) : CanvasContent {
        init {
            require(
                points.size in 1..CanvasLimits.MAX_POINTS_PER_INK && points.all { it.x in 0.0..1.0 && it.y in 0.0..1.0 },
            ) { "Invalid ink points." }
            requireCanvasColor(colorArgb)
            require(width.isFinite() && width in 0.01..10_000.0) { "Invalid ink width." }
        }
    }

    data class Text(
        val text: String,
        val colorArgb: Long = 0xFFF8F9F7,
        val fontSize: Double = 24.0,
    ) : CanvasContent {
        init {
            require(text.length <= CanvasLimits.MAX_TEXT_LENGTH && fontSize.isFinite() && fontSize in 4.0..512.0) { "Invalid text." }
            requireCanvasColor(colorArgb)
        }
    }

    data class Note(
        val text: String,
        val colorArgb: Long = 0xFFF7D28C,
    ) : CanvasContent {
        init {
            require(text.length <= CanvasLimits.MAX_TEXT_LENGTH) { "The note is too long." }
            requireCanvasColor(colorArgb)
        }
    }

    data class Photo(
        val assetId: String,
        val crop: CanvasCrop = CanvasCrop(),
    ) : CanvasContent {
        init {
            requireCanvasId(assetId)
        }
    }

    data class FileCard(
        val assetId: String,
        val name: String,
        val mimeType: String,
        val sizeBytes: Long,
    ) : CanvasContent {
        init {
            requireCanvasId(assetId)
            require(
                name.isNotBlank() && name.length <= 160 &&
                    name.none {
                        it < ' '
                    } && mimeType.length in 1..100 && sizeBytes in 1..2_097_152,
            ) { "Invalid shared file." }
        }
    }

    data class Shape(
        val kind: CanvasShapeKind,
        val fillArgb: Long = 0x00FFFFFF,
        val strokeArgb: Long = 0xFFA9F4C5,
        val strokeWidth: Double = 3.0,
    ) : CanvasContent {
        init {
            requireCanvasColor(fillArgb)
            requireCanvasColor(strokeArgb)
            require(strokeWidth.isFinite() && strokeWidth in 0.0..1_000.0) { "Invalid shape outline." }
        }
    }

    data class Frame(
        val title: String,
    ) : CanvasContent {
        init {
            require(title.length <= 160) { "The frame title is too long." }
        }
    }

    data class Widget(
        val widget: CanvasWidget,
    ) : CanvasContent

    data class Activity(
        val activityId: String,
        val kind: String = "draw_guess",
    ) : CanvasContent {
        init {
            requireCanvasId(activityId)
            require(kind.length in 1..48 && kind.all { it.isLetterOrDigit() || it == '_' }) { "Invalid activity kind." }
        }
    }
}

enum class CanvasShapeKind { RECTANGLE, ELLIPSE, LINE, ARROW }

/** Small shared activities with bounded state, rather than independent editor subsystems. */
sealed interface CanvasWidget {
    data class Vote(
        val question: String,
        val options: List<String>,
        val votes: Map<String, Int> = emptyMap(),
    ) : CanvasWidget {
        init {
            require(
                question.length in 1..240 && options.size in 2..8 && options.all { it.isNotBlank() && it.length <= 120 },
            ) { "Invalid vote." }
            require(votes.size <= 8 && votes.all { (id, option) -> id.isNotBlank() && option in options.indices }) { "Invalid votes." }
        }
    }

    data class Timer(
        val durationSeconds: Int = 60,
        val startedAtMillis: Long? = null,
    ) : CanvasWidget {
        init {
            require(durationSeconds in 1..86_400 && (startedAtMillis == null || startedAtMillis >= 0)) { "Invalid timer." }
        }
    }

    data class Dice(
        val value: Int = 1,
    ) : CanvasWidget {
        init {
            require(value in 1..6) { "Invalid die value." }
        }
    }

    data class Sticker(
        val emoji: String,
    ) : CanvasWidget {
        init {
            require(emoji.isNotBlank() && emoji.length <= 32) { "Invalid sticker." }
        }
    }
}
