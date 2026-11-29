package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.orbital_emerald
import org.jetbrains.compose.resources.imageResource

/**
 * The original bundled glass sphere, with a chosen optical hue and continuous liquid convection.
 * [phaseOverride] is a normalized fixed phase for deterministic previews and render tests.
 * Small avatars remain still unless [animateSmall] is explicitly enabled. Inspection renders,
 * reduced motion, and background screens preserve their still-frame behavior.
 */
@Composable
fun OrbitalOrb(
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    color: OrbColor = OrbColor.EMERALD,
    animated: Boolean = true,
    phaseOverride: Float? = null,
    animateSmall: Boolean = false,
) {
    val image = imageResource(Res.drawable.orbital_emerald)
    val filter = remember(color, muted) { orbitalColorFilter(color, muted) }
    val palette = remember(color, muted) { orbitalMaterial(color, muted) }
    val inspecting = LocalInspectionMode.current
    BoxWithConstraints(modifier.size(224.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
        val diameter = minOf(maxWidth, maxHeight)
        val phase =
            rememberOrbitalPhase(
                animated = animated && (diameter >= 64.dp || animateSmall) && !inspecting,
                phaseOverride = phaseOverride ?: if (inspecting) ORBITAL_STILL_PHASE else null,
            )
        // Match the source's 78% sphere to Figma's 280px image within its 224px crop.
        Image(
            bitmap = image,
            contentDescription = null,
            modifier = Modifier.requiredSize(diameter * 1.25f),
            contentScale = ContentScale.Fit,
            colorFilter = filter,
        )
        OrbitalFlowSurface(image, filter, palette, phase, Modifier.fillMaxSize(), lowDetail = diameter < 64.dp)
    }
}

/** Compatibility entry point for the original decorative-art slot. */
@Composable
fun HuddleConnectionArt(modifier: Modifier = Modifier) = OrbitalOrb(modifier)
