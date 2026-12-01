package com.example.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.util.LruCache
import androidx.compose.runtime.remember
import com.example.core.model.AdjustmentClipConfig
import com.example.core.model.ColorGradingEngine
import com.example.core.model.LutPreset
import com.example.core.model.MediaAsset
import com.example.core.model.OverlayBitmapRasterizer
import com.example.core.model.OverlayContentKind
import com.example.core.model.SpeedCurveEngine
import com.example.core.model.TimelineClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToLong

internal object OverlayPreviewBitmapCache {
  private val defaultMaxMemoryKb =
    (Runtime.getRuntime().maxMemory() / 1024L / 16L).toInt().coerceIn(4 * 1024, 24 * 1024)

  @Volatile
  private var activeBudgetKb: Int = defaultMaxMemoryKb

  private val cache =
    object : LruCache<String, Bitmap>(defaultMaxMemoryKb) {
      override fun sizeOf(key: String, value: Bitmap): Int =
        (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

  fun currentBudgetKb(): Int = activeBudgetKb

  fun configureBudgetBytes(budgetBytes: Long) {
    val targetKb = (budgetBytes / 1024L).toInt().coerceIn(2 * 1024, 24 * 1024)
    activeBudgetKb = targetKb
    runCatching { cache.resize(targetKb) }.onFailure { cache.trimToSize(targetKb) }
  }

  fun clear() {
    cache.evictAll()
  }

  fun get(key: String): Bitmap? =
    cache.get(key)?.takeIf { !it.isRecycled }

  fun put(key: String, bitmap: Bitmap) {
    if (!bitmap.isRecycled) {
      cache.put(key, bitmap)
    }
  }
}

/**
 * Renders an active overlay clip (transparent PNG/JPG image, sticker/logo badge, or PiP video
 * frame) inside the editor viewer monitor while preserving alpha transparency.
 */
@Composable
internal fun OverlayClipVisual(
  clip: TimelineClip,
  projectRootDir: File,
  assets: List<MediaAsset>,
  playheadMs: Long,
  modifier: Modifier = Modifier,
  effectiveAdjustment: AdjustmentClipConfig? = null,
  customLutPresets: List<LutPreset> = emptyList(),
) {
  val cfg = clip.videoConfig ?: return
  val context = LocalContext.current
  val asset = clip.assetId?.let { id -> assets.firstOrNull { it.assetId == id } }
  val sourceFile =
    asset?.relativePath?.takeIf { it.isNotBlank() }?.let { File(projectRootDir, it) }
      ?.takeIf { it.exists() && it.length() > 0L }
  val externalUri = asset?.externalSourceUri?.takeIf { it.isNotBlank() }
  val overlayKind = cfg.overlayKind

  val cropKey = "${cfg.cropLeft}_${cfg.cropTop}_${cfg.cropRight}_${cfg.cropBottom}"
  val pipSampleQuantMs = 100L
  val animQuantMs = 100L
  val isGraphicSticker =
    overlayKind == OverlayContentKind.STICKER || overlayKind == OverlayContentKind.LOGO
  val isAnimatedGraphic =
    isGraphicSticker && com.example.core.model.GraphicOverlayLibrary.isAnimatedOverlay(cfg.stickerId)
  val localOffsetMs = (playheadMs - clip.timelineStartMs).coerceIn(0L, clip.durationMs.coerceAtLeast(1L))
  val pipSampleBucket =
    when {
      overlayKind == OverlayContentKind.VIDEO_PIP -> {
        val sourceOffsetMs =
          if (clip.hasVariableSpeed && clip.sourceSpanMs > 0L) {
            SpeedCurveEngine.timelineOffsetMsToSourceMs(
              timelineOffsetMs = localOffsetMs,
              sourceSpanMs = clip.sourceSpanMs,
              baseSpeed = clip.speed,
              speedCurve = clip.speedCurve,
            )
          } else {
            (localOffsetMs * clip.speed.coerceIn(0.25f, 4.0f)).roundToLong()
          }
        (clip.sourceInMs + sourceOffsetMs).coerceIn(clip.sourceInMs, clip.sourceOutMs.coerceAtLeast(clip.sourceInMs)) / pipSampleQuantMs
      }
      isAnimatedGraphic -> localOffsetMs / animQuantMs
      else -> 0L
    }
  val cacheKey =
    "${overlayKind.name}:${cfg.stickerId}:${sourceFile?.absolutePath ?: externalUri.orEmpty()}:$cropKey:$pipSampleBucket"
  val cachedImmediate = remember(cacheKey) { OverlayPreviewBitmapCache.get(cacheKey) }
  val decodedBitmap by produceState<Bitmap?>(
    initialValue = cachedImmediate,
    key1 = clip.clipId,
    key2 = "${overlayKind.name}_${cfg.stickerId}_${sourceFile?.absolutePath}_${externalUri}_$cropKey",
    key3 = pipSampleBucket,
  ) {
    OverlayPreviewBitmapCache.get(cacheKey)?.let { cached ->
      value = cached
      return@produceState
    }
    val nextBitmap =
      withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        val raw =
          when (overlayKind) {
            OverlayContentKind.STICKER, OverlayContentKind.LOGO -> {
              val (prefW, prefH) =
                com.example.core.model.GraphicOverlayLibrary.preferredBitmapDimensions(cfg.stickerId)
              OverlayBitmapRasterizer.renderStickerBitmap(
                stickerId = cfg.stickerId,
                widthPx = prefW,
                heightPx = prefH,
                elapsedMs = pipSampleBucket * animQuantMs,
                durationMs = clip.durationMs.coerceAtLeast(400L),
              )
            }
            OverlayContentKind.IMAGE ->
              sourceFile?.let { file -> decodeScaledBitmap(file, maxDimension = 960) }
                ?: externalUri?.let { uriStr -> decodeScaledBitmapFromUri(context, uriStr, maxDimension = 960) }
            OverlayContentKind.VIDEO_PIP -> {
              val sampleUs = (pipSampleBucket * pipSampleQuantMs).coerceAtLeast(0L) * 1_000L
              sourceFile?.let { file -> extractVideoFrame(file, sampleUs) }
                ?: externalUri?.let { uriStr -> extractVideoFrameFromUri(context, uriStr, sampleUs) }
            }
            OverlayContentKind.NONE -> null
          }
        coroutineContext.ensureActive()
        raw?.let { cropBitmapNormalized(it, cfg.cropLeft, cfg.cropTop, cfg.cropRight, cfg.cropBottom) }
      }
    if (nextBitmap != null && !nextBitmap.isRecycled) {
      OverlayPreviewBitmapCache.put(cacheKey, nextBitmap)
      value = nextBitmap
    }
  }

  val bmp = decodedBitmap?.takeIf { !it.isRecycled } ?: cachedImmediate
  val resolvedGrade =
    remember(cfg, effectiveAdjustment, customLutPresets) {
      ColorGradingEngine.buildPipeline(
        videoCfg = cfg,
        adjustmentCfg = effectiveAdjustment,
        customPresets = customLutPresets,
      ).combinedGrade
    }
  val hasColorFilter =
    abs(resolvedGrade.brightness) > 0.01f ||
      abs(resolvedGrade.exposure) > 0.01f ||
      abs(resolvedGrade.contrast - 1f) > 0.01f ||
      abs(resolvedGrade.saturation - 1f) > 0.01f ||
      abs(resolvedGrade.temperature) > 0.01f ||
      abs(resolvedGrade.tint) > 0.01f ||
      abs(resolvedGrade.shadows) > 0.01f ||
      abs(resolvedGrade.blacks) > 0.01f
  val overlayColorFilter =
    remember(resolvedGrade, hasColorFilter) {
      if (hasColorFilter) {
        ColorFilter.colorMatrix(ColorMatrix(ColorGradingEngine.buildAndroidColorMatrix(resolvedGrade)))
      } else {
        null
      }
    }

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.Center,
  ) {
    if (bmp != null) {
      Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = clip.label,
        contentScale = ContentScale.Fit,
        colorFilter = overlayColorFilter,
        modifier =
          Modifier
            .fillMaxSize()
            .let {
              if (overlayKind == OverlayContentKind.VIDEO_PIP) {
                it.clip(RoundedCornerShape(8.dp))
              } else {
                it
              }
            },
      )
      if (resolvedGrade.vignette > 0.02f) {
        Box(
          modifier =
            Modifier
              .fillMaxSize()
              .background(
                Brush.radialGradient(
                  colors =
                    listOf(
                      Color.Transparent,
                      Color.Black.copy(alpha = (resolvedGrade.vignette * 0.58f).coerceIn(0f, 0.72f)),
                    ),
                ),
              ),
        )
      }
      if (overlayKind == OverlayContentKind.VIDEO_PIP) {
        Surface(
          color = Color(0xCC0B0D11),
          shape = RoundedCornerShape(4.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
          modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
        ) {
          Text(
            text = "PiP",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
          )
        }
      }
    } else {
      Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)),
        modifier = Modifier.fillMaxSize(),
      ) {
        Column(
          modifier = Modifier.fillMaxSize().padding(8.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
        ) {
          Icon(
            imageVector =
              if (overlayKind == OverlayContentKind.VIDEO_PIP) {
                Icons.Default.PictureInPictureAlt
              } else {
                Icons.Default.Image
              },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
          )
          Row(
            modifier = Modifier.padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = clip.label,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

private fun decodeScaledBitmap(file: File, maxDimension: Int): Bitmap? =
  runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
      sampleSize *= 2
    }
    BitmapFactory.Options().apply {
      inSampleSize = sampleSize
      inPreferredConfig = Bitmap.Config.ARGB_8888
    }.let { opts -> BitmapFactory.decodeFile(file.absolutePath, opts) }
  }.getOrNull()

private fun decodeScaledBitmapFromUri(context: Context, uriString: String, maxDimension: Int): Bitmap? =
  runCatching {
    val uri = Uri.parse(uriString)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { stream ->
      BitmapFactory.decodeStream(stream, null, bounds)
    } ?: return null
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
      sampleSize *= 2
    }
    val opts =
      BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
      }
    context.contentResolver.openInputStream(uri)?.use { stream ->
      BitmapFactory.decodeStream(stream, null, opts)
    }
  }.getOrNull()

private fun extractVideoFrame(file: File, timeUs: Long): Bitmap? =
  runCatching {
    val retriever = MediaMetadataRetriever()
    try {
      retriever.setDataSource(file.absolutePath)
      val safeUs = timeUs.coerceAtLeast(0L)
      retriever.getFrameAtTime(safeUs, MediaMetadataRetriever.OPTION_CLOSEST)
        ?: retriever.getFrameAtTime(safeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        ?: retriever.getFrameAtTime(0L)
    } finally {
      runCatching { retriever.release() }
    }
  }.getOrNull()

private fun extractVideoFrameFromUri(context: Context, uriString: String, timeUs: Long): Bitmap? =
  runCatching {
    val retriever = MediaMetadataRetriever()
    try {
      retriever.setDataSource(context, Uri.parse(uriString))
      val safeUs = timeUs.coerceAtLeast(0L)
      retriever.getFrameAtTime(safeUs, MediaMetadataRetriever.OPTION_CLOSEST)
        ?: retriever.getFrameAtTime(safeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        ?: retriever.getFrameAtTime(0L)
    } finally {
      runCatching { retriever.release() }
    }
  }.getOrNull()

private fun cropBitmapNormalized(
  source: Bitmap,
  cropLeft: Float,
  cropTop: Float,
  cropRight: Float,
  cropBottom: Float,
): Bitmap {
  if (cropLeft <= 0.005f && cropTop <= 0.005f && cropRight >= 0.995f && cropBottom >= 0.995f) {
    return source
  }
  val sw = source.width.coerceAtLeast(2)
  val sh = source.height.coerceAtLeast(2)
  val l = (cropLeft.coerceIn(0f, 0.85f) * sw).toInt().coerceIn(0, sw - 2)
  val t = (cropTop.coerceIn(0f, 0.85f) * sh).toInt().coerceIn(0, sh - 2)
  val r = (cropRight.coerceIn(cropLeft + 0.1f, 1f) * sw).toInt().coerceIn(l + 1, sw)
  val b = (cropBottom.coerceIn(cropTop + 0.1f, 1f) * sh).toInt().coerceIn(t + 1, sh)
  val cw = (r - l).coerceAtLeast(1)
  val ch = (b - t).coerceAtLeast(1)
  return runCatching { Bitmap.createBitmap(source, l, t, cw, ch) }.getOrDefault(source)
}
