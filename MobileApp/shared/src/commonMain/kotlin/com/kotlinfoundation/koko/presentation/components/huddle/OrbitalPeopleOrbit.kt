package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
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
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.nearby_connect_person
import com.kotlinfoundation.koko.generated.resources.nearby_invited
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A compact, horizontally scrollable directory; selecting a person still only sends an invitation. */
@Composable
internal fun OrbitalPeopleRail(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
) {
    val nearby = state.nearby ?: return
    val members =
        state.room.participants
            .map { it.id }
            .toSet()
    val invited = stringResource(Res.string.nearby_invited)
    LazyRow(
        Modifier.fillMaxWidth().testTag("nearby-people-rail"),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
    ) {
        items(nearby.people, key = { it.profile.id }) { person ->
            val pending = person.endpointId in nearby.outgoingInvitations && person.profile.id !in members
            val member = person.profile.id in members
            val canInvite = !state.isWorking && !pending && !member && (!state.hasRoom || state.room.isHost)
            val description = stringResource(Res.string.nearby_connect_person, person.profile.displayName)
            Surface(
                onClick = { onEvent(HuddleUiEvent.PeerSelected(person.endpointId)) },
                enabled = canInvite,
                color = Color.Transparent,
                modifier =
                    Modifier.width(56.dp).height(84.dp).huddlePointer(canInvite).semantics {
                        contentDescription = description
                        selected = pending || member
                        if (pending) stateDescription = invited
                    },
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OrbitalOrb(Modifier.size(56.dp), color = person.profile.orbColor, animateSmall = true)
                    Text(
                        person.profile.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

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
    val orbiting = nearby.people.filter { it.endpointId in nearby.outgoingInvitations || it.profile.id in memberIds }
    val inspecting = LocalInspectionMode.current
    val phase =
        rememberOrbitalPhase(
            animated = orbiting.isNotEmpty() && !inspecting,
            phaseOverride = if (inspecting) ORBITAL_STILL_PHASE else null,
        )
    val invited = stringResource(Res.string.nearby_invited)
    BoxWithConstraints(modifier.testTag("nearby-people-orbit")) {
        val centerX = maxWidth / 2
        val centerY = (maxHeight - if (maxHeight > 176.dp) 32.dp else 0.dp) / 2
        val radius = minOf(((maxWidth - 88.dp) / 2).coerceAtLeast(0.dp), 118.dp)
        OrbitalOrb(
            Modifier
                .size(
                    176.dp,
                ).offset { IntOffset((centerX - 88.dp).roundToPx(), (centerY - 88.dp).roundToPx()) }
                .testTag("nearby-center-orb"),
            color = nearby.profile?.orbColor ?: OrbColor.EMERALD,
        )
        orbiting.forEachIndexed { index, person ->
            key(person.profile.id) {
                val pending = person.endpointId in nearby.outgoingInvitations && person.profile.id !in memberIds
                val spacingAngle =
                    animateFloatAsState(
                        targetValue = (index * 2 * PI / orbiting.size).toFloat(),
                        animationSpec = tween(400),
                        label = "nearby orbit spacing",
                    )
                val angle = { (phase.value * 2 * PI).toFloat() + spacingAngle.value }
                OrbitingPerson(
                    person = person,
                    pending = pending,
                    angle = angle,
                    radius = radius,
                    modifier =
                        Modifier
                            .width(88.dp)
                            .offset {
                                val currentAngle = angle()
                                IntOffset(
                                    (centerX.toPx() + radius.toPx() * cos(currentAngle) - 44.dp.toPx()).roundToInt(),
                                    (centerY.toPx() + radius.toPx() * sin(currentAngle) - 22.dp.toPx()).roundToInt(),
                                )
                            }.testTag("nearby-orbit-${person.endpointId}")
                            .semantics {
                                contentDescription = person.profile.displayName
                                if (pending) stateDescription = invited
                            },
                )
            }
        }
    }
}

@Composable
private fun OrbitingPerson(
    person: NearbyPerson,
    pending: Boolean,
    angle: () -> Float,
    radius: Dp,
    modifier: Modifier,
) {
    Layout(
        modifier = modifier,
        content = {
            OrbitalOrb(Modifier.size(44.dp), color = person.profile.orbColor, animateSmall = true)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    person.profile.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                if (pending) {
                    Text(
                        stringResource(Res.string.nearby_invited),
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
