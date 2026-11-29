package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.VertexMode
import androidx.compose.ui.graphics.Vertices
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A fixed triangle surface with moving UVs. The curl of a smoothly bounded stream function
 * creates counterflowing liquid cells without rotating the sphere or pulling in black edge pixels.
 * Geometry, white vertex colors, indices, radial windows, and image coordinates are cached.
 */
internal class OrbitalFluidMesh(
    size: Size,
    imageWidth: Int,
    imageHeight: Int,
    lowDetail: Boolean = false,
) {
    private val segments = if (lowDetail || size.minDimension <= 128f) 16 else 32
    val radius = size.minDimension * .464f
    val center = Offset(x = size.width / 2, y = size.height / 2 - size.minDimension * .008f)
    private val points = ArrayList<FluidPoint>((segments + 1) * (segments + 1))
    private val positions = ArrayList<Offset>((segments + 1) * (segments + 1))
    private val colors: List<Color>
    private val indices: List<Int>
    private val imageScaleX = imageWidth / (size.minDimension * 1.25f)
    private val imageScaleY = imageHeight / (size.minDimension * 1.25f)
    private var cachedPhase = Float.NaN
    private var cachedVertices: Vertices? = null

    init {
        val imageSide = size.minDimension * 1.25f
        val origin = Offset(x = (size.width - imageSide) / 2, y = (size.height - imageSide) / 2)
        for (row in 0..segments) {
            for (column in 0..segments) {
                val x = column * 2f / segments - 1f
                val y = row * 2f / segments - 1f
                val position = center + Offset(x = x * radius, y = y * radius)
                val inside = (1f - x * x - y * y).coerceAtLeast(0f)
                positions.add(position)
                points.add(
                    FluidPoint(
                        x = x,
                        y = y,
                        texture = Offset(x = (position.x - origin.x) * imageScaleX, y = (position.y - origin.y) * imageScaleY),
                        window = inside * inside,
                        windowX = -4f * x * inside,
                        windowY = -4f * y * inside,
                    ),
                )
            }
        }
        colors = List(positions.size) { Color.White }
        indices =
            buildList(segments * segments * VERTICES_PER_MESH_CELL) {
                for (row in 0 until segments) {
                    for (column in 0 until segments) {
                        val first = row * (segments + 1) + column
                        add(first)
                        add(first + 1)
                        add(first + segments + 1)
                        add(first + 1)
                        add(first + segments + 2)
                        add(first + segments + 1)
                    }
                }
            }
    }

    /** Source coordinates move at full texture opacity; the geometric surface remains fixed. */
    fun vertices(phase: Float): Vertices {
        cachedVertices?.takeIf { phase == cachedPhase }?.let { return it }
        val angle = phase * (2 * PI).toFloat()
        val textureCoordinates =
            points.map { point ->
                val ax = FIRST_WAVE * point.x + angle
                val ay = FIRST_WAVE * point.y - angle
                val bx = SECOND_WAVE * point.x - angle * 2 + .6f
                val by = SECOND_WAVE * point.y + angle + .8f
                val sinAX = sin(ax)
                val sinAY = sin(ay)
                val sinBX = sin(bx)
                val sinBY = sin(by)
                val stream = sinAX * sinAY / FIRST_WAVE + SECOND_STRENGTH * sinBX * sinBY / SECOND_WAVE
                val streamX = cos(ax) * sinAY + SECOND_STRENGTH * cos(bx) * sinBY
                val streamY = sinAX * cos(ay) + SECOND_STRENGTH * sinBX * cos(by)
                val flowX = point.window * streamY + point.windowY * stream
                val flowY = -(point.window * streamX + point.windowX * stream)
                point.texture - Offset(x = flowX * radius * FLOW_AMPLITUDE * imageScaleX, y = flowY * radius * FLOW_AMPLITUDE * imageScaleY)
            }
        return Vertices(VertexMode.Triangles, positions, textureCoordinates, colors, indices).also {
            cachedPhase = phase
            cachedVertices = it
        }
    }

    private data class FluidPoint(
        val x: Float,
        val y: Float,
        val texture: Offset,
        val window: Float,
        val windowX: Float,
        val windowY: Float,
    )

    private companion object {
        const val FIRST_WAVE = 2.35f
        const val SECOND_WAVE = 4.1f
        const val SECOND_STRENGTH = .38f
        const val FLOW_AMPLITUDE = .105f
    }
}

private const val VERTICES_PER_MESH_CELL = 6
