package com.kotlinfoundation.koko.presentation.components.alerts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.designsystem.theme.HuddleFontFamily
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer

internal data class HuddleNoticeAction(
    val label: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
)

internal val HuddleNoticeBlue = Color(0xFF007AFF)
internal val HuddleNoticeText = TextStyle(fontFamily = HuddleFontFamily, fontSize = 13.sp, color = Color(0xFFF4F4F4))

/** A compact C-style notice with explicit actions and accessible targets around smaller visible pills. */
@Composable
internal fun HuddleInlineNotice(
    title: String,
    body: String,
    actions: List<HuddleNoticeAction>,
    modifier: Modifier = Modifier,
    outerPadding: PaddingValues = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
) {
    Box(modifier.fillMaxWidth().padding(outerPadding), contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = 840.dp)
                .fillMaxWidth()
                .background(Color(RECOVERY_NOTICE_BACKGROUND_ARGB), RoundedCornerShape(9.dp))
                .testTag("huddle-recovery-notice"),
        ) {
            if (maxWidth >= 480.dp) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NoticeInformation(Modifier.size(16.dp))
                    NoticeCopy(title, body, Modifier.weight(1f))
                    NoticeActions(actions, compact = false)
                }
            } else {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    NoticeInformation(Modifier.padding(top = 2.dp).size(16.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NoticeCopy(title, body, compact = true)
                        NoticeActions(actions, compact = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun NoticeCopy(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val titleStyle =
        HuddleNoticeText.copy(
            fontSize = if (compact) 14.sp else 13.sp,
            lineHeight = if (compact) 20.sp else 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
    val bodyStyle =
        HuddleNoticeText.copy(
            fontSize = if (compact) 14.sp else 12.sp,
            lineHeight = if (compact) 20.sp else 17.sp,
            color = Color(0xFFC5C5C5),
        )
    Column(modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = titleStyle, modifier = Modifier.testTag("huddle-recovery-title"))
        Text(body, style = bodyStyle, modifier = Modifier.testTag("huddle-recovery-body"))
    }
}

@Composable
private fun NoticeActions(
    actions: List<HuddleNoticeAction>,
    compact: Boolean,
) {
    if (actions.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.forEachIndexed { index, action ->
            NoticeAction(action, primary = index == 0, compact = compact)
        }
    }
}

@Composable
private fun NoticeAction(
    action: HuddleNoticeAction,
    primary: Boolean,
    compact: Boolean,
) {
    val role = if (primary) "primary" else "secondary"
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val background = noticeActionBackground(primary, action.enabled, pressed || focused)
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .huddlePointer(action.enabled)
            .testTag("huddle-recovery-$role")
            .clickable(interaction, indication = null, enabled = action.enabled, role = Role.Button, onClick = action.onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .testTag("huddle-recovery-$role-pill")
                .defaultMinSize(minHeight = if (compact) 36.dp else 32.dp)
                .background(background, RoundedCornerShape(NOTICE_ACTION_CORNER_PERCENT))
                .padding(horizontal = 14.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                action.label,
                style =
                    HuddleNoticeText.copy(
                        fontSize = if (compact) 14.sp else 13.sp,
                        color =
                            when {
                                !action.enabled -> Color(DISABLED_NOTICE_ACTION_ARGB)
                                primary -> Color.White
                                else -> Color(SECONDARY_NOTICE_ACTION_ARGB)
                            },
                    ),
                modifier = Modifier.testTag("huddle-recovery-$role-label"),
            )
        }
    }
}

private fun noticeActionBackground(
    primary: Boolean,
    enabled: Boolean,
    emphasized: Boolean,
): Color =
    when {
        primary && !enabled -> HuddleNoticeBlue.copy(alpha = 0.35f)
        primary && emphasized -> Color(PRIMARY_EMPHASIZED_ARGB)
        primary -> HuddleNoticeBlue
        emphasized -> Color(SECONDARY_EMPHASIZED_ARGB)
        else -> Color.Transparent
    }

@Composable
private fun NoticeInformation(modifier: Modifier) {
    Canvas(modifier) {
        val color = Color(DISABLED_NOTICE_ACTION_ARGB)
        drawCircle(color, style = Stroke(width = 1.2.dp.toPx()))
        drawCircle(color, radius = 0.8.dp.toPx(), center = center.copy(y = size.height * 0.30f))
        drawLine(
            color,
            start = center.copy(y = size.height * 0.47f),
            end = center.copy(y = size.height * 0.73f),
            strokeWidth = 1.4.dp.toPx(),
        )
    }
}

private const val RECOVERY_NOTICE_BACKGROUND_ARGB = 0xFF242424
private const val NOTICE_ACTION_CORNER_PERCENT = 50
private const val DISABLED_NOTICE_ACTION_ARGB = 0xFFAAAAAA
private const val SECONDARY_NOTICE_ACTION_ARGB = 0xFFD2D2D2

private const val PRIMARY_EMPHASIZED_ARGB = 0xFF0062CC
private const val SECONDARY_EMPHASIZED_ARGB = 0xFF3A3A3A
