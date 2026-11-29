package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.OrbColor

/** A deterministic material sheet; none of its orbs starts a live animation loop. */
@Preview(device = "spec:width=1440dp,height=720dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun OrbitalMaterialsPreview() {
    HuddleTheme {
        Column(
            Modifier.fillMaxSize().background(Color(MOTION_PREVIEW_BACKGROUND_ARGB)).padding(horizontal = 48.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Orbital / Material and motion", style = MaterialTheme.typography.titleLarge)
            Text(
                "Six optical palettes · Original texture · Deterministic inspection phases",
                style = MaterialTheme.typography.bodySmall,
                color = HuddleStyle.colors.muted,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                OrbColor.entries.forEach { color ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OrbitalOrb(Modifier.size(168.dp), color = color, animated = false, phaseOverride = FIRST_PREVIEW_PHASE)
                        Text(color.name, style = MaterialTheme.typography.labelSmall, color = HuddleStyle.colors.muted)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MaterialPhase(FIRST_PREVIEW_PHASE, "EMERALD / 0.14")
                MaterialPhase(SECOND_PREVIEW_PHASE, "EMERALD / 0.66")
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Internal convection", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "The silhouette stays still.\nLiquid texture, gel masses, and light circulate inside.",
                        style = MaterialTheme.typography.bodySmall,
                        color = HuddleStyle.colors.muted,
                    )
                    Text(
                        "12-second circulation / reduced-motion aware",
                        style = MaterialTheme.typography.labelSmall,
                        color = HuddleStyle.colors.muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun MaterialPhase(
    phase: Float,
    label: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OrbitalOrb(Modifier.size(224.dp), animated = false, phaseOverride = phase)
        Text(label, style = MaterialTheme.typography.labelSmall, color = HuddleStyle.colors.muted)
    }
}

private const val MOTION_PREVIEW_BACKGROUND_ARGB = 0xFF202320
private const val FIRST_PREVIEW_PHASE = .14f
private const val SECOND_PREVIEW_PHASE = .66f
