package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.designsystem.theme.HuddleFontFamily
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer

@Composable
internal fun CanvasMenuRow(
    label: String,
    icon: CanvasChromeIcon,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    trailing: Boolean = false,
) {
    val ink =
        when {
            !enabled -> Color(0xFF808084)
            destructive -> Color(0xFFFF7974)
            else -> Color(0xFFF1F1F4)
        }
    Row(
        modifier
            .fillMaxWidth()
            .huddlePointer(enabled)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CanvasChromeGlyph(icon, ink, Modifier.size(19.dp))
        Text(label, Modifier.weight(1f), color = ink, fontFamily = HuddleFontFamily, fontSize = 15.sp)
        if (trailing) {
            CanvasChromeGlyph(
                CanvasChromeIcon.BACK,
                ink.copy(alpha = 0.55f),
                Modifier.size(13.dp).rotate(TRAILING_MENU_ARROW_ROTATION),
            )
        }
    }
}

@Composable
internal fun CanvasMenuDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 8.dp), color = Color.White.copy(alpha = 0.14f))
}

private const val TRAILING_MENU_ARROW_ROTATION = 180f
