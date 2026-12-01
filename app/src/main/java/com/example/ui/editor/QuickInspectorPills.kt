package com.example.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.model.AppliedAiAdjustment
import com.example.core.model.MarkerColor
import com.example.core.model.TimelineMarker
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.StudioElectricCyan
import com.example.ui.theme.StudioTabularTypography
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary

@Composable
internal fun MarkerQuickInspectorContent(
  marker: TimelineMarker,
  appliedAiAdjustments: List<AppliedAiAdjustment>,
  onNudgeMarker: (Long) -> Unit,
  onUpdateMarker: (label: String?, color: MarkerColor?) -> Unit,
  onSnapToPlayhead: () -> Unit,
  onDeleteMarker: () -> Unit,
  onRevertSingleAiAdjustment: (String) -> Unit,
  onClose: () -> Unit,
) {
  var showEditDialog by remember(marker.markerId) { mutableStateOf(false) }
  var draftLabel by remember(marker.markerId, marker.label) { mutableStateOf(marker.label) }
  val markerColor = markerColorFor(marker.color)
  val relevantAi =
    remember(appliedAiAdjustments) {
      appliedAiAdjustments.filter { adj ->
        adj.targetClipId == null ||
          adj.category.contains("BEAT", ignoreCase = true) ||
          adj.category.contains("RHYTHM", ignoreCase = true) ||
          adj.category.contains("MARKER", ignoreCase = true) ||
          adj.title.contains("ritmo", ignoreCase = true) ||
          adj.title.contains("marcador", ignoreCase = true)
      }
    }

  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 6.dp, vertical = 2.dp)
        .testTag("quick_inspector_marker_mode"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    QuickInspectorPill(
      onClick = {
        val entries = MarkerColor.entries
        val nextColor = entries[(entries.indexOf(marker.color) + 1) % entries.size]
        onUpdateMarker(null, nextColor)
      },
      contentDescription = stringResource(R.string.quick_inspector_cd_marker_color),
      accentColor = markerColor,
      testTag = "quick_marker_color_button",
    ) {
      Box(
        modifier =
          Modifier
            .size(9.dp)
            .clip(CircleShape)
            .background(markerColor),
      )
      Text(
        text = "${marker.label} · ${formatTimecode(marker.positionMs)}",
        style = StudioTabularTypography.badgeNumeric.copy(fontSize = 10.5.sp),
        color = StudioTextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }

    QuickInspectorIconPill(
      icon = Icons.Default.ChevronLeft,
      label = "-0.1s",
      contentDescription = stringResource(R.string.quick_inspector_cd_nudge_left),
      onClick = { onNudgeMarker(-100L) },
      testTag = "quick_marker_nudge_left_button",
    )
    QuickInspectorIconPill(
      icon = Icons.Default.ChevronRight,
      label = "+0.1s",
      contentDescription = stringResource(R.string.quick_inspector_cd_nudge_right),
      onClick = { onNudgeMarker(100L) },
      testTag = "quick_marker_nudge_right_button",
    )
    QuickInspectorIconPill(
      icon = Icons.Default.Schedule,
      label = stringResource(R.string.quick_inspector_action_snap_playhead),
      contentDescription = stringResource(R.string.quick_inspector_cd_marker_snap_playhead),
      accentColor = StudioElectricCyan,
      onClick = onSnapToPlayhead,
      testTag = "quick_marker_snap_playhead_button",
    )
    QuickInspectorIconPill(
      icon = Icons.Default.Edit,
      label = stringResource(R.string.quick_inspector_action_edit),
      contentDescription = stringResource(R.string.quick_inspector_cd_marker_edit),
      onClick = {
        draftLabel = marker.label
        showEditDialog = true
      },
      testTag = "quick_marker_edit_label_button",
    )

    relevantAi.forEach { adj ->
      AiAdjustmentQuickPill(
        adjustment = adj,
        onRevert = { onRevertSingleAiAdjustment(adj.adjustmentId) },
      )
    }

    QuickInspectorIconPill(
      icon = Icons.Default.DeleteOutline,
      label = stringResource(R.string.quick_inspector_action_remove_marker),
      contentDescription = stringResource(R.string.quick_inspector_cd_marker_delete),
      accentColor = MaterialTheme.colorScheme.error,
      onClick = onDeleteMarker,
      testTag = "delete_selected_marker_button",
    )
    QuickInspectorClosePill(
      contentDescription = stringResource(R.string.quick_inspector_cd_close),
      onClick = onClose,
    )
  }

  if (showEditDialog) {
    AlertDialog(
      onDismissRequest = { showEditDialog = false },
      title = { Text(stringResource(R.string.quick_inspector_label_dialog_title)) },
      text = {
        OutlinedTextField(
          value = draftLabel,
          onValueChange = { draftLabel = it },
          singleLine = true,
          label = { Text(stringResource(R.string.quick_inspector_label_field)) },
          modifier = Modifier.fillMaxWidth().testTag("quick_marker_label_input"),
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            onUpdateMarker(draftLabel.trim(), null)
            showEditDialog = false
          },
          modifier = Modifier.testTag("quick_marker_label_save_button"),
        ) {
          Text(stringResource(R.string.quick_inspector_action_save))
        }
      },
      dismissButton = {
        TextButton(onClick = { showEditDialog = false }) {
          Text(stringResource(R.string.quick_inspector_action_cancel))
        }
      },
    )
  }
}

@Composable
internal fun AiAdjustmentQuickPill(
  adjustment: AppliedAiAdjustment,
  onRevert: () -> Unit,
) {
  val revertCd = stringResource(R.string.quick_inspector_cd_revert_ai)
  Surface(
    color = StudioElectricCyan.copy(alpha = 0.16f),
    shape = RoundedCornerShape(999.dp),
    border = BorderStroke(1.dp, StudioElectricCyan.copy(alpha = 0.65f)),
    modifier = Modifier.testTag("ai_adjustment_pill_${adjustment.adjustmentId}"),
  ) {
    Row(
      modifier = Modifier.padding(start = 7.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(
        imageVector = Icons.Default.AutoAwesome,
        contentDescription = null,
        tint = StudioElectricCyan,
        modifier = Modifier.size(12.dp),
      )
      Text(
        text = adjustment.title.take(18),
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
        fontWeight = FontWeight.SemiBold,
        color = StudioElectricCyan,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Box(
        modifier =
          Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .semantics { contentDescription = revertCd }
            .clickable(onClick = onRevert)
            .padding(4.dp)
            .testTag("revert_ai_adjustment_${adjustment.adjustmentId}"),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Default.Close,
          contentDescription = null,
          tint = StudioElectricCyan,
          modifier = Modifier.size(13.dp),
        )
      }
    }
  }
}

@Composable
internal fun QuickInspectorIconPill(
  icon: ImageVector,
  label: String,
  contentDescription: String,
  accentColor: Color = StudioTextSecondary,
  onClick: () -> Unit,
  testTag: String,
) {
  QuickInspectorPill(
    onClick = onClick,
    contentDescription = contentDescription,
    accentColor = accentColor,
    testTag = testTag,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = accentColor,
      modifier = Modifier.size(13.dp),
    )
    Text(
      text = label,
      style = StudioTabularTypography.badgeNumeric.copy(fontSize = 10.sp),
      color = StudioTextPrimary,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
internal fun QuickInspectorPill(
  onClick: () -> Unit,
  contentDescription: String,
  accentColor: Color = StudioTextSecondary,
  testTag: String,
  content: @Composable () -> Unit,
) {
  Surface(
    color = ObsidianVoid.copy(alpha = 0.48f),
    shape = RoundedCornerShape(999.dp),
    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.52f)),
    modifier =
      Modifier
        .minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(999.dp))
        .semantics(mergeDescendants = true) { this.contentDescription = contentDescription }
        .clickable(onClick = onClick)
        .testTag(testTag),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      content()
    }
  }
}

@Composable
internal fun QuickInspectorClosePill(
  contentDescription: String,
  onClick: () -> Unit,
) {
  Surface(
    color = ObsidianVoid.copy(alpha = 0.44f),
    shape = CircleShape,
    border = BorderStroke(1.dp, StudioTextSecondary.copy(alpha = 0.35f)),
    modifier =
      Modifier
        .minimumInteractiveComponentSize()
        .clip(CircleShape)
        .semantics { this.contentDescription = contentDescription }
        .clickable(onClick = onClick)
        .testTag("quick_inspector_close_button"),
  ) {
    Box(modifier = Modifier.padding(6.dp), contentAlignment = Alignment.Center) {
      Icon(
        imageVector = Icons.Default.Close,
        contentDescription = null,
        tint = StudioTextSecondary,
        modifier = Modifier.size(14.dp),
      )
    }
  }
}
