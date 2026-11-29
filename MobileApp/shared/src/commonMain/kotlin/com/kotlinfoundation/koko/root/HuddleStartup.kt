package com.kotlinfoundation.koko.root

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.huddle_brand_name
import com.kotlinfoundation.koko.generated.resources.huddle_startup_frames
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.imageResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

private const val FRAME_COUNT = 50
private const val FRAME_SIZE = 240
private const val ATLAS_COLUMNS = 10

/** One common startup gate for every platform; navigation and interactive content begin after the draw-in. */
@Composable
internal fun HuddleStartup(content: @Composable () -> Unit) {
    var finished by remember { mutableStateOf(false) }
    if (finished) {
        content()
        return
    }

    val image = imageResource(Res.drawable.huddle_startup_frames)
    val frame = remember { Animatable(0f) }
    LaunchedEffect(image) {
        // Start only once the local image atlas has finished loading.
        if (image.width != FRAME_SIZE * ATLAS_COLUMNS || image.height != FRAME_SIZE * ATLAS_ROWS) return@LaunchedEffect
        val motionScale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        if (!motionScale.isFinite() || motionScale <= 0f) {
            frame.snapTo((FRAME_COUNT - 1).toFloat())
            delay(REDUCED_MOTION_HOLD_MILLIS.milliseconds)
        } else {
            frame.animateTo((FRAME_COUNT - 1).toFloat(), tween(DRAW_IN_DURATION_MILLIS, easing = LinearEasing))
            delay(FINAL_FRAME_HOLD_MILLIS.milliseconds)
        }
        finished = true
    }
    HuddleStartupArtwork(image, frame.value.toInt())
}

/** Pure startup artwork: the approved draw-in frame with the same Huddle wordmark on all targets. */
@Composable
internal fun HuddleStartupArtwork(
    image: ImageBitmap,
    frame: Int,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().background(Color.Black),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(WORDMARK_GAP.dp, Alignment.CenterVertically),
    ) {
        Canvas(Modifier.size(ARTWORK_SIZE.dp)) {
            if (image.width == FRAME_SIZE * ATLAS_COLUMNS && image.height == FRAME_SIZE * ATLAS_ROWS) {
                val index = frame.coerceIn(0, FRAME_COUNT - 1)
                drawImage(
                    image = image,
                    srcOffset = IntOffset(index % ATLAS_COLUMNS * FRAME_SIZE, index / ATLAS_COLUMNS * FRAME_SIZE),
                    srcSize = IntSize(FRAME_SIZE, FRAME_SIZE),
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
        Text(
            text = stringResource(Res.string.huddle_brand_name),
            color = Color(WORDMARK_ARGB),
            fontSize = WORDMARK_SIZE.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private const val ATLAS_ROWS = 5
private const val REDUCED_MOTION_HOLD_MILLIS = 400L
private const val DRAW_IN_DURATION_MILLIS = 2450
private const val FINAL_FRAME_HOLD_MILLIS = 50L
private const val WORDMARK_GAP = 12
private const val ARTWORK_SIZE = 144
private const val WORDMARK_SIZE = 24
private const val WORDMARK_ARGB = 0xFFFFF5E5
