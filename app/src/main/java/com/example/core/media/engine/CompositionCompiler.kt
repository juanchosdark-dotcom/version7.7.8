package com.example.core.media.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.Size as Media3Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.example.core.media.audio.AudioFadeCurve
import com.example.core.media.audio.EnvelopeAudioProcessor
import com.example.core.media.model.EngineTelemetryTracker
import com.example.core.media.model.MediaRenderTarget
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.ColorGradeBounds
import com.example.core.model.ColorGradingEngine
import com.example.core.model.DuckingWindow
import com.example.core.model.LutPreset
import com.example.core.model.MediaAsset
import com.example.core.model.OverlayBitmapRasterizer
import com.example.core.model.OverlayContentKind
import com.example.core.model.OverlayLayoutMath
import com.example.core.model.SpeedCurveEngine
import com.example.core.model.SpeedCurvePoint
import com.example.core.model.SubtitleAlignment
import com.example.core.model.SubtitleAnimation
import com.example.core.model.SubtitleAnimationMath
import com.example.core.model.SubtitleRenderMath
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.TransitionType
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Coordinates safe bitmap recycling across export compositions so Media3 GL/frame pipelines
 * never observe a recycled LUT/overlay/subtitle [Bitmap] while an export is active or queued.
 */
object ExportBitmapLifecycleGuard {
  private val lock = Any()
  private var activeRenderLeases: Int = 0
  private var queueHasActiveOrQueuedExports: Boolean = false
  private val deferredRecycles = Collections.newSetFromMap(IdentityHashMap<Bitmap, Boolean>())

  fun isExportProtected(): Boolean =
    synchronized(lock) { activeRenderLeases > 0 || queueHasActiveOrQueuedExports }

  fun acquireExportLease(): AutoCloseable {
    synchronized(lock) { activeRenderLeases += 1 }
    return AutoCloseable { releaseExportLease() }
  }

  fun releaseExportLease() {
    val toFlush: List<Bitmap>
    synchronized(lock) {
      activeRenderLeases = (activeRenderLeases - 1).coerceAtLeast(0)
      toFlush = drainIfUnprotectedLocked()
    }
    recycleBitmapsSafely(toFlush)
  }

  fun setQueuedExportsActive(hasQueuedOrRunning: Boolean) {
    val toFlush: List<Bitmap>
    synchronized(lock) {
      queueHasActiveOrQueuedExports = hasQueuedOrRunning
      toFlush = drainIfUnprotectedLocked()
    }
    recycleBitmapsSafely(toFlush)
  }

  fun deferOrRecycle(bitmap: Bitmap?) {
    if (bitmap == null || bitmap.isRecycled) return
    val shouldRecycleNow: Boolean
    synchronized(lock) {
      if (activeRenderLeases > 0 || queueHasActiveOrQueuedExports) {
        deferredRecycles.add(bitmap)
        shouldRecycleNow = false
      } else {
        shouldRecycleNow = true
      }
    }
    if (shouldRecycleNow && !bitmap.isRecycled) {
      runCatching { bitmap.recycle() }
    }
  }

  fun deferOrRecycleAll(bitmaps: Iterable<Bitmap?>) {
    val recycleNow = mutableListOf<Bitmap>()
    synchronized(lock) {
      val protected = activeRenderLeases > 0 || queueHasActiveOrQueuedExports
      for (bmp in bitmaps) {
        if (bmp == null || bmp.isRecycled) continue
        if (protected) {
          deferredRecycles.add(bmp)
        } else {
          recycleNow += bmp
        }
      }
    }
    recycleBitmapsSafely(recycleNow)
  }

  fun flushIfIdle(): Int {
    val toFlush = synchronized(lock) { drainIfUnprotectedLocked() }
    recycleBitmapsSafely(toFlush)
    return toFlush.size
  }

  internal fun deferredCount(): Int = synchronized(lock) { deferredRecycles.size }

  internal fun resetForTesting() {
    val toFlush: List<Bitmap>
    synchronized(lock) {
      activeRenderLeases = 0
      queueHasActiveOrQueuedExports = false
      toFlush = deferredRecycles.toList()
      deferredRecycles.clear()
    }
    recycleBitmapsSafely(toFlush)
  }

  private fun drainIfUnprotectedLocked(): List<Bitmap> {
    if (activeRenderLeases > 0 || queueHasActiveOrQueuedExports || deferredRecycles.isEmpty()) {
      return emptyList()
    }
    val list = deferredRecycles.toList()
    deferredRecycles.clear()
    return list
  }

  private fun recycleBitmapsSafely(bitmaps: List<Bitmap>) {
    for (bmp in bitmaps) {
      if (!bmp.isRecycled) {
        runCatching { bmp.recycle() }
      }
    }
  }
}

sealed interface CompiledCompositionResult {
  data class Ready(
    val composition: Composition,
    val totalVideoItems: Int,
    val totalAudioItems: Int,
    val usedProxyCount: Int,
    val appliedVideoEffectCount: Int = 0,
    val renderPlan: TimelineRenderPlan? = null,
  ) : CompiledCompositionResult

  data class EmptyOrMissingMedia(val reason: String) : CompiledCompositionResult
}

/**
 * Translates our portable [TimelineState] and [MediaAsset] registry into a Media3 [Composition]
 * backed by an explicit [TimelineRenderPlan].
 *
 * Includes:
 * - Pre-encode [TimelineRenderPlan] resolution with overlapping-clip trimming, source EOF/speed
 *   clamping, micro-segment coalescing, and automatic gap compensation for strict A/V sync.
 * - Multi-layer / partial-overlap [ClipKind.ADJUSTMENT] splitting and deterministic grading merge.
 * - Styled timeline [ClipKind.SUBTITLE] rendering via Media3 [OverlayEffect].
 * - Mute/Solo resolution, track gain, pan, smooth fades, and ducking via [EnvelopeAudioProcessor].
 */
@OptIn(UnstableApi::class)
class CompositionCompiler {

  private class ConstantSpeedProvider(private val speed: Float) : SpeedProvider {
    private val safeSpeed =
      speed.coerceIn(TimelineRenderPlanner.MIN_SPEED, TimelineRenderPlanner.MAX_SPEED)

    override fun getSpeed(timeUs: Long): Float = safeSpeed

    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
  }

  private class VariableCurveSpeedProvider(
    private val sourceSpanMs: Long,
    private val baseSpeed: Float,
    private val speedCurve: List<SpeedCurvePoint>,
  ) : SpeedProvider {
    private val safeSpanUs = sourceSpanMs.coerceAtLeast(1L) * 1_000L

    override fun getSpeed(timeUs: Long): Float =
      SpeedCurveEngine.instantaneousSpeedAtSourceMs(
        sourceOffsetMs = timeUs.coerceAtLeast(0L) / 1_000L,
        sourceSpanMs = sourceSpanMs.coerceAtLeast(1L),
        baseSpeed = baseSpeed,
        speedCurve = speedCurve,
      )

    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long {
      val next = timeUs.coerceAtLeast(0L) + 50_000L
      return if (next < safeSpanUs) next else C.TIME_UNSET
    }
  }

  /**
   * Triple-buffered frame bitmap pool so Media3's GL thread can safely upload/reference the
   * previously returned [Bitmap] without hitting `isRecycled` crashes, while avoiding repeated
   * 1080x1920 bitmap allocations and ensuring a distinct [Bitmap] instance whenever content changes.
   */
  internal class SafeBitmapBufferRing(private val slotCount: Int = 3) {
    private val lock = Any()
    private val slots = arrayOfNulls<Bitmap>(slotCount.coerceAtLeast(2))
    private var cursor = -1

    fun acquire(width: Int, height: Int): Bitmap {
      val safeW = width.coerceAtLeast(16)
      val safeH = height.coerceAtLeast(16)
      synchronized(lock) {
        cursor = (cursor + 1) % slots.size
        val existing = slots[cursor]
        if (
          existing != null &&
            !existing.isRecycled &&
            existing.isMutable &&
            existing.width == safeW &&
            existing.height == safeH
        ) {
          val cleared = runCatching { existing.eraseColor(Color.TRANSPARENT) }.isSuccess
          if (cleared && !existing.isRecycled) {
            EngineTelemetryTracker.recordPoolReuse()
            return existing
          }
        }
        if (existing != null && !existing.isRecycled) {
          ExportBitmapLifecycleGuard.deferOrRecycle(existing)
        }
        val fresh = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        slots[cursor] = fresh
        return fresh
      }
    }

    fun releaseAll() {
      val toDispose = mutableListOf<Bitmap>()
      synchronized(lock) {
        for (i in slots.indices) {
          val bmp = slots[i]
          if (bmp != null && !bmp.isRecycled) {
            toDispose += bmp
          }
          slots[i] = null
        }
        cursor = -1
      }
      ExportBitmapLifecycleGuard.deferOrRecycleAll(toDispose)
    }
  }

  /**
   * Renders active [PlannedSubtitleOverlay] items onto a reusable frame-sized transparent bitmap
   * without allocating or recycling while active, and drives smooth alpha/scale/slide-up animation
   * via [getOverlaySettings].
   */
  internal class TimelineSubtitleBitmapOverlay(
    private val subtitles: List<PlannedSubtitleOverlay>,
    private val frameWidth: Int,
    private val frameHeight: Int,
  ) : BitmapOverlay() {

    private val emptyBitmap: Bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
    private val bufferRing = SafeBitmapBufferRing(slotCount = 3)
    private val bitmapLock = Any()
    @Volatile private var isReleased = false
    private var cachedKey: String? = null
    private var cachedBitmap: Bitmap = emptyBitmap

    private val hiddenSettings =
      StaticOverlaySettings.Builder()
        .setAlphaScale(0f)
        .build()

    private val visibleSettings =
      StaticOverlaySettings.Builder()
        .setAlphaScale(1f)
        .build()

    private fun safeFallbackBitmap(): Bitmap =
      if (!emptyBitmap.isRecycled) emptyBitmap
      else Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)

    private fun activeSubtitlesAt(presentationTimeUs: Long): List<PlannedSubtitleOverlay> {
      val posMs = (presentationTimeUs.coerceAtLeast(0L) / 1_000L)
      return subtitles.filter { posMs in it.timelineStartMs until it.timelineEndMs }
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
      if (isReleased) return hiddenSettings
      val active = activeSubtitlesAt(presentationTimeUs)
      if (active.isEmpty()) return hiddenSettings
      val primary = active.first()
      if (primary.config.animation == SubtitleAnimation.NONE) return visibleSettings

      val posMs = (presentationTimeUs.coerceAtLeast(0L) / 1_000L)
      val anim =
        SubtitleAnimationMath.evaluate(
          animation = primary.config.animation,
          elapsedMs = posMs - primary.timelineStartMs,
          totalDurationMs = primary.timelineEndMs - primary.timelineStartMs,
        )
      return StaticOverlaySettings.Builder()
        .setAlphaScale(anim.alpha)
        .setScale(anim.scale, anim.scale)
        .setOverlayFrameAnchor(0f, (-anim.translationYFraction * 2f).coerceIn(-1f, 1f))
        .build()
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
      synchronized(bitmapLock) {
        if (isReleased) return safeFallbackBitmap()
        val active = activeSubtitlesAt(presentationTimeUs)
        if (active.isEmpty()) return safeFallbackBitmap()

        val key =
          active.joinToString("|") {
            val c = it.config
            "${it.clipId}:${c.text}:${c.fontFamily}:${c.alignment}:${c.fontSizeSp}:${c.textColorHex}:${c.backgroundColorHex}:${c.outlineColorHex}:${c.outlineWidthDp}:${c.verticalOffsetNormalized}:${c.horizontalOffsetNormalized}"
          }
        if (key == cachedKey && cachedBitmap !== emptyBitmap && !cachedBitmap.isRecycled) {
          return cachedBitmap
        }

        val rendered = renderSubtitlesBitmap(active)
        if (rendered.isRecycled) {
          return safeFallbackBitmap()
        }
        cachedBitmap = rendered
        cachedKey = key
        return rendered
      }
    }

    override fun release() {
      synchronized(bitmapLock) {
        if (isReleased) return
        isReleased = true
        super.release()
        bufferRing.releaseAll()
        ExportBitmapLifecycleGuard.deferOrRecycle(emptyBitmap)
        cachedBitmap = emptyBitmap
        cachedKey = null
      }
    }

    private fun renderSubtitlesBitmap(active: List<PlannedSubtitleOverlay>): Bitmap {
      val w = KeyframeMedia3Effects.alignEvenDimension(frameWidth, minSize = 320, maxSize = 1920)
      val h = KeyframeMedia3Effects.alignEvenDimension(frameHeight, minSize = 240, maxSize = 1920)
      val acquired = bufferRing.acquire(w, h)
      val bitmap =
        if (!acquired.isRecycled && acquired.isMutable) {
          acquired
        } else {
          Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        }
      val canvas = Canvas(bitmap)

      for (sub in active) {
        val cfg = sub.config
        val metrics = SubtitleRenderMath.computeMetrics(cfg, w.toFloat(), h.toFloat())
        val resolvedSize = metrics.fontSizePx
        val resolvedTypeface = resolveTypeface(cfg.fontFamily)

        val textPaint =
          TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = parseColorOrDefault(cfg.textColorHex, Color.WHITE)
            textSize = resolvedSize
            typeface = resolvedTypeface
            setShadowLayer(
              4f * metrics.scaleFactor,
              0f,
              2f * metrics.scaleFactor,
              Color.argb(180, 0, 0, 0),
            )
          }

        val maxTextWidth = (w - metrics.marginHorizontalPx * 2f).roundToInt().coerceAtLeast(160)
        val layout =
          StaticLayout.Builder.obtain(cfg.text, 0, cfg.text.length, textPaint, maxTextWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

        val textHeight = layout.height.toFloat()
        val maxLineWidth =
          (0 until layout.lineCount)
            .maxOfOrNull { layout.getLineWidth(it) }
            ?.coerceAtLeast(64f)
            ?: maxTextWidth.toFloat()

        val padH = metrics.padHorizontalPx
        val padV = metrics.padVerticalPx
        val boxWidth = (maxLineWidth + padH * 2f).coerceAtMost(w * 0.92f)
        val boxHeight = textHeight + padV * 2f
        val boxLeft =
          ((w - boxWidth) / 2f + metrics.horizontalShiftPx)
            .coerceIn(8f, (w - boxWidth - 8f).coerceAtLeast(8f))
        val marginV = metrics.marginVerticalPx
        val baseTop =
          when (cfg.alignment) {
            SubtitleAlignment.TOP_CENTER -> marginV
            SubtitleAlignment.MIDDLE_CENTER -> (h - boxHeight) / 2f
            SubtitleAlignment.BOTTOM_CENTER -> h - marginV - boxHeight
          }
        val boxTop =
          (baseTop + metrics.verticalShiftPx)
            .coerceIn(8f, (h - boxHeight - 8f).coerceAtLeast(8f))

        val bgColor = parseColorOrDefault(cfg.backgroundColorHex, Color.argb(140, 0, 0, 0))
        if (Color.alpha(bgColor) > 0) {
          val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
          val rect = RectF(boxLeft, boxTop, boxLeft + boxWidth, boxTop + boxHeight)
          val radius = metrics.cornerRadiusPx
          canvas.drawRoundRect(rect, radius, radius, bgPaint)
        }

        canvas.save()
        val textLeft = boxLeft + padH - ((maxTextWidth - maxLineWidth).coerceAtLeast(0f) / 2f)
        canvas.translate(textLeft, boxTop + padV)

        val outlineColor = parseColorOrDefault(cfg.outlineColorHex, Color.argb(204, 0, 0, 0))
        if (cfg.outlineWidthDp > 0.05f && Color.alpha(outlineColor) > 0) {
          val strokePaint =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
              color = outlineColor
              textSize = resolvedSize
              typeface = resolvedTypeface
              style = Paint.Style.STROKE
              strokeJoin = Paint.Join.ROUND
              strokeCap = Paint.Cap.ROUND
              strokeWidth = metrics.outlineStrokeWidthPx
            }
          val strokeLayout =
            StaticLayout.Builder.obtain(cfg.text, 0, cfg.text.length, strokePaint, maxTextWidth)
              .setAlignment(Layout.Alignment.ALIGN_CENTER)
              .setIncludePad(false)
              .build()
          strokeLayout.draw(canvas)
        }

        layout.draw(canvas)
        canvas.restore()
      }

      return bitmap
    }

    private fun parseColorOrDefault(hex: String, fallback: Int): Int =
      runCatching { Color.parseColor(hex) }.getOrDefault(fallback)

    private fun resolveTypeface(family: String): Typeface =
      when {
        family.contains("medium", ignoreCase = true) || family.contains("bold", ignoreCase = true) ->
          Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        family.contains("condensed", ignoreCase = true) ->
          Typeface.create("sans-serif-condensed", Typeface.BOLD)
        family.contains("serif", ignoreCase = true) && !family.contains("sans", ignoreCase = true) ->
          Typeface.SERIF
        family.contains("mono", ignoreCase = true) -> Typeface.MONOSPACE
        else -> Typeface.SANS_SERIF
      }
  }

  /**
   * Composites active [PlannedOverlaySegment]s (transparent PNG/JPG images, stickers, logos, or
   * animated VIDEO_PIP frames) onto the exported video with clip transform, scale, rotation, and opacity.
   */
  internal class TimelineGraphicOverlayBitmapOverlay(
    private val overlays: List<PlannedOverlaySegment>,
    private val frameWidth: Int,
    private val frameHeight: Int,
    private val customLutPresets: List<LutPreset> = emptyList(),
  ) : BitmapOverlay() {

    companion object {
      private const val PIP_EXPORT_FRAME_QUANT_MS = 100L
      private const val DEFAULT_TOTAL_BITMAP_CACHE_BUDGET_BYTES = 60L * 1024L * 1024L
      private const val MIN_OVERLAY_CACHE_BUDGET_BYTES = 6L * 1024L * 1024L

      @Volatile
      private var configuredTelemetryBudgetBytes: Long = DEFAULT_TOTAL_BITMAP_CACHE_BUDGET_BYTES

      fun configureBitmapCacheBudgetBytes(budgetBytes: Long) {
        configuredTelemetryBudgetBytes = budgetBytes.coerceAtLeast(MIN_OVERLAY_CACHE_BUDGET_BYTES)
      }

      fun currentEffectiveOverlayCacheBudgetBytes(): Long =
        minOf(DEFAULT_TOTAL_BITMAP_CACHE_BUDGET_BYTES, configuredTelemetryBudgetBytes)
    }

    private data class ResolvedOverlayDrawItem(
      val seg: PlannedOverlaySegment,
      val eval: com.example.core.model.EvaluatedClipProperties,
      val bitmap: Bitmap,
      val contentToken: String,
    )

    private val effectiveOverlayBudgetBytes: Long = currentEffectiveOverlayCacheBudgetBytes()
    private val telemetryBudgetSnapshotBytes: Long = configuredTelemetryBudgetBytes
    private val decodedBudgetBytes: Int =
      (effectiveOverlayBudgetBytes * 40L / 100L).toInt().coerceAtLeast(2 * 1024 * 1024)
    private val croppedBudgetBytes: Int =
      (effectiveOverlayBudgetBytes * 20L / 100L).toInt().coerceAtLeast(1 * 1024 * 1024)
    private val pipBudgetBytes: Int =
      (effectiveOverlayBudgetBytes - decodedBudgetBytes - croppedBudgetBytes)
        .toInt()
        .coerceAtLeast(2 * 1024 * 1024)

    private fun createMbBoundedBitmapCache(budgetBytes: Int): LruCache<String, Bitmap> =
      object : LruCache<String, Bitmap>(budgetBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int =
          if (value.isRecycled) 1 else value.allocationByteCount.coerceAtLeast(1)

        override fun entryRemoved(
          evicted: Boolean,
          key: String,
          oldValue: Bitmap,
          newValue: Bitmap?,
        ) {
          if (evicted && oldValue !== newValue) {
            ExportBitmapLifecycleGuard.deferOrRecycle(oldValue)
          }
        }
      }

    private fun syncBitmapCacheTelemetry() {
      val used =
        decodedSourceCache.size().toLong() +
          croppedSourceCache.size().toLong() +
          pipFrameCache.size().toLong()
      val reportBudget =
        maxOf(
          EngineTelemetryTracker.snapshot().bitmapCacheBudgetBytes,
          telemetryBudgetSnapshotBytes,
        )
      EngineTelemetryTracker.updateBitmapCacheStats(used, reportBudget)
    }

    private val emptyBitmap: Bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
    private val bufferRing = SafeBitmapBufferRing(slotCount = 3)
    private val overlayLock = Any()
    private val decodedSourceCache = createMbBoundedBitmapCache(decodedBudgetBytes)
    private val croppedSourceCache = createMbBoundedBitmapCache(croppedBudgetBytes)
    private val pipRetrievers = ConcurrentHashMap<String, MediaMetadataRetriever>()
    private val prefetchRetrievers = ConcurrentHashMap<String, MediaMetadataRetriever>()
    private val pipFrameCache = createMbBoundedBitmapCache(pipBudgetBytes)
    private val failedPipKeys = ConcurrentHashMap.newKeySet<String>()
    private val inFlightPipPrefetches = ConcurrentHashMap<String, Future<Bitmap?>>()
    private val lastPipBitmapByPath = ConcurrentHashMap<String, Bitmap>()
    private val lastPrefetchOriginByPath = ConcurrentHashMap<String, Long>()
    private val prefetchLock = Any()
    private val scrubGeneration = AtomicLong(0L)
    @Volatile private var pipPrefetchExecutor: ExecutorService? = null
    @Volatile private var isReleased = false
    private var cachedKey: String? = null
    private var lastRenderedContentKey: String? = null
    private var cachedBitmap: Bitmap = emptyBitmap

    private fun safeFallbackBitmap(): Bitmap =
      if (!emptyBitmap.isRecycled) emptyBitmap
      else Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)

    private val hiddenSettings =
      StaticOverlaySettings.Builder()
        .setAlphaScale(0f)
        .build()

    private val visibleSettings =
      StaticOverlaySettings.Builder()
        .setAlphaScale(1f)
        .build()

    private fun activeAt(presentationTimeUs: Long): List<PlannedOverlaySegment> {
      val posMs = (presentationTimeUs.coerceAtLeast(0L) / 1_000L)
      return overlays.filter { posMs in it.timelineStartMs until it.timelineEndMs }
    }

    private fun computePipSourceBucketMs(
      seg: PlannedOverlaySegment,
      relTimelineMs: Long,
    ): Long {
      if (seg.overlayKind != OverlayContentKind.VIDEO_PIP) return -1L
      val rawSrcOffset =
        if (seg.clip.hasVariableSpeed && seg.clip.sourceSpanMs > 0L) {
          SpeedCurveEngine.timelineOffsetMsToSourceMs(
            timelineOffsetMs = relTimelineMs,
            sourceSpanMs = seg.clip.sourceSpanMs,
            baseSpeed = seg.clip.speed,
            speedCurve = seg.clip.speedCurve,
          )
        } else {
          (relTimelineMs * seg.clip.speed.coerceIn(0.25f, 4.0f)).roundToLong()
        }
      val absSourceMs =
        (seg.clip.sourceInMs + rawSrcOffset)
          .coerceIn(seg.clip.sourceInMs, seg.clip.sourceOutMs.coerceAtLeast(seg.clip.sourceInMs))
      return (absSourceMs / PIP_EXPORT_FRAME_QUANT_MS) * PIP_EXPORT_FRAME_QUANT_MS
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
      if (isReleased || activeAt(presentationTimeUs).isEmpty()) hiddenSettings else visibleSettings

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
      synchronized(overlayLock) {
        if (isReleased) return safeFallbackBitmap()
        val posMs = (presentationTimeUs.coerceAtLeast(0L) / 1_000L)
        val active = activeAt(presentationTimeUs)
        if (active.isEmpty()) return safeFallbackBitmap()

        val key =
          active.joinToString("|") { seg ->
            val rel = (posMs - seg.timelineStartMs).coerceIn(0L, seg.clip.durationMs)
            val eval = seg.clip.evaluatePropertiesAt(rel)
            val v = seg.clip.videoConfig
            val adj = seg.effectiveAdjustment
            val pipBucket = computePipSourceBucketMs(seg, rel)
            val animBucket =
              if (com.example.core.model.GraphicOverlayLibrary.isAnimatedOverlay(seg.stickerId)) {
                (rel / 100L) * 100L
              } else {
                -1L
              }
            "${seg.clip.clipId}:$pipBucket:$animBucket:${eval.scale}:${eval.offsetX}:${eval.offsetY}:${eval.rotationDegrees}:${eval.opacity}:${v?.cropLeft}:${v?.cropTop}:${v?.cropRight}:${v?.cropBottom}:${v?.brightness}:${v?.contrast}:${v?.saturation}:${v?.lutPresetId}:${adj?.lutPresetId}:${adj?.contrast}:${adj?.brightness}"
          }
        if (key == cachedKey && cachedBitmap !== emptyBitmap && !cachedBitmap.isRecycled) {
          return cachedBitmap
        }

        val resolvedItems =
          active.mapNotNull { seg ->
            val rel = (posMs - seg.timelineStartMs).coerceIn(0L, seg.clip.durationMs)
            val eval = seg.clip.evaluatePropertiesAt(rel)
            val rawBmp = resolveOverlayBitmap(seg, rel)?.takeIf { !it.isRecycled } ?: return@mapNotNull null
            val bmp = cropOverlayBitmap(seg.clip.clipId, rawBmp, seg.clip.videoConfig)
            if (bmp.isRecycled) return@mapNotNull null
            val v = seg.clip.videoConfig
            val adj = seg.effectiveAdjustment
            val token =
              "${seg.clip.clipId}:${System.identityHashCode(bmp)}:${eval.scale}:${eval.offsetX}:${eval.offsetY}:${eval.rotationDegrees}:${eval.opacity}:${v?.brightness}:${v?.contrast}:${v?.saturation}:${v?.lutPresetId}:${adj?.lutPresetId}:${adj?.contrast}:${adj?.brightness}"
            ResolvedOverlayDrawItem(seg = seg, eval = eval, bitmap = bmp, contentToken = token)
          }

        if (resolvedItems.isEmpty()) {
          return safeFallbackBitmap()
        }

        val contentKey = resolvedItems.joinToString("|") { it.contentToken }
        if (contentKey == lastRenderedContentKey && cachedBitmap !== emptyBitmap && !cachedBitmap.isRecycled) {
          cachedKey = key
          return cachedBitmap
        }

        val safeW = KeyframeMedia3Effects.alignEvenDimension(frameWidth, minSize = 16)
        val safeH = KeyframeMedia3Effects.alignEvenDimension(frameHeight, minSize = 16)
        val acquiredFrame = bufferRing.acquire(safeW, safeH)
        val frameBitmap =
          if (!acquiredFrame.isRecycled && acquiredFrame.isMutable) {
            acquiredFrame
          } else {
            Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
          }
        val canvas = Canvas(frameBitmap)

        for (item in resolvedItems) {
          val seg = item.seg
          val eval = item.eval
          val bmp = item.bitmap
          if (bmp.isRecycled) continue
          val aspect = if (bmp.height > 0) bmp.width.toFloat() / bmp.height.toFloat() else 1f
          val (targetW, targetH) =
            OverlayLayoutMath.computeOverlayBoxPx(
              frameWidth = safeW.toFloat(),
              frameHeight = safeH.toFloat(),
              overlayKind = seg.overlayKind,
              sourceAspect = aspect,
              scale = eval.scale,
              stickerId = seg.stickerId,
            )

          val cx = safeW * (0.5f + eval.offsetX.coerceIn(-1f, 1f) * 0.5f)
          val cy = safeH * (0.5f + eval.offsetY.coerceIn(-1f, 1f) * 0.5f)

          val gradePipeline =
            if (seg.clip.videoConfig != null || seg.effectiveAdjustment != null) {
              ColorGradingEngine.buildPipeline(
                videoCfg = seg.clip.videoConfig,
                adjustmentCfg = seg.effectiveAdjustment,
                evaluatedClipOpacity = eval.opacity,
                customPresets = customLutPresets,
              )
            } else {
              null
            }
          val paint =
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
              alpha = (eval.opacity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
              if (gradePipeline != null) {
                val g = gradePipeline.combinedGrade
                val hasColor =
                  abs(g.brightness) > 0.01f ||
                    abs(g.exposure) > 0.01f ||
                    abs(g.contrast - 1f) > 0.01f ||
                    abs(g.saturation - 1f) > 0.01f ||
                    abs(g.temperature) > 0.01f ||
                    abs(g.tint) > 0.01f ||
                    abs(g.shadows) > 0.01f ||
                    abs(g.blacks) > 0.01f
                if (hasColor) {
                  colorFilter = ColorMatrixColorFilter(ColorMatrix(ColorGradingEngine.buildAndroidColorMatrix(g)))
                }
              }
            }

          val matrix = AndroidMatrix()
          matrix.postScale(targetW / bmp.width.coerceAtLeast(1), targetH / bmp.height.coerceAtLeast(1))
          matrix.postTranslate(-targetW / 2f, -targetH / 2f)
          matrix.postRotate(eval.rotationDegrees)
          matrix.postTranslate(cx, cy)
          if (!bmp.isRecycled && !frameBitmap.isRecycled) {
            canvas.drawBitmap(bmp, matrix, paint)
          }
        }

        if (frameBitmap.isRecycled) {
          return safeFallbackBitmap()
        }
        cachedKey = key
        lastRenderedContentKey = contentKey
        cachedBitmap = frameBitmap
        return frameBitmap
      }
    }

    override fun release() {
      isReleased = true
      val executorToAwait: ExecutorService?
      synchronized(prefetchLock) {
        inFlightPipPrefetches.values.forEach { future ->
          runCatching { future.cancel(true) }
        }
        inFlightPipPrefetches.clear()
        executorToAwait = pipPrefetchExecutor
        pipPrefetchExecutor = null
        runCatching { executorToAwait?.shutdownNow() }
      }
      if (executorToAwait != null) {
        runCatching { executorToAwait.awaitTermination(300L, TimeUnit.MILLISECONDS) }
      }

      synchronized(overlayLock) {
        scrubGeneration.incrementAndGet()
        super.release()
        val toRecycle = Collections.newSetFromMap(IdentityHashMap<Bitmap, Boolean>())
        decodedSourceCache.snapshot().values.forEach { bmp -> toRecycle.add(bmp) }
        croppedSourceCache.snapshot().values.forEach { bmp -> toRecycle.add(bmp) }
        pipFrameCache.snapshot().values.forEach { bmp -> toRecycle.add(bmp) }
        lastPipBitmapByPath.values.forEach { bmp -> toRecycle.add(bmp) }
        toRecycle.add(emptyBitmap)

        decodedSourceCache.evictAll()
        croppedSourceCache.evictAll()
        pipFrameCache.evictAll()
        lastPipBitmapByPath.clear()
        failedPipKeys.clear()
        syncBitmapCacheTelemetry()

        bufferRing.releaseAll()
        ExportBitmapLifecycleGuard.deferOrRecycleAll(toRecycle)

        pipRetrievers.values.forEach { retriever ->
          runCatching { retriever.release() }
        }
        pipRetrievers.clear()
        prefetchRetrievers.values.forEach { retriever ->
          runCatching { retriever.release() }
        }
        prefetchRetrievers.clear()

        cachedBitmap = emptyBitmap
        cachedKey = null
        lastRenderedContentKey = null
      }
    }

    private fun cropOverlayBitmap(
      clipId: String,
      source: Bitmap,
      cfg: com.example.core.model.VideoClipConfig?,
    ): Bitmap {
      if (source.isRecycled || cfg == null || !cfg.hasCrop) return source
      val sw = source.width.coerceAtLeast(2)
      val sh = source.height.coerceAtLeast(2)
      val safeLeft = ColorGradeBounds.clampCropLeft(cfg.cropLeft)
      val safeTop = ColorGradeBounds.clampCropTop(cfg.cropTop)
      val safeRight = ColorGradeBounds.clampCropRight(cfg.cropRight, safeLeft)
      val safeBottom = ColorGradeBounds.clampCropBottom(cfg.cropBottom, safeTop)
      val leftPx = (safeLeft * sw).roundToInt().coerceIn(0, sw - 2)
      val topPx = (safeTop * sh).roundToInt().coerceIn(0, sh - 2)
      val rightPx = (safeRight * sw).roundToInt().coerceIn(leftPx + 1, sw)
      val bottomPx = (safeBottom * sh).roundToInt().coerceIn(topPx + 1, sh)
      val cropW = (rightPx - leftPx).coerceAtLeast(1)
      val cropH = (bottomPx - topPx).coerceAtLeast(1)
      val cropKey = "$clipId:${System.identityHashCode(source)}:$leftPx:$topPx:$cropW:$cropH"
      croppedSourceCache.get(cropKey)?.takeIf { !it.isRecycled }?.let {
        EngineTelemetryTracker.recordCacheAccess(hit = true)
        return it
      }
      EngineTelemetryTracker.recordCacheAccess(hit = false)
      if (source.isRecycled) return source
      val cropped = runCatching { Bitmap.createBitmap(source, leftPx, topPx, cropW, cropH) }.getOrDefault(source)
      if (cropped !== source && !cropped.isRecycled) {
        croppedSourceCache.put(cropKey, cropped)
        syncBitmapCacheTelemetry()
      }
      return cropped
    }

    private fun resolveOverlayBitmap(
      seg: PlannedOverlaySegment,
      relTimelineMs: Long,
    ): Bitmap? {
      if (isReleased) return null
      if (seg.overlayKind == OverlayContentKind.STICKER || seg.overlayKind == OverlayContentKind.LOGO) {
        val isAnimated = com.example.core.model.GraphicOverlayLibrary.isAnimatedOverlay(seg.stickerId)
        val animBucket = if (isAnimated) (relTimelineMs / 100L) * 100L else 0L
        val cacheKey = "sticker:${seg.stickerId}:$animBucket"
        decodedSourceCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let {
          EngineTelemetryTracker.recordCacheAccess(hit = true)
          return it
        }
        EngineTelemetryTracker.recordCacheAccess(hit = false)
        val (prefW, prefH) =
          com.example.core.model.GraphicOverlayLibrary.preferredBitmapDimensions(seg.stickerId)
        val rendered =
          OverlayBitmapRasterizer.renderStickerBitmap(
            stickerId = seg.stickerId,
            widthPx = prefW,
            heightPx = prefH,
            elapsedMs = animBucket,
            durationMs = seg.clip.durationMs.coerceAtLeast(400L),
          )
        if (!rendered.isRecycled) {
          decodedSourceCache.put(cacheKey, rendered)
          syncBitmapCacheTelemetry()
        }
        return rendered
      }
      val file = seg.mediaSource?.sourceFile ?: return null
      if (seg.overlayKind == OverlayContentKind.VIDEO_PIP) {
        return resolvePipVideoFrameBitmap(file, computePipSourceBucketMs(seg, relTimelineMs))
      }
      val fileKey = file.absolutePath
      decodedSourceCache.get(fileKey)?.takeIf { !it.isRecycled }?.let {
        EngineTelemetryTracker.recordCacheAccess(hit = true)
        return it
      }
      EngineTelemetryTracker.recordCacheAccess(hit = false)
      val decoded = decodeCappedOverlayBitmap(file)
      if (decoded != null && !decoded.isRecycled) {
        decodedSourceCache.put(fileKey, decoded)
        syncBitmapCacheTelemetry()
        return decoded
      }
      return null
    }

    private fun resolvePipVideoFrameBitmap(
      file: File,
      sourceBucketMs: Long,
    ): Bitmap? {
      if (isReleased || !file.exists() || file.length() <= 0L) return null
      val safeBucketMs = sourceBucketMs.coerceAtLeast(0L)
      val frameKey = "${file.absolutePath}:$safeBucketMs"

      pipFrameCache.get(frameKey)?.takeIf { !it.isRecycled }?.let { cached ->
        EngineTelemetryTracker.recordCacheAccess(hit = true)
        schedulePipPrefetch(file, safeBucketMs)
        return cached
      }
      EngineTelemetryTracker.recordCacheAccess(hit = false)

      if (frameKey in failedPipKeys) {
        return lastPipBitmapByPath[file.absolutePath]?.takeIf { !it.isRecycled }
      }

      val inFlight = inFlightPipPrefetches.remove(frameKey)
      if (inFlight != null) {
        val prefetched = runCatching { inFlight.get() }.getOrNull()
        if (prefetched != null && !prefetched.isRecycled) {
          pipFrameCache.put(frameKey, prefetched)
          lastPipBitmapByPath[file.absolutePath] = prefetched
          syncBitmapCacheTelemetry()
          schedulePipPrefetch(file, safeBucketMs)
          return prefetched
        }
      }

      val decoded = decodePipFrameWithRetriever(pipRetrievers, file, safeBucketMs)
      if (decoded != null && !decoded.isRecycled) {
        pipFrameCache.put(frameKey, decoded)
        lastPipBitmapByPath[file.absolutePath] = decoded
        syncBitmapCacheTelemetry()
        schedulePipPrefetch(file, safeBucketMs)
        return decoded
      }

      failedPipKeys.add(frameKey)
      return lastPipBitmapByPath[file.absolutePath]?.takeIf { !it.isRecycled }
    }

    private fun decodePipFrameWithRetriever(
      retrieverPool: ConcurrentHashMap<String, MediaMetadataRetriever>,
      file: File,
      bucketMs: Long,
    ): Bitmap? {
      if (isReleased) return null
      val retriever =
        retrieverPool[file.absolutePath]
          ?: runCatching {
            MediaMetadataRetriever().apply { setDataSource(file.absolutePath) }
          }.getOrNull()?.also { created ->
            val existing = retrieverPool.putIfAbsent(file.absolutePath, created)
            if (existing != null) {
              runCatching { created.release() }
            }
          }
          ?: return null
      return runCatching {
        val rawFrame =
          retriever.getFrameAtTime(bucketMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: retriever.getFrameAtTime(0L)
        rawFrame?.let { capOverlayBitmapDimension(it) }
      }.getOrNull()
    }

    private fun schedulePipPrefetch(file: File, currentBucketMs: Long) {
      if (isReleased || !file.exists() || file.length() <= 0L) return
      val targetWindow =
        setOf(
          currentBucketMs + PIP_EXPORT_FRAME_QUANT_MS,
          currentBucketMs + PIP_EXPORT_FRAME_QUANT_MS * 2,
        )
      val prevOrigin = lastPrefetchOriginByPath.put(file.absolutePath, currentBucketMs)
      val jumpedRapidly =
        prevOrigin != null &&
          (currentBucketMs < prevOrigin || currentBucketMs - prevOrigin > PIP_EXPORT_FRAME_QUANT_MS * 4)
      if (jumpedRapidly) {
        scrubGeneration.incrementAndGet()
      }
      val pathPrefix = "${file.absolutePath}:"
      val staleKeys =
        inFlightPipPrefetches.keys.filter { key ->
          if (!key.startsWith(pathPrefix)) return@filter false
          val bucket = key.removePrefix(pathPrefix).toLongOrNull() ?: return@filter true
          bucket !in targetWindow
        }
      for (staleKey in staleKeys) {
        inFlightPipPrefetches.remove(staleKey)?.let { future ->
          runCatching { future.cancel(true) }
        }
      }

      val generation = scrubGeneration.get()
      val executor =
        synchronized(prefetchLock) {
          if (isReleased) return
          pipPrefetchExecutor
            ?: Executors.newSingleThreadExecutor { runnable ->
              Thread(runnable, "FrameLine-PipPrefetch").apply { isDaemon = true }
            }.also { pipPrefetchExecutor = it }
        }

      for (step in 1..2) {
        val nextBucket = currentBucketMs + PIP_EXPORT_FRAME_QUANT_MS * step
        val nextKey = "${file.absolutePath}:$nextBucket"
        if (
          pipFrameCache.get(nextKey)?.takeIf { !it.isRecycled } != null ||
            nextKey in failedPipKeys ||
            inFlightPipPrefetches.containsKey(nextKey)
        ) {
          continue
        }
        runCatching {
          lateinit var submitted: Future<Bitmap?>
          submitted =
            executor.submit<Bitmap?> {
              try {
                if (isReleased || generation != scrubGeneration.get()) return@submit null
                val decoded = decodePipFrameWithRetriever(prefetchRetrievers, file, nextBucket)
                if (isReleased || generation != scrubGeneration.get()) {
                  ExportBitmapLifecycleGuard.deferOrRecycle(decoded)
                  return@submit null
                }
                if (decoded != null && !decoded.isRecycled) {
                  pipFrameCache.put(nextKey, decoded)
                  lastPipBitmapByPath.putIfAbsent(file.absolutePath, decoded)
                  syncBitmapCacheTelemetry()
                } else {
                  failedPipKeys.add(nextKey)
                }
                decoded
              } finally {
                inFlightPipPrefetches.remove(nextKey, submitted)
              }
            }
          inFlightPipPrefetches.putIfAbsent(nextKey, submitted)
        }
      }
    }

    private fun capOverlayBitmapDimension(source: Bitmap): Bitmap {
      val maxDim = maxOf(frameWidth, frameHeight).coerceIn(720, 1920)
      val w = source.width
      val h = source.height
      if (w <= maxDim && h <= maxDim) return source
      val scale = maxDim.toFloat() / maxOf(w, h).toFloat()
      val targetW = (w * scale).roundToInt().coerceAtLeast(16)
      val targetH = (h * scale).roundToInt().coerceAtLeast(16)
      return runCatching { Bitmap.createScaledBitmap(source, targetW, targetH, true) }.getOrDefault(source)
    }

    private fun decodeCappedOverlayBitmap(file: File): Bitmap? =
      runCatching {
        val maxDim = maxOf(frameWidth, frameHeight).coerceIn(720, 1920)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
          while ((bounds.outWidth / sample) > maxDim || (bounds.outHeight / sample) > maxDim) {
            sample *= 2
          }
        }
        val opts =
          BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
          }
        BitmapFactory.decodeFile(file.absolutePath, opts)
      }.getOrNull()
  }

  fun plan(
    timeline: TimelineState,
    assets: List<MediaAsset>,
    projectRootDir: File,
    renderTarget: MediaRenderTarget,
    customLutPresets: List<LutPreset> = BuiltInLutPresets.registeredCustomPresets(),
  ): TimelineRenderPlan {
    val useProxies = renderTarget is MediaRenderTarget.Preview && renderTarget.useProxies
    return TimelineRenderPlanner.buildPlan(
      timeline = timeline,
      assets = assets,
      projectRootDir = projectRootDir,
      useProxies = useProxies,
      customLutPresets = customLutPresets,
    )
  }

  fun compile(
    timeline: TimelineState,
    assets: List<MediaAsset>,
    projectRootDir: File,
    renderTarget: MediaRenderTarget,
    customLutPresets: List<LutPreset> = BuiltInLutPresets.registeredCustomPresets(),
  ): CompiledCompositionResult {
    val compileStartNs = System.nanoTime()
    val renderPlan = plan(timeline, assets, projectRootDir, renderTarget, customLutPresets)
    if (renderPlan.isEmpty) {
      return CompiledCompositionResult.EmptyOrMissingMedia(
        "No hay clips multimedia locales en línea para procesar en este rango.",
      )
    }

    var appliedVideoEffectCount = 0

    // 1. Primary video track sequence(s) built from validated segments & compensated gaps
    val sequences = mutableListOf<EditedMediaItemSequence>()
    var compositorSettings: VideoCompositorSettings? = null
    val hasOverlappingTransitions =
      renderPlan.primaryVideoSegments.isNotEmpty() && renderPlan.transitionOverlaps.isNotEmpty()

    if (hasOverlappingTransitions) {
      val suppressTransitionOutIds =
        renderPlan.transitionOverlaps
          .filter {
            it.transition.type != TransitionType.FADE_BLACK &&
              it.transition.type != TransitionType.FADE_WHITE
          }
          .map { it.outgoingSegmentId }
          .toSet()
      val suppressTransitionInIds =
        renderPlan.transitionOverlaps
          .filter {
            it.transition.type != TransitionType.FADE_BLACK &&
              it.transition.type != TransitionType.FADE_WHITE
          }
          .map { it.incomingSegmentId }
          .toSet()

      val lane0Segments =
        renderPlan.primaryVideoSegments
          .filter { it.compositorLane == 0 }
          .sortedBy { it.targetTimelineStartMs }
      val lane1Segments =
        renderPlan.primaryVideoSegments
          .filter { it.compositorLane != 0 }
          .sortedBy { it.targetTimelineStartMs }

      fun buildLaneSequence(laneSegments: List<PlannedVideoSegment>): EditedMediaItemSequence {
        val builder = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO))
        var cursorMs = 0L
        for (segment in laneSegments) {
          val gapMs = (segment.targetTimelineStartMs - cursorMs).coerceAtLeast(0L)
          if (gapMs > 0L) {
            builder.addGap(gapMs * 1_000L)
          }
          val (item, effectCount) =
            buildVideoEditedItem(
              segment = segment,
              renderTarget = renderTarget,
              customLutPresets = customLutPresets,
              suppressTransitionIn = segment.segmentId in suppressTransitionInIds,
              suppressTransitionOut = segment.segmentId in suppressTransitionOutIds,
            )
          appliedVideoEffectCount += effectCount
          builder.addItem(item)
          cursorMs = segment.targetTimelineEndMs
        }
        val trailingGapMs = (renderPlan.totalPlannedDurationMs - cursorMs).coerceAtLeast(0L)
        if (trailingGapMs > 0L) {
          builder.addGap(trailingGapMs * 1_000L)
        }
        return builder.build()
      }

      if (lane0Segments.isNotEmpty()) sequences.add(buildLaneSequence(lane0Segments))
      if (lane1Segments.isNotEmpty()) sequences.add(buildLaneSequence(lane1Segments))

      if (sequences.size >= 2) {
        compositorSettings =
          object : VideoCompositorSettings {
            override fun getOutputSize(inputSizes: List<Media3Size>): Media3Size =
              CompositorTransitionEvaluator.resolveOutputSize(renderTarget, inputSizes)

            override fun getOverlaySettings(
              inputId: Int,
              presentationTimeUs: Long,
            ): OverlaySettings =
              if (inputId == 0) {
                CompositorTransitionEvaluator.evaluateLane0OverlaySettings(
                  presentationTimeUs = presentationTimeUs,
                  lane0Segments = lane0Segments,
                  overlaps = renderPlan.transitionOverlaps,
                )
              } else {
                StaticOverlaySettings.Builder().build()
              }
          }
      }
    } else if (renderPlan.primaryVideoSegments.isNotEmpty()) {
      val videoSeqBuilder =
        EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO))
      for (segment in renderPlan.primaryVideoSegments) {
        if (segment.leadingGapMs > 0L) {
          videoSeqBuilder.addGap(segment.leadingGapMs * 1_000L)
        }
        val (item, effectCount) = buildVideoEditedItem(segment, renderTarget, customLutPresets)
        appliedVideoEffectCount += effectCount
        videoSeqBuilder.addItem(item)
      }
      val lastVideoEndMs = renderPlan.primaryVideoSegments.last().targetTimelineEndMs
      val trailingGapMs = (renderPlan.totalPlannedDurationMs - lastVideoEndMs).coerceAtLeast(0L)
      if (trailingGapMs > 0L) {
        videoSeqBuilder.addGap(trailingGapMs * 1_000L)
      }
      sequences.add(videoSeqBuilder.build())
    } else if (
      (renderPlan.overlaySegments.isNotEmpty() || renderPlan.subtitleOverlays.isNotEmpty()) &&
      renderPlan.totalPlannedDurationMs > 0L
    ) {
      sequences.add(
        EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
          .addGap(renderPlan.totalPlannedDurationMs * 1_000L)
          .build(),
      )
    }

    // 2. Auxiliary audio track sequences (one gap-aligned sequence per audible audio track)
    for (audioTrack in renderPlan.audioTracks) {
      val audioSeqBuilder = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
      for (segment in audioTrack.segments) {
        if (segment.leadingGapMs > 0L) {
          audioSeqBuilder.addGap(segment.leadingGapMs * 1_000L)
        }
        audioSeqBuilder.addItem(buildAudioEditedItem(segment))
      }
      sequences.add(audioSeqBuilder.build())
    }

    val compositionEffects =
      buildCompositionWideEffects(
        renderTarget = renderTarget,
        subtitleOverlays = renderPlan.subtitleOverlays,
        overlaySegments = renderPlan.overlaySegments,
        customLutPresets = customLutPresets,
      )
    val compositionBuilder =
      Composition.Builder(sequences)
        .setEffects(compositionEffects)
        .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
    if (compositorSettings != null) {
      compositionBuilder.setVideoCompositorSettings(compositorSettings)
    }
    val composition = compositionBuilder.build()

    val compileElapsedMs = ((System.nanoTime() - compileStartNs) / 1_000_000L).coerceAtLeast(0L)
    EngineTelemetryTracker.recordCompileTime(compileElapsedMs, appliedVideoEffectCount)

    return CompiledCompositionResult.Ready(
      composition = composition,
      totalVideoItems = renderPlan.primaryVideoSegments.size,
      totalAudioItems = renderPlan.totalAudioSegmentCount,
      usedProxyCount = renderPlan.usedProxyCount,
      appliedVideoEffectCount = appliedVideoEffectCount,
      renderPlan = renderPlan,
    )
  }

  private fun buildVideoEditedItem(
    segment: PlannedVideoSegment,
    renderTarget: MediaRenderTarget,
    customLutPresets: List<LutPreset>,
    suppressTransitionIn: Boolean = false,
    suppressTransitionOut: Boolean = false,
  ): Pair<EditedMediaItem, Int> {
    val clip = segment.clip
    val sourceUri = toAndroidUri(segment.mediaSource)

    val mediaItemBuilder = MediaItem.Builder().setUri(sourceUri)
    if (segment.isImage) {
      mediaItemBuilder.setImageDurationMs(
        segment.expectedRenderedDurationMs.coerceAtLeast(TimelineRenderPlanner.MIN_RENDER_SEGMENT_MS),
      )
    } else {
      mediaItemBuilder.setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder()
          .setStartPositionMs(segment.sourceInMs)
          .setEndPositionMs(segment.sourceOutMs)
          .build(),
      )
    }
    val mediaItem = mediaItemBuilder.build()

    val (orientedSrcWidth, orientedSrcHeight) = segment.asset.fingerprint.orientedResolution()
    val baseEffects =
      KeyframeMedia3Effects.buildEffectsForClip(
        clip = clip,
        adjustment = segment.effectiveAdjustment,
        customLutPresets = customLutPresets,
        sourceWidth = orientedSrcWidth,
        sourceHeight = orientedSrcHeight,
        suppressTransitionIn = suppressTransitionIn,
        suppressTransitionOut = suppressTransitionOut,
      )
    val videoEffects =
      when (renderTarget) {
        is MediaRenderTarget.Preview -> {
          val safePreviewHeight =
            KeyframeMedia3Effects.alignEvenDimension(renderTarget.profile.targetHeight, minSize = 240)
          baseEffects + Presentation.createForHeight(safePreviewHeight)
        }
        is MediaRenderTarget.Export -> {
          val targetFps = KeyframeMedia3Effects.sanitizeFps(renderTarget.config.fps)
          val (safeWidth, safeHeight) =
            KeyframeMedia3Effects.sanitizeRenderDimensions(
              width = renderTarget.config.width,
              height = renderTarget.config.height,
            )
          val sourceFps = segment.asset.fingerprint.fps
          val effectiveInputFps =
            if (!segment.isImage && sourceFps != null && sourceFps.isFinite() && sourceFps > 0f) {
              sourceFps * segment.effectiveSpeed
            } else {
              0f
            }
          val preEffects =
            if (effectiveInputFps > targetFps.toFloat() + 0.5f) {
              listOf(FrameDropEffect.createDefaultFrameDropEffect(targetFps.toFloat()))
            } else {
              emptyList()
            }
          val itemPresentation =
            Presentation.createForWidthAndHeight(
              safeWidth,
              safeHeight,
              Presentation.LAYOUT_SCALE_TO_FIT,
            )
          preEffects + baseEffects + itemPresentation
        }
      }
    val effectCount = videoEffects.size

    val clipBaseVolume = (clip.videoConfig?.volume ?: 1f).coerceIn(0f, 2f)
    val volumeKeyframes = clip.videoConfig?.keyframes.orEmpty()
    val hasAudibleKeyframeVolume =
      volumeKeyframes.any { ((it.volume ?: clipBaseVolume) * segment.trackVolume) > 0.001f }
    val effectiveStaticVolume = (clipBaseVolume * segment.trackVolume).coerceIn(0f, 2f)
    val fadeInMs = segment.audioFadeInMs.coerceIn(0L, clip.durationMs)
    val fadeOutMs = segment.audioFadeOutMs.coerceIn(0L, clip.durationMs)
    val sourceSpanMs = (segment.sourceOutMs - segment.sourceInMs).coerceAtLeast(1L)
    val audioProcessors =
      buildAudioProcessors(
        clip = clip,
        baseVolume = clipBaseVolume,
        trackVolume = segment.trackVolume,
        fadeInMs = fadeInMs,
        fadeOutMs = fadeOutMs,
        fadeCurve = segment.audioFadeCurve,
        pan = 0.0f,
        duckingWindows = segment.duckingWindows,
        effectiveSpeed = segment.effectiveSpeed,
        preserveAudioPitch = segment.preserveAudioPitch,
        sourceSpanMs = sourceSpanMs,
        speedCurve = segment.speedCurve,
      )

    val editedBuilder =
      EditedMediaItem.Builder(mediaItem)
        .setRemoveAudio(
          segment.isImage ||
            !segment.isTrackAudible ||
            segment.trackVolume <= 0.001f ||
            (effectiveStaticVolume <= 0.001f && !hasAudibleKeyframeVolume),
        )
        .setEffects(Effects(audioProcessors, videoEffects))

    if (segment.isImage) {
      val imageFps =
        if (renderTarget is MediaRenderTarget.Export) {
          KeyframeMedia3Effects.sanitizeFps(renderTarget.config.fps)
        } else {
          30
        }
      editedBuilder.setFrameRate(imageFps)
    } else if (segment.speedCurve.size >= 2) {
      editedBuilder.setSpeed(
        VariableCurveSpeedProvider(
          sourceSpanMs = sourceSpanMs,
          baseSpeed = segment.effectiveSpeed,
          speedCurve = segment.speedCurve,
        ),
      )
    } else if (abs(segment.effectiveSpeed - 1.0f) > 0.005f) {
      editedBuilder.setSpeed(ConstantSpeedProvider(segment.effectiveSpeed))
    }

    return editedBuilder.build() to effectCount
  }

  private fun buildAudioEditedItem(segment: PlannedAudioSegment): EditedMediaItem {
    val clip = segment.clip
    val sourceUri = toAndroidUri(segment.mediaSource)
    val mediaItem =
      MediaItem.Builder()
        .setUri(sourceUri)
        .setClippingConfiguration(
          MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(segment.sourceInMs)
            .setEndPositionMs(segment.sourceOutMs)
            .build(),
        )
        .build()

    val clipBaseVolume = (clip.audioConfig?.volume ?: 1f).coerceIn(0f, 2f)
    val pan = (clip.audioConfig?.pan ?: 0f).coerceIn(-1f, 1f)
    val fadeInMs = (clip.audioConfig?.fadeInMs ?: 0L).coerceIn(0L, clip.durationMs)
    val fadeOutMs = (clip.audioConfig?.fadeOutMs ?: 0L).coerceIn(0L, clip.durationMs)
    val sourceSpanMs = (segment.sourceOutMs - segment.sourceInMs).coerceAtLeast(1L)
    val audioProcessors =
      buildAudioProcessors(
        clip = clip,
        baseVolume = clipBaseVolume,
        trackVolume = segment.trackVolume,
        fadeInMs = fadeInMs,
        fadeOutMs = fadeOutMs,
        pan = pan,
        duckingWindows = segment.duckingWindows,
        effectiveSpeed = segment.effectiveSpeed,
        preserveAudioPitch = segment.preserveAudioPitch,
        sourceSpanMs = sourceSpanMs,
        speedCurve = segment.speedCurve,
      )

    val builder =
      EditedMediaItem.Builder(mediaItem)
        .setRemoveVideo(true)
        .setEffects(Effects(audioProcessors, emptyList()))

    if (segment.speedCurve.size >= 2) {
      builder.setSpeed(
        VariableCurveSpeedProvider(
          sourceSpanMs = sourceSpanMs,
          baseSpeed = segment.effectiveSpeed,
          speedCurve = segment.speedCurve,
        ),
      )
    } else if (abs(segment.effectiveSpeed - 1.0f) > 0.005f) {
      builder.setSpeed(ConstantSpeedProvider(segment.effectiveSpeed))
    }

    return builder.build()
  }

  private fun buildCompositionWideEffects(
    renderTarget: MediaRenderTarget,
    subtitleOverlays: List<PlannedSubtitleOverlay>,
    overlaySegments: List<PlannedOverlaySegment> = emptyList(),
    customLutPresets: List<LutPreset> = emptyList(),
  ): Effects {
    val (targetWidth, targetHeight) =
      when (renderTarget) {
        is MediaRenderTarget.Preview -> {
          val h = KeyframeMedia3Effects.alignEvenDimension(renderTarget.profile.targetHeight, minSize = 240)
          val w = KeyframeMedia3Effects.alignEvenDimension((h * 16f / 9f).roundToInt(), minSize = 240)
          w to h
        }
        is MediaRenderTarget.Export ->
          KeyframeMedia3Effects.sanitizeRenderDimensions(
            width = renderTarget.config.width,
            height = renderTarget.config.height,
          )
      }

    val presentation =
      when (renderTarget) {
        is MediaRenderTarget.Preview ->
          Presentation.createForHeight(targetHeight)
        is MediaRenderTarget.Export ->
          Presentation.createForWidthAndHeight(
            targetWidth,
            targetHeight,
            Presentation.LAYOUT_SCALE_TO_FIT,
          )
      }

    val effects = mutableListOf<Effect>(presentation)
    val bitmapOverlays = mutableListOf<androidx.media3.effect.TextureOverlay>()
    if (overlaySegments.isNotEmpty()) {
      bitmapOverlays +=
        TimelineGraphicOverlayBitmapOverlay(
          overlays = overlaySegments,
          frameWidth = targetWidth,
          frameHeight = targetHeight,
          customLutPresets = customLutPresets,
        )
    }
    if (subtitleOverlays.isNotEmpty()) {
      bitmapOverlays +=
        TimelineSubtitleBitmapOverlay(
          subtitles = subtitleOverlays,
          frameWidth = targetWidth,
          frameHeight = targetHeight,
        )
    }
    if (bitmapOverlays.isNotEmpty()) {
      effects.add(OverlayEffect(bitmapOverlays))
    }

    return Effects(emptyList(), effects)
  }

  private fun buildAudioProcessors(
    clip: TimelineClip,
    baseVolume: Float,
    trackVolume: Float,
    fadeInMs: Long,
    fadeOutMs: Long,
    pan: Float,
    duckingWindows: List<DuckingWindow>,
    effectiveSpeed: Float,
    preserveAudioPitch: Boolean,
    sourceSpanMs: Long,
    speedCurve: List<SpeedCurvePoint>,
    fadeCurve: AudioFadeCurve = AudioFadeCurve.SMOOTH_S_CURVE,
  ): List<AudioProcessor> {
    val processors = mutableListOf<AudioProcessor>()

    if (!preserveAudioPitch && abs(effectiveSpeed - 1.0f) > 0.005f) {
      processors +=
        SonicAudioProcessor().apply {
          setSpeed(1.0f)
          setPitch(effectiveSpeed.coerceIn(TimelineRenderPlanner.MIN_SPEED, TimelineRenderPlanner.MAX_SPEED))
        }
    }

    val volumeKeyframes = clip.keyframes()
    val hasVolumeKeyframes = volumeKeyframes.any { it.volume != null }
    val combinedVolume = (baseVolume * trackVolume).coerceIn(0f, 2f)
    val needsEnvelope =
      combinedVolume !in 0.99f..1.01f ||
        abs(pan) > 0.005f ||
        fadeInMs > 0L ||
        fadeOutMs > 0L ||
        duckingWindows.isNotEmpty() ||
        hasVolumeKeyframes
    if (needsEnvelope) {
      processors +=
        EnvelopeAudioProcessor(
          baseVolume = baseVolume,
          fadeInMs = fadeInMs,
          fadeOutMs = fadeOutMs,
          clipStartOnTimelineMs = clip.timelineStartMs,
          clipDurationMs = clip.durationMs,
          duckingWindows = duckingWindows,
          volumeKeyframes = volumeKeyframes,
          trackVolume = trackVolume,
          clipSpeed = effectiveSpeed,
          pan = pan,
          fadeCurve = fadeCurve,
          sourceSpanMs = sourceSpanMs,
          speedCurve = speedCurve,
        )
    }

    return processors
  }

  private fun toAndroidUri(source: PlannedMediaSource): Uri =
    when {
      source.sourceFile != null -> Uri.fromFile(source.sourceFile)
      !source.externalUri.isNullOrBlank() -> Uri.parse(source.externalUri)
      else -> Uri.EMPTY
    }

  internal object CompositorTransitionEvaluator {
    private val hiddenSettings = StaticOverlaySettings.Builder().setAlphaScale(0f).build()
    private val opaqueSettings = StaticOverlaySettings.Builder().setAlphaScale(1f).build()

    private fun smoothstep(t: Float): Float {
      val x = t.coerceIn(0f, 1f)
      return x * x * (3f - 2f * x)
    }

    fun resolveOutputSize(
      renderTarget: MediaRenderTarget,
      inputSizes: List<Media3Size>,
    ): Media3Size =
      when (renderTarget) {
        is MediaRenderTarget.Export -> {
          val (w, h) =
            KeyframeMedia3Effects.sanitizeRenderDimensions(
              width = renderTarget.config.width,
              height = renderTarget.config.height,
            )
          Media3Size(w, h)
        }
        is MediaRenderTarget.Preview -> {
          val first = inputSizes.firstOrNull()
          if (first != null && first.width > 0 && first.height > 0) {
            val (w, h) = KeyframeMedia3Effects.sanitizeRenderDimensions(first.width, first.height)
            Media3Size(w, h)
          } else {
            val h = KeyframeMedia3Effects.alignEvenDimension(renderTarget.profile.targetHeight, minSize = 240)
            val w = KeyframeMedia3Effects.alignEvenDimension((h * 16f / 9f).roundToInt(), minSize = 240)
            Media3Size(w, h)
          }
        }
      }

    fun evaluateLane0OverlaySettings(
      presentationTimeUs: Long,
      lane0Segments: List<PlannedVideoSegment>,
      overlaps: List<PlannedTransitionOverlap>,
    ): StaticOverlaySettings {
      val tMs = presentationTimeUs.coerceAtLeast(0L) / 1_000L
      val activeOverlap =
        overlaps.firstOrNull { tMs in it.timelineStartMs until it.timelineEndMs }
      if (activeOverlap != null) {
        val dur = activeOverlap.durationMs.coerceAtLeast(1L).toFloat()
        val p = smoothstep((tMs - activeOverlap.timelineStartMs).toFloat() / dur)
        val type = activeOverlap.transition.type
        if (activeOverlap.outgoingLane == 0 && activeOverlap.incomingLane == 1) {
          return when (type) {
            TransitionType.CROSS_DISSOLVE ->
              StaticOverlaySettings.Builder().setAlphaScale((1f - p).coerceIn(0f, 1f)).build()
            TransitionType.FADE_BLACK,
            TransitionType.FADE_WHITE ->
              if (p < 0.5f) opaqueSettings else hiddenSettings
            TransitionType.SLIDE_LEFT ->
              StaticOverlaySettings.Builder().setBackgroundFrameAnchor(-2f * p, 0f).build()
            TransitionType.SLIDE_RIGHT ->
              StaticOverlaySettings.Builder().setBackgroundFrameAnchor(2f * p, 0f).build()
            TransitionType.SLIDE_UP ->
              StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, 2f * p).build()
            TransitionType.SLIDE_DOWN ->
              StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, -2f * p).build()
            TransitionType.ZOOM_IN -> {
              val s = 1f + 0.35f * p
              StaticOverlaySettings.Builder()
                .setScale(s, s)
                .setAlphaScale((1f - p).coerceIn(0f, 1f))
                .build()
            }
            TransitionType.ZOOM_OUT -> {
              val s = (1f - 0.32f * p).coerceAtLeast(0.5f)
              StaticOverlaySettings.Builder()
                .setScale(s, s)
                .setAlphaScale((1f - p).coerceIn(0f, 1f))
                .build()
            }
            TransitionType.WIPE_LEFT ->
              StaticOverlaySettings.Builder()
                .setBackgroundFrameAnchor(-2f * p, 0f)
                .setAlphaScale((1f - 0.35f * p).coerceIn(0f, 1f))
                .build()
            TransitionType.WIPE_RIGHT ->
              StaticOverlaySettings.Builder()
                .setBackgroundFrameAnchor(2f * p, 0f)
                .setAlphaScale((1f - 0.35f * p).coerceIn(0f, 1f))
                .build()
          }
        }
        if (activeOverlap.outgoingLane == 1 && activeOverlap.incomingLane == 0) {
          return when (type) {
            TransitionType.CROSS_DISSOLVE ->
              StaticOverlaySettings.Builder().setAlphaScale(p.coerceIn(0f, 1f)).build()
            TransitionType.FADE_BLACK,
            TransitionType.FADE_WHITE ->
              if (p < 0.5f) hiddenSettings else opaqueSettings
            TransitionType.SLIDE_LEFT ->
              StaticOverlaySettings.Builder().setBackgroundFrameAnchor(2f * (1f - p), 0f).build()
            TransitionType.SLIDE_RIGHT ->
              StaticOverlaySettings.Builder().setBackgroundFrameAnchor(-2f * (1f - p), 0f).build()
            TransitionType.SLIDE_UP ->
              StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, -2f * (1f - p)).build()
            TransitionType.SLIDE_DOWN ->
              StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, 2f * (1f - p)).build()
            TransitionType.ZOOM_IN -> {
              val s = 0.72f + 0.28f * p
              StaticOverlaySettings.Builder()
                .setScale(s, s)
                .setAlphaScale(p.coerceIn(0f, 1f))
                .build()
            }
            TransitionType.ZOOM_OUT -> {
              val s = 1.35f - 0.35f * p
              StaticOverlaySettings.Builder()
                .setScale(s, s)
                .setAlphaScale(p.coerceIn(0f, 1f))
                .build()
            }
            TransitionType.WIPE_LEFT ->
              StaticOverlaySettings.Builder()
                .setBackgroundFrameAnchor(2f * (1f - p), 0f)
                .setAlphaScale((0.65f + 0.35f * p).coerceIn(0f, 1f))
                .build()
            TransitionType.WIPE_RIGHT ->
              StaticOverlaySettings.Builder()
                .setBackgroundFrameAnchor(-2f * (1f - p), 0f)
                .setAlphaScale((0.65f + 0.35f * p).coerceIn(0f, 1f))
                .build()
          }
        }
      }

      val isLane0Active =
        lane0Segments.any { tMs in it.targetTimelineStartMs until it.targetTimelineEndMs }
      return if (isLane0Active) opaqueSettings else hiddenSettings
    }
  }
}

