package com.example.core.media.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Snapshot of real-time GPU shader, cache, buffer-pool, and MediaCodec performance metrics.
 */
data class EnginePerformanceTelemetry(
  val lastCompileDurationMs: Long = 0L,
  val avgCompileDurationMs: Long = 0L,
  val compileCount: Long = 0L,
  val previewTargetFps: Int = 30,
  val measuredPreviewFps: Float = 0f,
  val avgPreviewFrameTimeMs: Float = 0f,
  val lutCacheBytes: Long = 0L,
  val lutCacheBudgetBytes: Long = DEFAULT_LUT_CACHE_BUDGET_BYTES,
  val bitmapCacheBytes: Long = 0L,
  val bitmapCacheBudgetBytes: Long = DEFAULT_BITMAP_CACHE_BUDGET_BYTES,
  val cacheHitCount: Long = 0L,
  val cacheMissCount: Long = 0L,
  val bufferPoolReuseCount: Long = 0L,
  val hardwareFallbackCount: Int = 0,
  val lastHardwareFallbackReason: String? = null,
  val lastSelectedEncoderName: String? = null,
  val lastEncoderIsHardware: Boolean = true,
  val activeShaderPassCount: Int = 0,
  val peakCacheBytes: Long = 0L,
  val lastExportDurationMs: Long = 0L,
  val lastExportFrameCount: Long = 0L,
  val measuredExportFps: Float = 0f,
  val lastExportTargetFps: Int = 30,
) {
  val totalCacheBytes: Long
    get() = lutCacheBytes + bitmapCacheBytes

  val totalCacheBudgetBytes: Long
    get() = (lutCacheBudgetBytes + bitmapCacheBudgetBytes).coerceAtLeast(1L)

  val cacheHitRatePercent: Float
    get() {
      val total = cacheHitCount + cacheMissCount
      return if (total <= 0L) 100f else ((cacheHitCount * 100f) / total.toFloat()).coerceIn(0f, 100f)
    }

  val memoryUtilizationPercent: Float
    get() = ((totalCacheBytes * 100f) / totalCacheBudgetBytes.toFloat()).coerceIn(0f, 100f)

  companion object {
    const val DEFAULT_LUT_CACHE_BUDGET_BYTES: Long = 16L * 1024L * 1024L
    const val DEFAULT_BITMAP_CACHE_BUDGET_BYTES: Long = 60L * 1024L * 1024L
  }
}

/**
 * Lock-free / low-contention performance telemetry accumulator for compiler, preview loop,
 * GPU LUT cache, bitmap LRU caches, and MediaCodec hardware selection.
 */
object EngineTelemetryTracker {
  private val compileCount = AtomicLong(0L)
  private val totalCompileMs = AtomicLong(0L)
  private val cacheHits = AtomicLong(0L)
  private val cacheMisses = AtomicLong(0L)
  private val poolReuses = AtomicLong(0L)
  private val fallbackCount = AtomicInteger(0)

  private val _telemetry = MutableStateFlow(EnginePerformanceTelemetry())
  val telemetryFlow: StateFlow<EnginePerformanceTelemetry> = _telemetry.asStateFlow()

  fun recordCompileTime(durationMs: Long, shaderPassCount: Int = 0) {
    val safeMs = durationMs.coerceAtLeast(0L)
    val count = compileCount.incrementAndGet()
    val sum = totalCompileMs.addAndGet(safeMs)
    val avg = (sum / count.coerceAtLeast(1L)).coerceAtLeast(0L)
    _telemetry.update { current ->
      current.copy(
        lastCompileDurationMs = safeMs,
        avgCompileDurationMs = avg,
        compileCount = count,
        activeShaderPassCount = shaderPassCount.coerceAtLeast(0),
      )
    }
  }

  fun recordPreviewFrame(frameTimeMs: Float, targetFps: Int) {
    val safeFrameMs = frameTimeMs.coerceIn(0.5f, 1000f)
    val instantFps = (1000f / safeFrameMs).coerceIn(1f, 240f)
    _telemetry.update { current ->
      val prevAvgMs = if (current.avgPreviewFrameTimeMs <= 0f) safeFrameMs else current.avgPreviewFrameTimeMs
      val smoothedMs = prevAvgMs * 0.8f + safeFrameMs * 0.2f
      val smoothedFps = (1000f / smoothedMs.coerceAtLeast(0.5f)).coerceIn(1f, targetFps.toFloat().coerceAtLeast(30f))
      val displayFps = if (current.measuredPreviewFps <= 0f) instantFps else smoothedFps
      current.copy(
        previewTargetFps = targetFps.coerceIn(15, 120),
        measuredPreviewFps = displayFps,
        avgPreviewFrameTimeMs = smoothedMs,
      )
    }
  }

  fun recordExportMetrics(
    renderWallMs: Long,
    renderedMediaDurationMs: Long,
    targetFps: Int,
  ) {
    val safeWallMs = renderWallMs.coerceAtLeast(1L)
    val safeTargetFps = targetFps.coerceIn(24, 120)
    val safeMediaMs = renderedMediaDurationMs.coerceAtLeast(1L)
    val estFrames =
      kotlin.math.round((safeMediaMs.toDouble() * safeTargetFps.toDouble()) / 1000.0)
        .toLong()
        .coerceAtLeast(1L)
    val measuredFps = (estFrames.toFloat() / (safeWallMs.toFloat() / 1000f)).coerceIn(0.5f, 1000f)
    _telemetry.update { current ->
      current.copy(
        lastExportDurationMs = safeWallMs,
        lastExportFrameCount = estFrames,
        measuredExportFps = measuredFps,
        lastExportTargetFps = safeTargetFps,
      )
    }
  }

  fun recordCacheAccess(hit: Boolean) {
    val hits = if (hit) cacheHits.incrementAndGet() else cacheHits.get()
    val misses = if (hit) cacheMisses.get() else cacheMisses.incrementAndGet()
    _telemetry.update { current ->
      current.copy(
        cacheHitCount = hits,
        cacheMissCount = misses,
      )
    }
  }

  fun recordPoolReuse(increment: Long = 1L) {
    val total = poolReuses.addAndGet(increment.coerceAtLeast(0L))
    _telemetry.update { current ->
      current.copy(bufferPoolReuseCount = total)
    }
  }

  fun updateLutCacheStats(usedBytes: Long, budgetBytes: Long) {
    val safeUsed = usedBytes.coerceAtLeast(0L)
    _telemetry.update { current ->
      val nextTotal = safeUsed + current.bitmapCacheBytes
      current.copy(
        lutCacheBytes = safeUsed,
        lutCacheBudgetBytes = budgetBytes.coerceAtLeast(1L),
        peakCacheBytes = maxOf(current.peakCacheBytes, nextTotal),
      )
    }
  }

  fun updateBitmapCacheStats(usedBytes: Long, budgetBytes: Long) {
    val safeUsed = usedBytes.coerceAtLeast(0L)
    _telemetry.update { current ->
      val nextTotal = current.lutCacheBytes + safeUsed
      current.copy(
        bitmapCacheBytes = safeUsed,
        bitmapCacheBudgetBytes = budgetBytes.coerceAtLeast(1L),
        peakCacheBytes = maxOf(current.peakCacheBytes, nextTotal),
      )
    }
  }

  fun recordEncoderSelection(encoderName: String?, isHardware: Boolean) {
    _telemetry.update { current ->
      current.copy(
        lastSelectedEncoderName = encoderName,
        lastEncoderIsHardware = isHardware,
      )
    }
  }

  fun recordHardwareFallback(reason: String) {
    val count = fallbackCount.incrementAndGet()
    _telemetry.update { current ->
      current.copy(
        hardwareFallbackCount = count,
        lastHardwareFallbackReason = reason,
      )
    }
  }

  fun snapshot(): EnginePerformanceTelemetry = _telemetry.value

  fun reset() {
    compileCount.set(0L)
    totalCompileMs.set(0L)
    cacheHits.set(0L)
    cacheMisses.set(0L)
    poolReuses.set(0L)
    fallbackCount.set(0)
    _telemetry.value = EnginePerformanceTelemetry()
  }
}
