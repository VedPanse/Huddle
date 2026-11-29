package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.designsystem.generated.resources.UiRes
import com.kotlinfoundation.koko.designsystem.generated.resources.ic_delete
import com.kotlinfoundation.koko.designsystem.generated.resources.ic_profile
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.orbital_chevron_left
import com.kotlinfoundation.koko.generated.resources.orbital_eraser
import com.kotlinfoundation.koko.generated.resources.orbital_layers_2
import com.kotlinfoundation.koko.generated.resources.orbital_link_2
import com.kotlinfoundation.koko.generated.resources.orbital_mouse_pointer_2
import com.kotlinfoundation.koko.generated.resources.orbital_move
import com.kotlinfoundation.koko.generated.resources.orbital_pencil
import com.kotlinfoundation.koko.generated.resources.orbital_share_2
import com.kotlinfoundation.koko.generated.resources.orbital_undo_2
import com.kotlinfoundation.koko.generated.resources.orbital_x
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/** Named vector assets keep control meaning independent of its color or rendered material. */
enum class OrbitalIcon {
    Pen,
    Pointer,
    Eraser,
    Undo,
    Share,
    Layers,
    Move,
    Close,
    Back,
    Link,
    People,
    Clear,
}

/** A native optical control with a dark center and precise, asymmetric reflected highlights. */
@Composable
fun OrbitalGlassButton(
    icon: OrbitalIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color = HuddleStyle.colors.green,
) {
    val hue = if (enabled) tint else HuddleStyle.colors.muted
    Box(
        modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .size(56.dp)
            .shadow(8.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .huddlePointer(enabled)
            .semantics {
                this.contentDescription = contentDescription
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) { opticalGlass(hue, selected, enabled) }
        OrbitalVectorIcon(
            icon = icon,
            modifier = Modifier.fillMaxSize(ICON_GLYPH_FRACTION),
            tint = HuddleStyle.colors.ink.copy(alpha = if (enabled) 1f else 0.5f),
        )
    }
}

/** The exact Lucide vectors used in Figma; existing kit icons cover the additional room actions. */
@Composable
fun OrbitalVectorIcon(
    icon: OrbitalIcon,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    tint: Color = HuddleStyle.colors.ink,
) {
    Icon(
        painter = painterResource(icon.resource()),
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint,
    )
}

private fun OrbitalIcon.resource(): DrawableResource =
    when (this) {
        OrbitalIcon.Pen -> Res.drawable.orbital_pencil
        OrbitalIcon.Pointer -> Res.drawable.orbital_mouse_pointer_2
        OrbitalIcon.Eraser -> Res.drawable.orbital_eraser
        OrbitalIcon.Undo -> Res.drawable.orbital_undo_2
        OrbitalIcon.Share -> Res.drawable.orbital_share_2
        OrbitalIcon.Layers -> Res.drawable.orbital_layers_2
        OrbitalIcon.Move -> Res.drawable.orbital_move
        OrbitalIcon.Close -> Res.drawable.orbital_x
        OrbitalIcon.Back -> Res.drawable.orbital_chevron_left
        OrbitalIcon.Link -> Res.drawable.orbital_link_2
        OrbitalIcon.People -> UiRes.drawable.ic_profile
        OrbitalIcon.Clear -> UiRes.drawable.ic_delete
    }

private fun DrawScope.opticalGlass(
    tint: Color,
    selected: Boolean,
    enabled: Boolean,
) {
    val radius = size.minDimension / 2
    val center = Offset(x = size.width / 2, y = size.height / 2)
    val rim = if (selected) tint else tint.copy(alpha = 0.65f)
    drawCircle(
        brush =
            Brush.linearGradient(
                listOf(rim.copy(alpha = 0.9f), Color(ICON_RIM_SHADE_ARGB), tint.copy(alpha = 0.5f)),
                start = Offset.Zero,
                end = Offset(x = size.width, y = size.height),
            ),
        radius = radius,
        center = center,
    )
    drawCircle(
        brush =
            Brush.radialGradient(
                listOf(tint.copy(alpha = if (selected) 0.36f else 0.16f), Color(ICON_SURFACE_SHADE_ARGB)),
                center = center + Offset(x = 0f, y = -radius * 0.3f),
                radius = radius * 1.2f,
            ),
        radius = radius - 2.dp.toPx(),
        center = center,
    )
    drawCircle(Color.White.copy(alpha = if (enabled) 0.18f else 0.08f), radius - 0.5.dp.toPx(), center, style = Stroke(0.7.dp.toPx()))
    reflectedHighlights(tint)
}

private fun DrawScope.reflectedHighlights(tint: Color) {
    drawOval(
        brush = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.25f), tint.copy(alpha = 0f))),
        topLeft = Offset(x = size.width * 0.12f, y = size.height * 0.08f),
        size = Size(width = size.width * 0.56f, height = size.height * 0.19f),
    )
    drawOval(
        brush = Brush.radialGradient(listOf(tint.copy(alpha = 0.45f), tint.copy(alpha = 0f))),
        topLeft = Offset(x = size.width * 0.43f, y = size.height * 0.86f),
        size = Size(width = size.width * 0.32f, height = size.height * 0.06f),
    )
}

private const val ICON_RIM_SHADE_ARGB = 0xFF15211D
private const val ICON_SURFACE_SHADE_ARGB = 0xFF07110E
private const val ICON_GLYPH_FRACTION = 0.4f
