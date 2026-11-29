package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** The original central identity remains present; pending and admitted people orbit independently. */
@Composable
internal fun OrbitalPeopleOrbit(
    state: HuddleUiState,
    modifier: Modifier = Modifier,
) {
    val nearby = state.nearby ?: return
    val memberIds =
        state.room.participants
            .map { it.id }
            .toSet()
    val orbiting = nearbyIdentities(state).filter { it.selected || it.pending || it.profile.id in memberIds }
    val inspecting = LocalInspectionMode.current
    val phase =
        rememberOrbitalPhase(
            animated = orbiting.isNotEmpty() && !inspecting,
            phaseOverride = if (inspecting) ORBITAL_STILL_PHASE else null,
        )
    BoxWithConstraints(modifier.testTag("nearby-people-orbit")) {
        val centerX = maxWidth / 2
        val centerY = (maxHeight - if (maxHeight > 176.dp) 32.dp else 0.dp) / 2
        val radius = minOf(((maxWidth - 88.dp) / 2).coerceAtLeast(0.dp), 118.dp)
        CentralProfileOrb(nearby.profile?.orbColor ?: OrbColor.EMERALD, centerX, centerY)
        orbiting.forEachIndexed { index, person ->
            key(person.profile.id) {
                val status = person.status?.let { invitationStatusLabel(it) }
                val spacingAngle =
                    animateFloatAsState(
                        targetValue = (index * 2 * PI / orbiting.size).toFloat(),
                        animationSpec = tween(400),
                        label = "nearby orbit spacing",
                    )
                val angle = { (phase.value * 2 * PI).toFloat() + spacingAngle.value }
                OrbitingPerson(
                    profile = person.profile,
                    status = status,
                    angle = angle,
                    radius = radius,
                    modifier =
                        Modifier
                            .width(88.dp)
                            .offset {
                                val currentAngle = angle()
                                IntOffset(
                                    x = (centerX.toPx() + radius.toPx() * cos(currentAngle) - 44.dp.toPx()).roundToInt(),
                                    y = (centerY.toPx() + radius.toPx() * sin(currentAngle) - 22.dp.toPx()).roundToInt(),
                                )
                            }.testTag("nearby-orbit-${person.endpointId ?: person.profile.id}")
                            .semantics {
                                contentDescription = person.profile.displayName
                                status?.let { stateDescription = it }
                            },
                )
            }
        }
    }
}

@Composable
private fun CentralProfileOrb(
    color: OrbColor,
    centerX: Dp,
    centerY: Dp,
) {
    OrbitalOrb(
        Modifier
            .size(176.dp)
            .offset { IntOffset(x = (centerX - 88.dp).roundToPx(), y = (centerY - 88.dp).roundToPx()) }
            .testTag("nearby-center-orb"),
        color = color,
    )
}

@Composable
private fun OrbitingPerson(
    profile: PeerProfile,
    status: String?,
    angle: () -> Float,
    radius: Dp,
    modifier: Modifier,
) {
    Layout(
        modifier = modifier,
        content = {
            OrbitalOrb(Modifier.size(44.dp), color = profile.orbColor, animateSmall = true)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    profile.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                if (status != null) {
                    Text(
                        status,
                        style = MaterialTheme.typography.labelSmall,
                        color = HuddleStyle.colors.muted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val planetSize = 44.dp.roundToPx()
        val planet = measurables[0].measure(Constraints.fixed(planetSize, planetSize))
        val label = measurables[1].measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        val width = constraints.constrainWidth(88.dp.roundToPx())
        layout(width, planetSize) {
            planet.placeRelative((width - planet.width) / 2, 0)
            val currentAngle = angle()
            val orbitX = radius.toPx() * cos(currentAngle)
            val orbitY = radius.toPx() * sin(currentAngle)
            val gap = 6.dp.toPx()
            val centerRadius = 88.dp.toPx()
            val nearestLabelX = (abs(orbitX) - label.width / 2f).coerceAtLeast(0f)
            val clearanceY =
                if (nearestLabelX <
                    centerRadius
                ) {
                    sqrt(centerRadius * centerRadius - nearestLabelX * nearestLabelX) + gap
                } else {
                    0f
                }
            val labelTop =
                if (orbitY < 0f) {
                    minOf(orbitY - planetSize / 2f - gap - label.height, -clearanceY - label.height)
                } else {
                    maxOf(orbitY + planetSize / 2f + gap, clearanceY)
                }
            // Read motion during placement; labels remain outside the central planet's circle.
            label.placeRelative((width - label.width) / 2, (labelTop - orbitY + planetSize / 2f).roundToInt())
        }
    }
}
