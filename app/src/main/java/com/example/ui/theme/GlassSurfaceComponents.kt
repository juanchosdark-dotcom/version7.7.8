package com.example.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Computes the adaptive 1dp specular metallic border brush (#38FFFFFF top-left -> #10FFFFFF bottom-right)
 * honoring [LocalGlassSurfaceConfig] tier capabilities.
 */
@Composable
fun rememberSpecularBorderBrush(
  accentColor: Color? = null,
  accentStrength: Float = 0.55f,
): Brush {
  val glass = LocalGlassSurfaceConfig.current
  val topLeft =
    if (accentColor != null) {
      accentColor.copy(alpha = accentStrength.coerceIn(0.18f, 0.90f))
    } else {
      glass.specularTopLeft
    }
  val mid =
    if (accentColor != null) {
      accentColor.copy(alpha = (accentStrength * 0.42f).coerceIn(0.10f, 0.50f))
    } else {
      glass.specularMid
    }
  val bottomRight =
    if (accentColor != null) {
      glass.specularBottomRight
    } else {
      glass.specularBottomRight
    }
  return if (glass.enableSpecularSheen) {
    Brush.linearGradient(
      colors = listOf(topLeft, mid, bottomRight),
      start = Offset.Zero,
      end = Offset(640f, 640f),
    )
  } else {
    Brush.linearGradient(colors = listOf(topLeft, topLeft))
  }
}

/**
 * Translucent Obsidian Liquid Glass panel with adaptive alpha (0.38-0.55),
 * 1dp metallic specular gradient border, and optional flagship ambient glow layer.
 */
@Composable
fun GlassCard(
  modifier: Modifier = Modifier,
  shape: Shape = RoundedCornerShape(14.dp),
  elevated: Boolean = false,
  accentColor: Color? = null,
  accentBorderStrength: Float = 0.55f,
  containerAlphaOverride: Float? = null,
  shadowElevation: Dp = 0.dp,
  onClick: (() -> Unit)? = null,
  content: @Composable BoxScope.() -> Unit,
) {
  val glass = LocalGlassSurfaceConfig.current
  val alpha =
    containerAlphaOverride
      ?: if (elevated) glass.elevatedAlpha else glass.panelAlpha
  val baseColor =
    if (elevated) {
      LiquidGlassElevated.copy(alpha = alpha)
    } else {
      LiquidGlassSurface.copy(alpha = alpha)
    }
  val borderBrush =
    rememberSpecularBorderBrush(
      accentColor = accentColor,
      accentStrength = accentBorderStrength,
    )

  val surfaceModifier =
    if (onClick != null) {
      modifier
        .clip(shape)
        .pointerHoverIcon(PointerIcon.Hand)
        .clickable(onClick = onClick)
    } else {
      modifier
    }

  Surface(
    color = baseColor,
    shape = shape,
    border = BorderStroke(glass.borderWidth, borderBrush),
    shadowElevation = if (glass.enableBlurAndGlow) shadowElevation else 0.dp,
    modifier = surfaceModifier,
  ) {
    Box(
      modifier =
        Modifier.let { baseMod ->
          if (glass.enableSpecularSheen) {
            val sheenTint =
              accentColor?.copy(alpha = if (glass.enableBlurAndGlow) 0.08f else 0.04f)
                ?: Color.White.copy(alpha = if (glass.enableBlurAndGlow) 0.055f else 0.025f)
            baseMod.background(
              Brush.linearGradient(
                colors = listOf(sheenTint, Color.Transparent, Color.Black.copy(alpha = 0.08f)),
                start = Offset.Zero,
                end = Offset(720f, 720f),
              ),
            )
          } else {
            baseMod
          }
        },
      content = content,
    )
  }
}

/**
 * Translucent Obsidian Liquid Glass top bar with bottom metallic specular hairline.
 */
@Composable
fun GlassTopBar(
  modifier: Modifier = Modifier,
  accentColor: Color? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  val glass = LocalGlassSurfaceConfig.current
  val barColor = LiquidGlassSurface.copy(alpha = (glass.panelAlpha + 0.04f).coerceIn(0.38f, 0.55f))
  Surface(
    color = barColor,
    tonalElevation = 0.dp,
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .let { baseMod ->
            if (glass.enableSpecularSheen) {
              baseMod.background(
                Brush.verticalGradient(
                  colors = listOf(Color.White.copy(alpha = 0.045f), Color.Transparent),
                ),
              )
            } else {
              baseMod
            }
          },
    ) {
      content()
      SpecularDivider(accentColor = accentColor)
    }
  }
}

/**
 * Adaptive Obsidian Liquid Glass ModalBottomSheet with metallic specular handle and hairline.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassBottomSheet(
  onDismissRequest: () -> Unit,
  modifier: Modifier = Modifier,
  sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  accentColor: Color = StudioElectricCyan,
  content: @Composable ColumnScope.() -> Unit,
) {
  val glass = LocalGlassSurfaceConfig.current
  val sheetAlpha = (glass.elevatedAlpha + 0.04f).coerceIn(0.38f, 0.55f)
  ModalBottomSheet(
    onDismissRequest = onDismissRequest,
    sheetState = sheetState,
    containerColor = LiquidGlassSurface.copy(alpha = sheetAlpha),
    contentColor = StudioTextPrimary,
    scrimColor = ObsidianVoid.copy(alpha = 0.56f),
    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
    dragHandle = {
      Column(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Box(
          modifier =
            Modifier
              .width(42.dp)
              .height(4.dp)
              .clip(RoundedCornerShape(999.dp))
              .background(
                Brush.horizontalGradient(
                  colors =
                    listOf(
                      SpecularBorderBottomRight,
                      accentColor.copy(alpha = 0.80f),
                      SpecularBorderBottomRight,
                    ),
                ),
              ),
        )
        SpecularDivider(accentColor = accentColor.copy(alpha = 0.35f))
      }
    },
    modifier = modifier,
    content = content,
  )
}

/**
 * Metallic beveled pill button with specular gradient border, minimum 48dp touch target,
 * and Electric Cyan / Render Amber active lighting.
 */
@Composable
fun MetallicPillButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  selected: Boolean = false,
  enabled: Boolean = true,
  accentColor: Color = MaterialTheme.colorScheme.primary,
  contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
  trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
  val glass = LocalGlassSurfaceConfig.current
  val interactionSource = remember { MutableInteractionSource() }
  val shape = RoundedCornerShape(999.dp)
  val borderBrush =
    rememberSpecularBorderBrush(
      accentColor = if (selected) accentColor else null,
      accentStrength = if (selected) 0.82f else 0.40f,
    )
  val fillBrush =
    when {
      !enabled ->
        Brush.linearGradient(
          listOf(
            LiquidGlassSurface.copy(alpha = 0.45f),
            LiquidGlassSurface.copy(alpha = 0.45f),
          ),
        )
      selected ->
        Brush.linearGradient(
          listOf(
            accentColor.copy(alpha = 0.24f),
            accentColor.copy(alpha = 0.12f),
          ),
        )
      glass.enableSpecularSheen ->
        Brush.linearGradient(
          listOf(
            LiquidGlassHighlight.copy(alpha = glass.elevatedAlpha),
            LiquidGlassSurface.copy(alpha = glass.panelAlpha),
          ),
        )
      else ->
        Brush.linearGradient(
          listOf(
            LiquidGlassElevated.copy(alpha = glass.elevatedAlpha),
            LiquidGlassElevated.copy(alpha = glass.elevatedAlpha),
          ),
        )
    }

  val fgColor =
    when {
      !enabled -> StudioTextSecondary.copy(alpha = 0.45f)
      selected -> accentColor
      else -> StudioTextPrimary
    }

  Surface(
    color = Color.Transparent,
    shape = shape,
    border = BorderStroke(1.dp, borderBrush),
    modifier =
      modifier
        .minimumInteractiveComponentSize()
        .clip(shape)
        .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
        .clickable(
          enabled = enabled,
          interactionSource = interactionSource,
          indication = ripple(bounded = true, color = accentColor),
          onClick = onClick,
        ),
  ) {
    Row(
      modifier =
        Modifier
          .background(fillBrush)
          .padding(contentPadding),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = fgColor,
          modifier = Modifier.size(16.dp),
        )
      }
      Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
        color = fgColor,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
      )
      trailingContent?.invoke(this)
    }
  }
}

/**
 * 1dp metallic specular hairline divider fading smoothly at endpoints.
 */
@Composable
fun SpecularDivider(
  modifier: Modifier = Modifier,
  thickness: Dp = 1.dp,
  isVertical: Boolean = false,
  accentColor: Color? = null,
) {
  val glass = LocalGlassSurfaceConfig.current
  val edgeColor = Color.Transparent
  val centerColor = accentColor?.copy(alpha = 0.45f) ?: glass.specularTopLeft
  val midColor = accentColor?.copy(alpha = 0.22f) ?: glass.specularMid

  if (isVertical) {
    Box(
      modifier =
        modifier
          .width(thickness)
          .fillMaxHeight()
          .background(
            if (glass.enableSpecularSheen) {
              Brush.verticalGradient(listOf(edgeColor, centerColor, midColor, edgeColor))
            } else {
              Brush.verticalGradient(listOf(midColor, midColor))
            },
          ),
    )
  } else {
    Box(
      modifier =
        modifier
          .fillMaxWidth()
          .height(thickness)
          .background(
            if (glass.enableSpecularSheen) {
              Brush.horizontalGradient(listOf(edgeColor, centerColor, midColor, edgeColor))
            } else {
              Brush.horizontalGradient(listOf(midColor, midColor))
            },
          ),
    )
  }
}
