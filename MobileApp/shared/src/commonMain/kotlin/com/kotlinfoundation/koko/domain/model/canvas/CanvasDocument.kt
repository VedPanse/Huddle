package com.kotlinfoundation.koko.domain.model.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard

/** Accepted shared content only. Tool selection, camera position, and edit drafts stay local. */
data class CanvasDocument(
    val id: String = "canvas",
    val revision: Long = 0,
    val generation: Long = 0,
    val elements: List<CanvasElement> = emptyList(),
    val title: String = "",
) {
    init {
        requireCanvasId(id)
        require(title.isEmpty() || isValidTitle(title)) { "Invalid huddle name." }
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
        require(assetIds.size <= CanvasLimits.MAX_ASSETS) { "A canvas supports up to 256 distinct photos and files." }
    }

    val assetIds: Set<String>
        get() = elements.canvasAssetIds

    companion object {
        const val MAX_TITLE_LENGTH = 80

        fun isValidTitle(title: String): Boolean =
            title.isNotBlank() && title.length <= MAX_TITLE_LENGTH && title == title.trim() &&
                title.none { it.isISOControl() || it == '\u2028' || it == '\u2029' }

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
                            bounds = CanvasBounds(0.0, 0.0, LEGACY_BOARD_WIDTH, LEGACY_BOARD_HEIGHT),
                            content =
                                CanvasContent.Ink(
                                    stroke.points.map { CanvasPoint(it.x.toDouble(), it.y.toDouble()) },
                                    stroke.colorArgb,
                                    stroke.width.toDouble() * LEGACY_STROKE_WIDTH_SCALE,
                                ),
                            zIndex = index,
                            version = 1,
                        )
                    },
            )
    }
}

/** One media identity counts once even when several objects reuse its durable bytes. */
internal val List<CanvasElement>.canvasAssetIds: Set<String>
    get() =
        mapNotNull { element ->
            when (val content = element.content) {
                is CanvasContent.Photo -> content.assetId
                is CanvasContent.FileCard -> content.assetId
                else -> null
            }
        }.toSet()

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
        require(rotationDegrees.isFinite() && kotlin.math.abs(rotationDegrees) <= MAX_ELEMENT_ROTATION_DEGREES && version >= 0) {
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
        val nib: CanvasInkNib = CanvasInkNib.PEN,
        /** Indices that start a new disconnected path after part of this stroke has been erased. */
        val breaks: List<Int> = emptyList(),
    ) : CanvasContent {
        init {
            require(
                breaks.size < points.size &&
                    breaks.indices.all { index ->
                        breaks[index] in 1 until points.size && (index == 0 || breaks[index - 1] < breaks[index])
                    },
            ) { "Invalid ink path breaks." }
            require(
                points.size in 1..CanvasLimits.MAX_POINTS_PER_INK && points.all { it.x in 0.0..1.0 && it.y in 0.0..1.0 },
            ) { "Invalid ink points." }
            requireCanvasColor(colorArgb)
            require(width.isFinite() && width in MIN_INK_WIDTH..MAX_INK_WIDTH) { "Invalid ink width." }
        }
    }

    data class Text(
        val text: String,
        val colorArgb: Long = 0xFFF8F9F7,
        val fontSize: Double = 24.0,
    ) : CanvasContent {
        init {
            require(
                text.length <= CanvasLimits.MAX_TEXT_LENGTH && fontSize.isFinite() && fontSize in MIN_FONT_SIZE..MAX_FONT_SIZE,
            ) { "Invalid text." }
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
        val adjustments: CanvasPhotoAdjustments = CanvasPhotoAdjustments(),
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
                name.isNotBlank() && name.length <= MAX_FILE_NAME_LENGTH &&
                    name.none {
                        it < ' '
                    } && mimeType.length in 1..MAX_FILE_MIME_TYPE_LENGTH && sizeBytes in 1..CanvasAssetLimits.MAX_FILE_BYTES,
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
            require(strokeWidth.isFinite() && strokeWidth in 0.0..MAX_SHAPE_OUTLINE_WIDTH) { "Invalid shape outline." }
        }
    }

    data class Frame(
        val title: String,
    ) : CanvasContent {
        init {
            require(title.length <= MAX_FRAME_TITLE_LENGTH) { "The frame title is too long." }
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
            require(
                kind.length in 1..MAX_ACTIVITY_KIND_LENGTH && kind.all { it.isLetterOrDigit() || it == '_' },
            ) { "Invalid activity kind." }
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
                question.length in 1..MAX_VOTE_QUESTION_LENGTH && options.size in 2..MAX_VOTE_OPTIONS &&
                    options.all { it.isNotBlank() && it.length <= MAX_VOTE_OPTION_LENGTH },
            ) { "Invalid vote." }
            require(
                votes.size <= MAX_WIDGET_PARTICIPANTS &&
                    votes.all { (id, option) ->
                        id.isNotBlank() && option in options.indices
                    },
            ) { "Invalid votes." }
        }
    }

    data class Timer(
        val durationSeconds: Int = 60,
        val startedAtMillis: Long? = null,
    ) : CanvasWidget {
        init {
            require(durationSeconds in 1..MAX_TIMER_SECONDS && (startedAtMillis == null || startedAtMillis >= 0)) { "Invalid timer." }
        }
    }

    data class Dice(
        val value: Int = 1,
    ) : CanvasWidget {
        init {
            require(value in 1..DIE_SIDES) { "Invalid die value." }
        }
    }

    data class Sticker(
        val emoji: String,
    ) : CanvasWidget {
        init {
            require(emoji.isNotBlank() && emoji.length <= MAX_STICKER_LENGTH) { "Invalid sticker." }
        }
    }
}

private const val LEGACY_BOARD_WIDTH = 1024.0
private const val LEGACY_BOARD_HEIGHT = 768.0
private const val LEGACY_STROKE_WIDTH_SCALE = 1024
private const val MAX_ELEMENT_ROTATION_DEGREES = 1_000_000
private const val MIN_INK_WIDTH = 0.01
private const val MAX_INK_WIDTH = 10_000.0
private const val MIN_FONT_SIZE = 4.0
private const val MAX_FONT_SIZE = 512.0
private const val MAX_FILE_NAME_LENGTH = 160
private const val MAX_FILE_MIME_TYPE_LENGTH = 100
private const val MAX_SHAPE_OUTLINE_WIDTH = 1_000.0
private const val MAX_FRAME_TITLE_LENGTH = 160
private const val MAX_ACTIVITY_KIND_LENGTH = 48
private const val MAX_VOTE_QUESTION_LENGTH = 240
private const val MAX_VOTE_OPTIONS = 8
private const val MAX_VOTE_OPTION_LENGTH = 120
private const val MAX_WIDGET_PARTICIPANTS = 8
private const val MAX_TIMER_SECONDS = 86_400
private const val DIE_SIDES = 6
private const val MAX_STICKER_LENGTH = 32
