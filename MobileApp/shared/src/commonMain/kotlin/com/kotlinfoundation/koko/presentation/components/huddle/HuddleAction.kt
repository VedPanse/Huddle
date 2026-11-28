package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** A generous white or graphite pill keeps one clear action at the bottom of each scene. */
@Composable
fun HuddleAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
    loading: Boolean = false,
) {
    val colors = HuddleStyle.colors
    val foreground = if (primary) colors.background else colors.ink
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp).huddlePointer(enabled && !loading),
        enabled = enabled && !loading,
        shape = RoundedCornerShape(28.dp),
        elevation = null,
        border = if (primary) null else BorderStroke(1.dp, colors.line),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) colors.ink else colors.paper,
            contentColor = foreground,
            disabledContainerColor = colors.paper,
            disabledContentColor = colors.muted,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        ) {
            Text(
                text = if (text.startsWith("[")) text else "[ $text ]",
                fontFamily = HuddleStyle.fontFamily,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (loading) CircularProgressIndicator(Modifier.size(15.dp), color = colors.muted, strokeWidth = 1.5.dp)
        }
    }
}
