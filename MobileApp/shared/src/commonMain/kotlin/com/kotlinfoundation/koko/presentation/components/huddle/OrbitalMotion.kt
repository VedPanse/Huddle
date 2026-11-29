package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal const val ORBITAL_STILL_PHASE = .14f
private const val FLOW_PERIOD_SECONDS = 12f
private const val FRAME_INTERVAL_NANOS = 16_000_000L

/**
 * A draw-only clock pauses with the lifecycle, honors reduced motion, and applies Compose's
 * infinite-animation testing policy. A fixed phase never starts an animation coroutine.
 */
@Composable
internal fun rememberOrbitalPhase(
    animated: Boolean,
    phaseOverride: Float?,
): State<Float> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val phase = remember { mutableFloatStateOf(ORBITAL_STILL_PHASE) }
    val fixedPhase = phaseOverride?.takeIf { it.isFinite() }?.let { ((it % 1f) + 1f) % 1f }
    LaunchedEffect(animated, fixedPhase, lifecycle) {
        if (!animated || fixedPhase != null) {
            phase.floatValue = fixedPhase ?: ORBITAL_STILL_PHASE
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val motionScale = currentCoroutineContext()[MotionDurationScale]
            snapshotFlow { motionScale?.scaleFactor ?: 1f }.collectLatest { factor ->
                if (!factor.isFinite() || factor <= 0f) {
                    phase.floatValue = ORBITAL_STILL_PHASE
                    return@collectLatest
                }
                var previousFrame: Long? = null
                while (currentCoroutineContext().isActive) {
                    val frame = withInfiniteAnimationFrameNanos { it }
                    val previous = previousFrame
                    if (previous == null) {
                        previousFrame = frame
                    } else if (frame - previous >= FRAME_INTERVAL_NANOS) {
                        val seconds = ((frame - previous) / 1_000_000_000.0).toFloat()
                        phase.floatValue = (phase.floatValue + seconds / (FLOW_PERIOD_SECONDS * factor)) % 1f
                        previousFrame = frame
                    }
                }
            }
        }
    }
    return if (fixedPhase != null) remember(fixedPhase) { mutableFloatStateOf(fixedPhase) } else phase
}

/**
 * The visible interior is a full-opacity fluid texture mesh. Broad translucent gel masses and
 * travelling highlights make its circulation readable at phone size within the first second.
 * A stationary outer rim preserves the original glass silhouette and specular lighting.
 */
@Composable
internal fun OrbitalFlowSurface(
    image: ImageBitmap,
    filter: ColorFilter?,
    palette: OrbitalMaterialPalette,
    phase: State<Float>,
    modifier: Modifier = Modifier,
    lowDetail: Boolean = false,
) {
    val paint =
        remember(image, filter) {
            Paint().apply {
                shader = ImageShader(image)
                colorFilter = filter
                isAntiAlias = true
                filterQuality = FilterQuality.Low
            }
        }
    Box(
        modifier.drawWithCache {
            val mesh = OrbitalFluidMesh(size, image.width, image.height, lowDetail)
            val boundary = Path().apply { addOval(Rect(center = mesh.center, radius = mesh.radius)) }
            onDrawBehind {
                val position = phase.value
                val angle = position * (2 * PI).toFloat()
                clipPath(boundary) {
                    drawIntoCanvas { it.drawVertices(mesh.vertices(position), BlendMode.Modulate, paint) }
                    repeat(GEL_MASS_COUNT) { index -> drawGelMass(palette, mesh.center, mesh.radius, angle, index) }
                    drawSphericalDepth(palette, mesh.center, mesh.radius, angle)
                }
            }
        },
    )
}

private fun DrawScope.drawGelMass(
    palette: OrbitalMaterialPalette,
    center: Offset,
    radius: Float,
    angle: Float,
    index: Int,
) {
    val local = angle + index * 2.0944f
    val origin = center + Offset(x = sin(local) * radius * .39f, y = cos(local * 2 + .4f) * radius * .31f)
    val width = radius * (.54f + .08f * sin(local * 2))
    val height = radius * (.61f + .08f * cos(local))
    // Each lobe fades completely at its own elliptical boundary. Overlapping fields create
    // an organic gel mass without clipping a nonzero gradient against a silhouette path.
    drawSoftGelField(
        origin = origin,
        width = width,
        height = height,
        rotation = sin(local) * 22f,
        light = palette.light.copy(alpha = .15f),
        liquid = palette.liquid.copy(alpha = .20f),
    )
    drawSoftGelField(
        origin = origin + Offset(x = cos(local) * width * .40f, y = sin(local * 2) * height * .26f),
        width = width * .63f,
        height = height * .69f,
        rotation = cos(local) * 31f,
        light = palette.light.copy(alpha = .065f),
        liquid = palette.liquid.copy(alpha = .10f),
    )
    val highlight = origin + Offset(x = cos(local * 2) * width * GEL_HIGHLIGHT_RADIUS_FRACTION, y = -height * .24f)
    drawCircle(
        brush =
            Brush.radialGradient(
                listOf(palette.light.copy(alpha = .13f), Color.Transparent),
                highlight,
                radius * GEL_HIGHLIGHT_RADIUS_FRACTION,
            ),
        radius = radius * GEL_HIGHLIGHT_RADIUS_FRACTION,
        center = highlight,
        blendMode = BlendMode.Screen,
    )
}

private fun DrawScope.drawSoftGelField(
    origin: Offset,
    width: Float,
    height: Float,
    rotation: Float,
    light: Color,
    liquid: Color,
) {
    withTransform(
        {
            translate(origin.x, origin.y)
            rotate(rotation, pivot = Offset.Zero)
            scale(width, height, pivot = Offset.Zero)
        },
    ) {
        drawCircle(
            brush =
                Brush.radialGradient(
                    0f to light,
                    GEL_LIQUID_STOP to liquid,
                    GEL_FADE_STOP to liquid.copy(alpha = liquid.alpha * GEL_LIQUID_STOP),
                    1f to Color.Transparent,
                    center = Offset.Zero,
                    radius = 1f,
                ),
            radius = 1f,
            center = Offset.Zero,
            blendMode = BlendMode.Screen,
        )
    }
}

private fun DrawScope.drawSphericalDepth(
    palette: OrbitalMaterialPalette,
    center: Offset,
    radius: Float,
    angle: Float,
) {
    val shadow = center + Offset(x = cos(angle) * radius * GEL_LIQUID_STOP, y = sin(angle * 2) * radius * .23f)
    drawCircle(
        brush =
            Brush.radialGradient(
                listOf(palette.shade.copy(alpha = GEL_LIQUID_STOP), Color.Transparent),
                shadow,
                radius * GEL_SHADOW_RADIUS_FRACTION,
            ),
        radius = radius * GEL_SHADOW_RADIUS_FRACTION,
        center = shadow,
        blendMode = BlendMode.Multiply,
    )
}

private const val GEL_HIGHLIGHT_RADIUS_FRACTION = .28f
private const val GEL_LIQUID_STOP = .30f
private const val GEL_FADE_STOP = .62f
private const val GEL_SHADOW_RADIUS_FRACTION = .68f
private const val GEL_MASS_COUNT = 3
