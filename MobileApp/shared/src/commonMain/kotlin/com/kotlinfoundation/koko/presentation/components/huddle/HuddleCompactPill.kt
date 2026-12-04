package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleNoticeBlue
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGlassScene
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGlassSurface
import com.kotlinfoundation.koko.presentation.components.canvas.canvasGlassSource

@Composable
internal fun HuddleCompactPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.huddlePointer(enabled),
        contentPadding = PaddingValues(0.dp),
    ) {
        val opacity = Modifier.alpha(if (enabled) 1f else 0.5f)
        if (primary) {
            Text(
                label,
                color = Color.White,
                modifier =
                    opacity
                        .background(HuddleNoticeBlue, CircleShape)
                        .padding(horizontal = 15.dp, vertical = 6.dp),
            )
        } else {
            CanvasGlassSurface(opacity, cornerRadius = 50.dp, tintColor = Color.White.copy(alpha = 0.045f)) {
                Text(label, color = Color.White, modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp))
            }
        }
    }
}

/** Records the page background separately so the button can blur it without capturing its own label. */
@Composable
internal fun HuddleGlassBackdrop(
    modifier: Modifier,
    background: Modifier,
    alignment: Alignment,
    content: @Composable BoxScope.() -> Unit,
) {
    CanvasGlassScene {
        Box(modifier, contentAlignment = alignment) {
            Spacer(Modifier.matchParentSize().canvasGlassSource().then(background))
            content()
        }
    }
}
