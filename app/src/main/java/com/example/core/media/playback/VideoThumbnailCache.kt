package com.example.core.media.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.media.model.EngineTelemetryTracker
import com.example.core.model.MediaAsset
import com.example.core.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

sealed interface ThumbnailLoadResult {
  data class Ready(val bitmap: Bitmap) : ThumbnailLoadResult
  data class Skipped(val reason: String) : ThumbnailLoadResult
}

/**
 * Memory-bounded thumbnail decoder & [LruCache] running on [Dispatchers.IO].
 * Respects active [DeviceProfile] RAM limits and guards against HDR / OOM crashes.
 */
class VideoThumbnailCache(
  initialProfile: DeviceProfile = DeviceProfile(),
  private val context: Context? = null,
) {

  private var activeProfile: DeviceProfile = initialProfile
  private var decodeSemaphore = Semaphore(permitsForProfile(initialProfile))

  private var activeBudgetKb: Int = computeCacheMaxKb(initialProfile)

  private val cache =
    object : LruCache<String, Bitmap>(activeBudgetKb) {
      override fun sizeOf(key: String, value: Bitmap): Int =
        (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

  fun currentBudgetKb(): Int = activeBudgetKb

  fun updateBudgetKb(
    targetKb: Int,
    profile: DeviceProfile = activeProfile,
  ) {
    activeProfile = profile
    decodeSemaphore = Semaphore(permitsForProfile(profile))
    val safeTargetKb = targetKb.coerceIn(1024, 960 * 1024)
    activeBudgetKb = safeTargetKb
    if (!profile.allowFrameSampling) {
      cache.evictAll()
    } else {
      runCatching { cache.resize(safeTargetKb) }.onFailure { cache.trimToSize(safeTargetKb) }
    }
    EngineTelemetryTracker.updateBitmapCacheStats(
      usedBytes = cache.size().toLong() * 1024L,
      budgetBytes = safeTargetKb.toLong() * 1024L,
    )
  }

  fun trimToProfile(profile: DeviceProfile) {
    activeProfile = profile
    decodeSemaphore = Semaphore(permitsForProfile(profile))
    val targetKb = computeCacheMaxKb(profile)
    activeBudgetKb = targetKb
    if (!profile.allowFrameSampling) {
      cache.evictAll()
    } else {
      runCatching { cache.resize(targetKb) }.onFailure { cache.trimToSize(targetKb) }
    }
    EngineTelemetryTracker.updateBitmapCacheStats(
      usedBytes = cache.size().toLong() * 1024L,
      budgetBytes = targetKb.toLong() * 1024L,
    )
  }

  fun getCached(key: String): Bitmap? = cache.get(key)

  suspend fun loadThumbnail(
    asset: MediaAsset,
    projectRootDir: File,
    sourceTimeMs: Long,
    profile: DeviceProfile = activeProfile,
  ): ThumbnailLoadResult =
    withContext(Dispatchers.IO) {
      if (!profile.allowFrameSampling) {
        return@withContext ThumbnailLoadResult.Skipped(
          "Miniaturas pausadas para proteger RAM (${profile.availableRamMb} MB libres)",
        )
      }

      if (
        asset.fingerprint.isHdr &&
        profile.tier == DeviceMemoryTier.CONSERVATIVE &&
        asset.proxyRelativePath.isNullOrBlank()
      ) {
        return@withContext ThumbnailLoadResult.Skipped(
          "Miniatura HDR omitida en modo conservador (genera proxy)",
        )
      }

      val (targetW, targetH) =
        computeThumbnailDimensions(
          profile = profile,
          sourceWidth = asset.fingerprint.width,
          sourceHeight = asset.fingerprint.height,
          rotationDegrees = asset.fingerprint.rotationDegrees,
        )
      val quantizedMs = (sourceTimeMs / 250L) * 250L
      val key = "${asset.assetId}_${quantizedMs}_${targetW}x${targetH}_${asset.fingerprint.rotationDegrees}"

      cache.get(key)?.let { cached ->
        if (!cached.isRecycled) {
          return@withContext ThumbnailLoadResult.Ready(cached)
        }
        cache.remove(key)
      }

      currentCoroutineContext().ensureActive()

      val source = resolveThumbSource(asset, projectRootDir)
        ?: return@withContext ThumbnailLoadResult.Skipped("Archivo multimedia no disponible")

      decodeSemaphore.withPermit {
        currentCoroutineContext().ensureActive()
        cache.get(key)?.let { cached ->
          if (!cached.isRecycled) {
            return@withPermit ThumbnailLoadResult.Ready(cached)
          }
        }
        val decoded =
          if (asset.type == MediaType.IMAGE) {
            decodeImageBitmapSafe(
              source = source,
              targetW = targetW,
              targetH = targetH,
            )
          } else {
            decodeScaledBitmapSafe(
              source = source,
              timeUs = sourceTimeMs.coerceAtLeast(0L) * 1_000L,
              targetW = targetW,
              targetH = targetH,
            )
          }
        currentCoroutineContext().ensureActive()
        decoded?.let { bmp ->
          cache.put(key, bmp)
          EngineTelemetryTracker.updateBitmapCacheStats(
            usedBytes = cache.size().toLong() * 1024L,
            budgetBytes = activeBudgetKb.toLong() * 1024L,
          )
          ThumbnailLoadResult.Ready(bmp)
        } ?: ThumbnailLoadResult.Skipped(
          if (asset.fingerprint.isHdr || asset.fingerprint.isHighResolution) {
            "Miniatura omitida por protección HDR/alta resolución"
          } else {
            "No se pudo decodificar el fotograma"
          },
        )
      }
    }

  private sealed interface ThumbSource {
    data class LocalFile(val file: File) : ThumbSource
    data class ContentUri(val uri: Uri) : ThumbSource
  }

  private fun resolveThumbSource(asset: MediaAsset, projectRootDir: File): ThumbSource? {
    val proxy =
      asset.proxyRelativePath
        ?.let { File(projectRootDir, it) }
        ?.takeIf { it.exists() && it.length() > 0L }
    if (proxy != null) return ThumbSource.LocalFile(proxy)

    val local = File(projectRootDir, asset.relativePath).takeIf { it.exists() && it.length() > 0L }
    if (local != null) return ThumbSource.LocalFile(local)

    val extUri = asset.externalSourceUri?.takeIf { it.isNotBlank() }
    if (extUri != null && context != null) {
      return runCatching { ThumbSource.ContentUri(Uri.parse(extUri)) }.getOrNull()
    }
    return null
  }

  private fun decodeScaledBitmapSafe(
    source: ThumbSource,
    timeUs: Long,
    targetW: Int,
    targetH: Int,
  ): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
      when (source) {
        is ThumbSource.LocalFile -> retriever.setDataSource(source.file.absolutePath)
        is ThumbSource.ContentUri -> {
          val ctx = context ?: return null
          retriever.setDataSource(ctx, source.uri)
        }
      }
      val rawOrScaled =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
          runCatching {
            retriever.getScaledFrameAtTime(
              timeUs,
              MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
              targetW,
              targetH,
            )
          }.getOrNull()
        } else {
          null
        } ?: runCatching {
          retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }.getOrNull() ?: return null

      if (rawOrScaled.width <= targetW && rawOrScaled.height <= targetH) {
        rawOrScaled
      } else {
        val scaled = Bitmap.createScaledBitmap(rawOrScaled, targetW, targetH, true)
        if (scaled !== rawOrScaled) rawOrScaled.recycle()
        scaled
      }
    } catch (_: OutOfMemoryError) {
      cache.trimToSize((cache.maxSize() / 2).coerceAtLeast(512))
      null
    } catch (_: Throwable) {
      null
    } finally {
      runCatching { retriever.release() }
    }
  }

  private fun decodeImageBitmapSafe(
    source: ThumbSource,
    targetW: Int,
    targetH: Int,
  ): Bitmap? =
    try {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      when (source) {
        is ThumbSource.LocalFile -> BitmapFactory.decodeFile(source.file.absolutePath, bounds)
        is ThumbSource.ContentUri -> {
          val ctx = context ?: return null
          ctx.contentResolver.openInputStream(source.uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
          }
        }
      }
      var sample = 1
      if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        while ((bounds.outWidth / sample) > targetW * 2 && (bounds.outHeight / sample) > targetH * 2) {
          sample *= 2
        }
      }
      val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
      val bmp =
        when (source) {
          is ThumbSource.LocalFile -> BitmapFactory.decodeFile(source.file.absolutePath, decodeOpts)
          is ThumbSource.ContentUri -> {
            val ctx = context ?: return null
            ctx.contentResolver.openInputStream(source.uri)?.use { stream ->
              BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
          }
        } ?: return null
      if (bmp.width <= targetW && bmp.height <= targetH) {
        bmp
      } else {
        val scaled = Bitmap.createScaledBitmap(bmp, targetW.coerceAtLeast(1), targetH.coerceAtLeast(1), true)
        if (scaled !== bmp) bmp.recycle()
        scaled
      }
    } catch (_: OutOfMemoryError) {
      cache.trimToSize((cache.maxSize() / 2).coerceAtLeast(512))
      null
    } catch (_: Throwable) {
      null
    }

  fun clear() {
    cache.evictAll()
    EngineTelemetryTracker.updateBitmapCacheStats(
      usedBytes = 0L,
      budgetBytes = activeBudgetKb.toLong() * 1024L,
    )
  }

  companion object {
    fun permitsForProfile(profile: DeviceProfile): Int =
      when (profile.tier) {
        DeviceMemoryTier.CONSERVATIVE -> 1
        DeviceMemoryTier.BALANCED -> 2
        DeviceMemoryTier.PERFORMANCE -> 4
      }

    fun maxThumbnailsPerClip(profile: DeviceProfile): Int {
      if (!profile.allowFrameSampling) return 0
      return when (profile.tier) {
        DeviceMemoryTier.CONSERVATIVE -> 1
        DeviceMemoryTier.BALANCED -> 3
        DeviceMemoryTier.PERFORMANCE -> 5
      }
    }

    fun computeCacheMaxKb(profile: DeviceProfile): Int =
      when (profile.tier) {
        DeviceMemoryTier.CONSERVATIVE -> 4 * 1024
        DeviceMemoryTier.BALANCED -> 16 * 1024
        DeviceMemoryTier.PERFORMANCE -> 16 * 1024
      }

    fun computeThumbnailDimensions(
      profile: DeviceProfile,
      sourceWidth: Int?,
      sourceHeight: Int?,
      rotationDegrees: Int,
    ): Pair<Int, Int> {
      val maxDim =
        when (profile.tier) {
          DeviceMemoryTier.CONSERVATIVE -> 96
          DeviceMemoryTier.BALANCED -> 128
          DeviceMemoryTier.PERFORMANCE -> 160
        }.coerceAtMost(profile.maxAnalysisWidthPx.coerceAtLeast(64))

      val normalizedRot = ((rotationDegrees % 360) + 360) % 360
      val orientedW = if (normalizedRot == 90 || normalizedRot == 270) sourceHeight else sourceWidth
      val orientedH = if (normalizedRot == 90 || normalizedRot == 270) sourceWidth else sourceHeight

      val w = (orientedW ?: 16).coerceAtLeast(1)
      val h = (orientedH ?: 9).coerceAtLeast(1)
      return if (w >= h) {
        val outH = ((maxDim.toFloat() * h) / w).roundToInt().coerceIn(36, maxDim)
        maxDim to outH
      } else {
        val outW = ((maxDim.toFloat() * w) / h).roundToInt().coerceIn(36, maxDim)
        outW to maxDim
      }
    }
  }
}
