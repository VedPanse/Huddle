package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_recovery_title
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import org.jetbrains.compose.resources.stringResource

/** A quiet, nonmodal recovery status. The surrounding workspace decides when recovery needs to be visible. */
@Composable
internal fun CanvasRecoveryCard(
    message: String,
    modifier: Modifier = Modifier,
) {
    MaterialTheme(typography = Typography()) {
        CanvasGlassSurface(
            modifier.testTag("canvas-recovery-status").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.canvas_recovery_title), style = MaterialTheme.typography.titleSmall, color = Color.White)
                Text(message, style = MaterialTheme.typography.bodySmall, color = HuddleStyle.colors.muted)
            }
        }
    }
}
