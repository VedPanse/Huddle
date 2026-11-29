package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.domain.model.drawing.Participant

/** Three open, linked arches form a small gathering around a shared center. */
@Composable
fun HuddleMark(
    modifier: Modifier = Modifier,
    color: Color = HuddleStyle.colors.accent,
) {
    Canvas(modifier) {
        val factor = minOf(size.width, size.height) / 64f
        scale(factor, pivot = Offset.Zero) {
            repeat(3) { index ->
                rotate(index * 120f, pivot = Offset(32f, 32f)) {
                    val arch =
                        Path().apply {
                            moveTo(14f, 37f)
                            cubicTo(6f, 27f, 16f, 9f, 31f, 11f)
                            cubicTo(46f, 9f, 53f, 23f, 45f, 34f)
                        }
                    drawPath(arch, color, style = Stroke(width = 5f, cap = StrokeCap.Round))
                }
            }
        }
    }
}

/** Quiet typographic identity; compact form leaves only the recognizable gathering mark. */
@Composable
fun HuddleWordmark(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        HuddleMark(Modifier.size(34.dp))
        if (!compact) {
            Text(
                "huddle",
                color = HuddleStyle.colors.ink,
                fontFamily = HuddleStyle.fontFamily,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-1.1).sp,
            )
        }
    }
}

/** Small, spaced labels establish hierarchy without a heavy heading or bright badge. */
@Composable
fun HuddleEyebrow(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier = modifier,
        color = HuddleStyle.colors.muted,
        fontFamily = HuddleStyle.fontFamily,
        fontSize = 10.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.7.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Overlapping initials represent actual admitted participants, with full accessible names. */
@Composable
fun HuddlePeople(
    participants: List<Participant>,
    modifier: Modifier = Modifier,
) {
    val fills = listOf(Color(0xFFEED3C3), Color(0xFFD5E0D0), Color(0xFFDCE2EA), Color(0xFFE9DFCC))
    Row(modifier, horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
        participants.take(4).forEachIndexed { index, participant ->
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(fills[index % fills.size])
                    .border(2.dp, HuddleStyle.colors.paper, CircleShape)
                    .semantics { contentDescription = participant.name },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    participant.name
                        .trim()
                        .take(1)
                        .uppercase(),
                    modifier = Modifier.clearAndSetSemantics {},
                    color = HuddlePalette.light.ink,
                    fontFamily = HuddleStyle.fontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
