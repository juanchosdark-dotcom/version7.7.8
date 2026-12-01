package com.example.ui.editor

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.model.CaptionAndTitleLibrary
import com.example.core.model.CaptionTemplatePreset
import com.example.core.model.CinemaLookLibrary
import com.example.core.model.CinemaLookPreset
import com.example.core.model.ClipKeyframeEvaluator
import com.example.core.model.ClipKind
import com.example.core.model.GraphicOverlayLibrary
import com.example.core.model.GraphicOverlayPreset
import com.example.core.model.MotionPreset
import com.example.core.model.MotionPresetLibrary
import com.example.core.model.OverlayBitmapRasterizer
import com.example.core.model.TimelineClip
import com.example.ui.theme.GlassBottomSheet
import com.example.ui.theme.GlassCard
import com.example.ui.theme.MetallicPillButton
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SpecularDivider
import com.example.ui.theme.StudioElectricCyan
import com.example.ui.theme.StudioTabularTypography
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioWarmAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudioLibrariesSheet(
  activeTab: StudioLibraryTab,
  selectedClip: TimelineClip?,
  canUndo: Boolean,
  statusMessage: String?,
  onSelectTab: (StudioLibraryTab) -> Unit,
  onApplyLookPreset: (String) -> Unit,
  onApplyCaptionTemplate: (String, Boolean) -> Unit,
  onInsertGraphicOverlay: (String) -> Unit,
  onApplyMotionPreset: (String) -> Unit,
  onUndo: () -> Unit,
  onDismiss: () -> Unit,
) {
  var applyCaptionsToAll by remember { mutableStateOf(false) }

  GlassBottomSheet(
    onDismissRequest = onDismiss,
    accentColor = StudioElectricCyan,
    modifier = Modifier.testTag("studio_library_sheet"),
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .heightIn(max = 600.dp)
          .padding(horizontal = 16.dp)
          .padding(bottom = 16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.title_studio_libraries),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = StudioTextPrimary,
          )
          Text(
            text =
              selectedClip?.let {
                stringResource(R.string.subtitle_studio_library_target, it.label)
              } ?: stringResource(R.string.subtitle_studio_library_offline),
            style = MaterialTheme.typography.bodySmall,
            color = StudioTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          MetallicPillButton(
            text = stringResource(R.string.cd_undo),
            icon = Icons.AutoMirrored.Filled.Undo,
            enabled = canUndo,
            accentColor = StudioWarmAmber,
            onClick = onUndo,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier.testTag("studio_library_undo_button"),
          )
          IconButton(
            onClick = onDismiss,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("close_studio_library_button"),
          ) {
            Icon(
              imageVector = Icons.Default.Close,
              contentDescription = stringResource(R.string.cd_close_subpanel),
              tint = StudioTextPrimary,
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        val tabs =
          listOf(
            Triple(StudioLibraryTab.LOOKS, stringResource(R.string.studio_tab_looks), Icons.Default.Palette),
            Triple(StudioLibraryTab.CAPTIONS, stringResource(R.string.studio_tab_captions), Icons.Default.Subtitles),
            Triple(StudioLibraryTab.OVERLAYS, stringResource(R.string.studio_tab_overlays), Icons.Default.Layers),
            Triple(StudioLibraryTab.MOTION, stringResource(R.string.studio_tab_motion), Icons.Default.Animation),
          )
        tabs.forEach { (tab, label, icon) ->
          val isSelected = activeTab == tab
          MetallicPillButton(
            text = label,
            icon = icon,
            selected = isSelected,
            accentColor = if (tab == StudioLibraryTab.MOTION) StudioWarmAmber else StudioElectricCyan,
            onClick = { onSelectTab(tab) },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
            modifier = Modifier.testTag("studio_library_tab_${tab.name}"),
          )
        }
      }

      if (statusMessage != null) {
        GlassCard(
          shape = RoundedCornerShape(10.dp),
          accentColor = StudioElectricCyan,
          accentBorderStrength = 0.65f,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Default.AutoAwesome,
              contentDescription = null,
              tint = StudioElectricCyan,
              modifier = Modifier.size(15.dp),
            )
            Text(
              text = statusMessage,
              style = MaterialTheme.typography.labelMedium,
              color = StudioTextPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag("studio_library_status_feedback"),
            )
          }
        }
      }

      SpecularDivider()

      LazyColumn(
        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 12.dp),
      ) {
        when (activeTab) {
          StudioLibraryTab.LOOKS -> {
            val activeLutId =
              when (selectedClip?.kind) {
                ClipKind.VIDEO -> selectedClip.videoConfig?.lutPresetId
                ClipKind.ADJUSTMENT -> selectedClip.adjustmentConfig?.lutPresetId
                else -> null
              }
            val pairs = CinemaLookLibrary.ALL.chunked(2)
            items(pairs.size) { rowIdx ->
              val rowItems = pairs[rowIdx]
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                rowItems.forEach { preset ->
                  val isMatchingLook =
                    preset.baseLutId != null &&
                      preset.baseLutId == activeLutId &&
                      selectedClip?.videoConfig?.contrast?.let { kotlin.math.abs(it - preset.contrast) < 0.03f } != false
                  CinemaLookCard(
                    preset = preset,
                    isHighlighted = isMatchingLook,
                    onClick = { onApplyLookPreset(preset.id) },
                    modifier = Modifier.weight(1f),
                  )
                }
                if (rowItems.size == 1) {
                  Spacer(modifier = Modifier.weight(1f))
                }
              }
            }
          }

          StudioLibraryTab.CAPTIONS -> {
            item(key = "caption_scope_row") {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = stringResource(R.string.label_caption_apply_scope),
                  style = MaterialTheme.typography.labelMedium,
                  color = StudioTextSecondary,
                )
                FilterChip(
                  selected = applyCaptionsToAll,
                  onClick = { applyCaptionsToAll = !applyCaptionsToAll },
                  label = {
                    Text(
                      text =
                        if (applyCaptionsToAll) {
                          stringResource(R.string.label_caption_scope_all)
                        } else {
                          stringResource(R.string.label_caption_scope_selected)
                        },
                    )
                  },
                  modifier = Modifier.testTag("caption_apply_all_toggle"),
                )
              }
            }
            val pairs = CaptionAndTitleLibrary.ALL.chunked(2)
            items(pairs.size) { rowIdx ->
              val rowItems = pairs[rowIdx]
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                rowItems.forEach { preset ->
                  CaptionTemplateCard(
                    preset = preset,
                    onClick = { onApplyCaptionTemplate(preset.id, applyCaptionsToAll) },
                    modifier = Modifier.weight(1f),
                  )
                }
                if (rowItems.size == 1) {
                  Spacer(modifier = Modifier.weight(1f))
                }
              }
            }
          }

          StudioLibraryTab.OVERLAYS -> {
            val pairs = GraphicOverlayLibrary.ALL.chunked(2)
            items(pairs.size) { rowIdx ->
              val rowItems = pairs[rowIdx]
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                rowItems.forEach { preset ->
                  GraphicOverlayCard(
                    preset = preset,
                    onClick = { onInsertGraphicOverlay(preset.id) },
                    modifier = Modifier.weight(1f),
                  )
                }
                if (rowItems.size == 1) {
                  Spacer(modifier = Modifier.weight(1f))
                }
              }
            }
          }

          StudioLibraryTab.MOTION -> {
            val pairs = MotionPresetLibrary.ALL.chunked(2)
            items(pairs.size) { rowIdx ->
              val rowItems = pairs[rowIdx]
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                rowItems.forEach { preset ->
                  MotionPresetCard(
                    preset = preset,
                    onClick = { onApplyMotionPreset(preset.id) },
                    modifier = Modifier.weight(1f),
                  )
                }
                if (rowItems.size == 1) {
                  Spacer(modifier = Modifier.weight(1f))
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CinemaLookCard(
  preset: CinemaLookPreset,
  isHighlighted: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  GlassCard(
    elevated = isHighlighted,
    accentColor = if (isHighlighted) StudioElectricCyan else null,
    accentBorderStrength = if (isHighlighted) 0.85f else 0.40f,
    onClick = onClick,
    modifier = modifier.minimumInteractiveComponentSize().testTag("cinema_look_card_${preset.id}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      // Visual 3-stop filmic grade bar
      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
              Brush.horizontalGradient(
                listOf(
                  Color(preset.shadowSwatchArgb),
                  Color(preset.midtoneSwatchArgb),
                  Color(preset.highlightSwatchArgb),
                ),
              ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(8.dp)),
      ) {
        Surface(
          color = ObsidianVoid.copy(alpha = 0.78f),
          shape = RoundedCornerShape(5.dp),
          modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
        ) {
          Text(
            text = preset.shortCode,
            style = StudioTabularTypography.badgeNumeric,
            color = StudioElectricCyan,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
          )
        }
      }

      Text(
        text = preset.name,
        style = MaterialTheme.typography.titleSmall,
        color = StudioTextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = "${preset.category} · ${preset.description}",
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
        color = StudioTextSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun CaptionTemplateCard(
  preset: CaptionTemplatePreset,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val style = preset.stylePreset
  val previewBg =
    remember(style.backgroundColorHex) {
      runCatching { Color(AndroidColor.parseColor(style.backgroundColorHex)) }
        .getOrDefault(ObsidianVoid.copy(alpha = 0.75f))
    }
  val previewFg =
    remember(style.textColorHex) {
      runCatching { Color(AndroidColor.parseColor(style.textColorHex)) }
        .getOrDefault(Color.White)
    }
  val previewOutline =
    remember(style.outlineColorHex) {
      runCatching { Color(AndroidColor.parseColor(style.outlineColorHex)) }
        .getOrDefault(Color.Transparent)
    }
  val previewFont =
    when {
      style.fontFamily.contains("serif", ignoreCase = true) &&
        !style.fontFamily.contains("sans", ignoreCase = true) -> FontFamily.Serif
      else -> FontFamily.SansSerif
    }

  GlassCard(
    accentColor = StudioElectricCyan.copy(alpha = 0.7f),
    accentBorderStrength = 0.38f,
    onClick = onClick,
    modifier = modifier.minimumInteractiveComponentSize().testTag("caption_template_card_${preset.id}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianVoid),
        contentAlignment = Alignment.Center,
      ) {
        Surface(
          color = if (previewBg.alpha > 0.05f) previewBg else Color.Transparent,
          shape = RoundedCornerShape(6.dp),
          border =
            if (style.outlineWidthDp > 0.2f && previewOutline.alpha > 0.05f) {
              BorderStroke(1.dp, previewOutline.copy(alpha = 0.75f))
            } else {
              null
            },
        ) {
          Text(
            text = preset.samplePreviewText,
            fontFamily = previewFont,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            color = previewFg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = preset.badge,
          style = StudioTabularTypography.badgeNumeric,
          color = StudioWarmAmber,
        )
        Text(
          text = style.animation.name,
          style = StudioTabularTypography.badgeNumeric,
          color = StudioElectricCyan,
        )
      }

      Text(
        text = preset.name,
        style = MaterialTheme.typography.titleSmall,
        color = StudioTextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = preset.description,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
        color = StudioTextSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun GraphicOverlayCard(
  preset: GraphicOverlayPreset,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val previewBitmap by produceState<Bitmap?>(initialValue = null, key1 = preset.id) {
    value =
      withContext(Dispatchers.Default) {
        OverlayBitmapRasterizer.renderStickerBitmap(
          stickerId = preset.id,
          widthPx = preset.bitmapWidthPx.coerceAtMost(420),
          heightPx = preset.bitmapHeightPx.coerceAtMost(240),
          elapsedMs = 420L,
          durationMs = preset.defaultDurationMs,
        )
      }
  }

  GlassCard(
    accentColor = if (preset.isFullFrame) StudioWarmAmber else StudioElectricCyan,
    accentBorderStrength = 0.42f,
    onClick = onClick,
    modifier = modifier.minimumInteractiveComponentSize().testTag("graphic_overlay_card_${preset.id}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
              Brush.linearGradient(
                listOf(ObsidianVoid, Color(0xFF151C28)),
              ),
            )
            .padding(4.dp),
        contentAlignment = Alignment.Center,
      ) {
        val bmp = previewBitmap?.takeIf { !it.isRecycled }
        if (bmp != null) {
          Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = preset.title,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().height(44.dp),
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = preset.shortTag,
          style = StudioTabularTypography.badgeNumeric,
          color = if (preset.isFullFrame) StudioWarmAmber else StudioElectricCyan,
        )
        if (preset.isAnimated) {
          Text(
            text = "ANIM",
            style = StudioTabularTypography.badgeNumeric,
            color = StudioElectricCyan,
          )
        }
      }

      Text(
        text = preset.title,
        style = MaterialTheme.typography.titleSmall,
        color = StudioTextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = preset.description,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
        color = StudioTextSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun MotionPresetCard(
  preset: MotionPreset,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  GlassCard(
    accentColor = StudioWarmAmber,
    accentBorderStrength = 0.45f,
    onClick = onClick,
    modifier = modifier.minimumInteractiveComponentSize().testTag("motion_preset_card_${preset.id}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianVoid)
            .padding(horizontal = 8.dp, vertical = 6.dp),
      ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(32.dp)) {
          val w = size.width
          val h = size.height
          val path = Path()
          val steps = 20
          for (i in 0..steps) {
            val xNorm = i.toFloat() / steps.toFloat()
            val yNorm =
              ClipKeyframeEvaluator.solveCubicBezier(
                x = xNorm.toDouble(),
                x1 = preset.bezierPreset.x1.toDouble(),
                y1 = preset.bezierPreset.y1.toDouble(),
                x2 = preset.bezierPreset.x2.toDouble(),
                y2 = preset.bezierPreset.y2.toDouble(),
              ).toFloat().coerceIn(-0.15f, 1.25f)
            val px = xNorm * w
            val py = (h * 0.85f) - (yNorm * h * 0.65f)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
          }
          drawPath(
            path = path,
            brush = Brush.horizontalGradient(listOf(StudioElectricCyan, StudioWarmAmber)),
            style = Stroke(width = 3f, cap = StrokeCap.Round),
          )
          drawCircle(color = StudioElectricCyan, radius = 4f, center = Offset(0f, h * 0.85f))
          drawCircle(color = StudioWarmAmber, radius = 4f, center = Offset(w, h * 0.20f))
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = preset.tag,
          style = StudioTabularTypography.badgeNumeric,
          color = StudioWarmAmber,
        )
        Text(
          text = "Bézier · ${preset.bezierPreset.label}",
          style = StudioTabularTypography.badgeNumeric,
          color = StudioElectricCyan,
        )
      }

      Text(
        text = preset.title,
        style = MaterialTheme.typography.titleSmall,
        color = StudioTextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = preset.subtitle,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
        color = StudioTextSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
