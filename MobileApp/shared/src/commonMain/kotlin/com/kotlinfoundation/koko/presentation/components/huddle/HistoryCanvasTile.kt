package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.designsystem.theme.HuddleFontFamily
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_saved_draft
import com.kotlinfoundation.koko.generated.resources.canvas_saved_private_short
import org.jetbrains.compose.resources.stringResource

/** A solid-color cover for a saved board; its original preview colors and identity stay intact. */
@Composable
internal fun HistoryCanvasTile(
    id: String,
    title: String,
    date: String,
    description: String,
    isPrivateDraft: Boolean,
    enabled: Boolean,
    onOpen: () -> Unit,
    preview: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    wallet: Boolean = false,
) {
    val cover = remember(id) { HistoryTileColors[(id.hashCode() and Int.MAX_VALUE) % HistoryTileColors.size] }
    val textScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Surface(
        onClick = onOpen,
        enabled = enabled,
        shape = RoundedCornerShape(22.dp),
        color = cover,
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.18f)),
        modifier = modifier.fillMaxWidth().huddlePointer(enabled).semantics { contentDescription = description },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio((if (wallet) WALLET_TILE_ASPECT_RATIO else HISTORY_TILE_ASPECT_RATIO) / textScale)) {
            preview(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 72.dp * textScale, bottom = 42.dp))
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(
                        title,
                        modifier = Modifier.weight(1f).testTag("history-card-title-$id"),
                        style =
                            HistoryTileText.copy(
                                fontSize = if (wallet) 20.sp else 15.sp,
                                lineHeight = if (wallet) 24.sp else 19.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (wallet && isPrivateDraft) HistoryDraftMarker(Modifier.padding(start = 8.dp, top = 4.dp))
                }
                Box(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        date,
                        modifier = Modifier.weight(1f).testTag("history-card-date-$id"),
                        style = HistoryTileText.copy(fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f)),
                        maxLines = 1,
                    )
                    if (!wallet && isPrivateDraft) HistoryDraftMarker(Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun HistoryDraftMarker(modifier: Modifier) {
    val description = stringResource(Res.string.canvas_saved_draft)
    Text(
        stringResource(Res.string.canvas_saved_private_short),
        modifier = modifier.clearAndSetSemantics { contentDescription = description },
        style = HistoryTileText.copy(fontSize = 11.sp, color = Color.White.copy(alpha = 0.9f)),
    )
}

private val HistoryTileText = TextStyle(fontFamily = HuddleFontFamily, color = Color.White)

private val HistoryTileColors =
    listOf(
        Color(0xFF1F5B4E),
        Color(0xFF8E234E),
        Color(0xFF234F94),
        Color(0xFF596C20),
        Color(0xFF624371),
        Color(0xFF996047),
    )

private const val WALLET_TILE_ASPECT_RATIO = 1.06f
private const val HISTORY_TILE_ASPECT_RATIO = 0.86f
