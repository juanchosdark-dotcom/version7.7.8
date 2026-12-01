package com.example.core.ai.local

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import com.example.core.ai.api.AiPilotActionType
import com.example.core.ai.api.AiPilotDecisionVerdict
import com.example.core.ai.api.ClipLumaMetrics
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.ai.api.EditFixCategory
import com.example.core.ai.api.EditFixPayload
import com.example.core.ai.api.LocalAiOperationEntry
import com.example.core.ai.api.LocalAiOperationsContext
import com.example.core.ai.api.LocalAiOperationsStatus
import com.example.core.ai.api.LocalAiOperationsSummary
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.LocalEditAnalysisReport
import com.example.core.ai.api.LocalEditAssistEngine
import com.example.core.ai.api.LocalEditSuggestion
import com.example.core.ai.api.ProjectEditMetrics
import com.example.core.ai.api.ResourceGuard
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.ClipKeyframe
import com.example.core.model.ClipKind
import com.example.core.model.MediaAsset
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Local personal editing assistant that inspects the active clip and project metrics
 * strictly within the memory/thermal budget defined by [DeviceProfile].
 */
class LocalEditAssistant(
  private val resourceGuard: ResourceGuard,
  private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : LocalEditAssistEngine {

  override suspend fun analyzeForEdits(
    timeline: TimelineState,
    selectedClip: TimelineClip?,
    asset: MediaAsset?,
    projectRootDir: File,
    settings: LocalAiSettings,
    operationsContext: LocalAiOperationsContext,
  ): Result<LocalEditAnalysisReport> =
    withContext(workDispatcher) {
      runCatching {
        val snapshot = resourceGuard.refreshNow(settings)
        val profile = resourceGuard.resolveDeviceProfile(settings)
        if (!snapshot.canRunInference) {
          error(snapshot.blockReason ?: "Análisis local bloqueado por DeviceProfile")
        }

        val targetClip =
          selectedClip
            ?: timeline.clips.firstOrNull { it.kind == ClipKind.VIDEO && it.isEnabled }
            ?: timeline.clips.firstOrNull()
            ?: error("Agrega al menos un clip en la línea de tiempo para analizar")

        val projectMetrics =
          collectProjectMetrics(
            timeline = timeline,
            targetClip = targetClip,
            targetAsset = asset,
          )
        val proxyFile =
          asset?.proxyRelativePath
            ?.let { File(projectRootDir, it) }
            ?.takeIf { it.exists() && it.length() > 0L }
        val originalFile =
          asset?.let { File(projectRootDir, it.relativePath) }
            ?.takeIf { it.exists() && it.length() > 0L }

        val preferProxyForAnalysis =
          asset != null &&
            proxyFile != null &&
            (asset.fingerprint.isHdr || asset.fingerprint.isHighResolution || profile.tier != DeviceMemoryTier.PERFORMANCE)
        val mediaFile = if (preferProxyForAnalysis) proxyFile else (originalFile ?: proxyFile)

        val blockedByConservativeHdr =
          asset?.fingerprint?.isHdr == true &&
            profile.tier == DeviceMemoryTier.CONSERVATIVE &&
            proxyFile == null

        val clipMetrics =
          if (profile.allowFrameSampling && !blockedByConservativeHdr && targetClip.kind == ClipKind.VIDEO && mediaFile != null) {
            sampleClipLumaMetrics(
              file = mediaFile,
              clip = targetClip,
              maxFrames = profile.maxSampledFrames,
              maxWidthPx = profile.maxAnalysisWidthPx,
            )
          } else {
            null
          }

        val memoryNote =
          when {
            clipMetrics != null && preferProxyForAnalysis ->
              "Muestreo real vía proxy ligero (${clipMetrics.sampledFrames} frames a ${profile.maxAnalysisWidthPx}px) bajo perfil ${profile.tier.label}."
            clipMetrics != null ->
              "Muestreo real (${clipMetrics.sampledFrames} frames a ${profile.maxAnalysisWidthPx}px) bajo perfil ${profile.tier.label}."
            blockedByConservativeHdr ->
              "Muestreo HDR omitido en perfil conservador para proteger el decodificador; sugerencias basadas en métricas del proyecto."
            !profile.allowFrameSampling ->
              "Muestreo de frames omitido para proteger RAM (${profile.availableRamMb} MB libres); análisis basado en métricas de línea de tiempo."
            else ->
              "Análisis ligero de métricas del proyecto y estructura temporal (${profile.tier.label})."
          }

        val suggestions =
          generateSuggestions(
            timeline = timeline,
            targetClip = targetClip,
            projectMetrics = projectMetrics,
            clipMetrics = clipMetrics,
            deviceProfile = profile,
          )
        val operationsSummary =
          buildOperationsSummary(
            timeline = timeline,
            targetClip = targetClip,
            operationsContext = operationsContext,
            projectMetrics = projectMetrics,
            suggestions = suggestions,
          )

        LocalEditAnalysisReport(
          deviceProfile = profile,
          clipMetrics = clipMetrics,
          projectMetrics = projectMetrics,
          suggestions = suggestions,
          memoryGuardNote = memoryNote,
          operationsSummary = operationsSummary,
        )
      }
    }

  internal fun sampleClipLumaMetrics(
    file: File,
    clip: TimelineClip,
    maxFrames: Int,
    maxWidthPx: Int,
  ): ClipLumaMetrics? {
    if (maxFrames <= 0) return null
    val retriever = MediaMetadataRetriever()
    return try {
      retriever.setDataSource(file.absolutePath)
      val sourceSpanMs = (clip.sourceOutMs - clip.sourceInMs).coerceAtLeast(clip.durationMs).coerceAtLeast(300L)
      val stepMs = (sourceSpanMs / (maxFrames + 1).toLong()).coerceAtLeast(100L)

      var totalLuma = 0f
      var totalSpread = 0f
      var darkFrames = 0
      var clippedFrames = 0
      var sampledCount = 0

      for (idx in 1..maxFrames) {
        val sampleUs = (clip.sourceInMs + stepMs * idx) * 1_000L
        val bitmap = extractScaledFrame(retriever, sampleUs, maxWidthPx) ?: continue
        try {
          val stats = computeBitmapLumaStats(bitmap)
          totalLuma += stats.avgLuma
          totalSpread += stats.spread
          if (stats.avgLuma < 0.34f) darkFrames++
          if (stats.brightPixelRatio > 0.22f) clippedFrames++
          sampledCount++
        } finally {
          bitmap.recycle()
        }
      }

      if (sampledCount == 0) {
        null
      } else {
        ClipLumaMetrics(
          sampledFrames = sampledCount,
          averageLuma = totalLuma / sampledCount.toFloat(),
          contrastSpread = totalSpread / sampledCount.toFloat(),
          darkFrameRatio = darkFrames.toFloat() / sampledCount.toFloat(),
          highlightsClippedRatio = clippedFrames.toFloat() / sampledCount.toFloat(),
        )
      }
    } catch (_: Throwable) {
      null
    } finally {
      runCatching { retriever.release() }
    }
  }

  private fun extractScaledFrame(
    retriever: MediaMetadataRetriever,
    timeUs: Long,
    maxWidthPx: Int,
  ): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
      val targetHeight = ((maxWidthPx * 9f) / 16f).roundToInt().coerceAtLeast(90)
      val scaled =
        runCatching {
          retriever.getScaledFrameAtTime(
            timeUs,
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            maxWidthPx,
            targetHeight,
          )
        }.getOrNull()
      if (scaled != null) return scaled
    }
    val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
    if (raw.width <= maxWidthPx) return raw
    val targetH = ((raw.height.toFloat() / raw.width.toFloat()) * maxWidthPx).roundToInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(raw, maxWidthPx, targetH, true).also {
      if (it !== raw) raw.recycle()
    }
  }

  private data class FrameLumaStats(
    val avgLuma: Float,
    val spread: Float,
    val brightPixelRatio: Float,
  )

  private fun computeBitmapLumaStats(bitmap: Bitmap): FrameLumaStats {
    val width = bitmap.width
    val height = bitmap.height
    val stride = maxOf(1, (width * height) / 1_600)
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

    var count = 0
    var sum = 0.0
    var sumSq = 0.0
    var brightPixels = 0

    var idx = 0
    while (idx < pixels.size) {
      val color = pixels[idx]
      val r = (color shr 16) and 0xFF
      val g = (color shr 8) and 0xFF
      val b = color and 0xFF
      val luma = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0
      sum += luma
      sumSq += luma * luma
      if (luma > 0.92) brightPixels++
      count++
      idx += stride
    }

    if (count == 0) return FrameLumaStats(0.5f, 0.2f, 0f)
    val mean = sum / count
    val variance = (sumSq / count - mean * mean).coerceAtLeast(0.0)
    val stdDev = kotlin.math.sqrt(variance).toFloat()
    return FrameLumaStats(
      avgLuma = mean.toFloat(),
      spread = stdDev,
      brightPixelRatio = brightPixels.toFloat() / count.toFloat(),
    )
  }

  companion object {
    fun collectProjectMetrics(
      timeline: TimelineState,
      targetClip: TimelineClip,
      assets: List<MediaAsset> = emptyList(),
      targetAsset: MediaAsset? = null,
    ): ProjectEditMetrics {
      val hasAdj =
        timeline.clips.any {
          it.isEnabled &&
            it.kind == ClipKind.ADJUSTMENT &&
            it.timelineStartMs < targetClip.timelineEndMs &&
            it.timelineEndMs > targetClip.timelineStartMs
        }
      val resolvedAsset =
        targetAsset ?: targetClip.assetId?.let { id -> assets.find { it.assetId == id } }
      val hasAudio =
        when (targetClip.kind) {
          ClipKind.AUDIO -> true
          ClipKind.VIDEO -> resolvedAsset?.fingerprint?.hasAudio ?: true
          else -> false
        }
      val hasFades =
        when (targetClip.kind) {
          ClipKind.VIDEO ->
            (targetClip.videoConfig?.fadeInMs ?: 0L) > 0L ||
              (targetClip.videoConfig?.fadeOutMs ?: 0L) > 0L
          ClipKind.AUDIO ->
            (targetClip.audioConfig?.fadeInMs ?: 0L) > 0L ||
              (targetClip.audioConfig?.fadeOutMs ?: 0L) > 0L
          else -> false
        }
      val overlayTrackIds = timeline.tracks.filter { it.isOverlay }.mapTo(mutableSetOf()) { it.trackId }
      val overlayClips =
        timeline.clips.filter { clip ->
          clip.isEnabled &&
            (clip.trackId in overlayTrackIds ||
              (clip.videoConfig?.overlayKind ?: com.example.core.model.OverlayContentKind.NONE) != com.example.core.model.OverlayContentKind.NONE)
        }
      val pipCount =
        overlayClips.count {
          it.videoConfig?.overlayKind == com.example.core.model.OverlayContentKind.VIDEO_PIP
        }
      val subtitleCount = timeline.clips.count { it.isEnabled && it.kind == ClipKind.SUBTITLE }
      val speedRampCount = timeline.clips.count { it.isEnabled && it.hasVariableSpeed }
      val canonicalCoreTrackIds = com.example.core.timeline.TimelineEngine.CANONICAL_CORE_TRACK_IDS
      val addedTrackCount = timeline.tracks.count { it.trackId !in canonicalCoreTrackIds }

      val fxTags = collectActiveEffectTags(timeline)
      val fxSummary = if (fxTags.isEmpty()) "Sin FX activos" else fxTags.joinToString(" · ")

      return ProjectEditMetrics(
        totalClips = timeline.clips.size,
        videoClipCount = timeline.clips.count { it.kind == ClipKind.VIDEO },
        timelineDurationMs = timeline.totalDurationMs,
        markerCount = timeline.markers.size,
        hasAdjustmentLayer = hasAdj,
        selectedClipLabel = targetClip.label,
        selectedClipDurationMs = targetClip.durationMs,
        selectedClipKeyframeCount = targetClip.videoConfig?.keyframes?.size ?: 0,
        selectedClipHasFades = hasFades,
        selectedClipHasAudio = hasAudio,
        trackCount = timeline.tracks.size,
        addedTrackCount = addedTrackCount,
        activeOverlayCount = overlayClips.size,
        pipClipCount = pipCount,
        subtitleCount = subtitleCount,
        speedRampCount = speedRampCount,
        hasAudioDucking = timeline.duckingConfig.enabled,
        activeEffectsSummary = fxSummary,
      )
    }

    fun collectActiveEffectTags(timeline: TimelineState): List<String> {
      val fxTags = linkedSetOf<String>()
      timeline.clips.filter { it.isEnabled }.forEach { c ->
        c.adjustmentConfig?.let { adj ->
          if (!adj.lutPresetId.isNullOrBlank() && adj.lutPresetId != BuiltInLutPresets.ID_NONE) fxTags += "LUT"
          if (adj.chromaticAberration > 0.02f) fxTags += "Aberración"
          if (adj.glitchIntensity > 0.02f) fxTags += "Glitch"
          if (adj.depthBlur > 0.02f) fxTags += "Bokeh"
          if (adj.vignette > 0.02f) fxTags += "Viñeta"
          if (abs(adj.contrast - 1f) > 0.03f || abs(adj.brightness) > 0.02f || abs(adj.saturation - 1f) > 0.03f) fxTags += "Color"
        }
        c.videoConfig?.let { vid ->
          if (!vid.lutPresetId.isNullOrBlank() && vid.lutPresetId != BuiltInLutPresets.ID_NONE) fxTags += "LUT"
          if (vid.chromaticAberration > 0.02f) fxTags += "Aberración"
          if (vid.glitchIntensity > 0.02f) fxTags += "Glitch"
          if (vid.depthBlur > 0.02f) fxTags += "Bokeh"
          if (vid.vignette > 0.02f) fxTags += "Viñeta"
          if (vid.keyframes.isNotEmpty()) fxTags += "Keyframes"
          if (vid.fadeInMs > 0L || vid.fadeOutMs > 0L) fxTags += "Fades"
        }
        c.audioConfig?.let { aud ->
          if (aud.fadeInMs > 0L || aud.fadeOutMs > 0L) fxTags += "Fades"
        }
        if (c.kind == ClipKind.VIDEO && (abs(c.speed - 1.0f) > 0.01f || c.hasVariableSpeed)) {
          fxTags += "Velocidad"
        }
        if (c.kind == ClipKind.SUBTITLE) {
          fxTags += "Subtítulos"
        }
      }
      if (timeline.duckingConfig.enabled) {
        fxTags += "Ducking"
      }
      return fxTags.toList()
    }

    fun sanitizeClipDisplayLabel(rawLabel: String?): String {
      if (rawLabel.isNullOrBlank()) return "clip seleccionado"
      val base = rawLabel.substringBeforeLast(".").replace('_', ' ').replace('-', ' ').trim()
      val cleanTokens =
        base.split(Regex("\\s+")).filter { token ->
          val lower = token.lowercase()
          token.isNotBlank() &&
            !Regex("^\\d+$").matches(lower) &&
            !Regex("^[0-9a-f]{6,}$").matches(lower) &&
            lower !in setOf("vid", "pxl", "img", "mov", "dcim", "mvimg", "rec", "clip", "track", "asset", "sub", "adj") &&
            !Regex("^(clip|track|t|asset|sub|adj)_?\\w*\\d*$").matches(lower)
        }
      val joined = cleanTokens.joinToString(" ").trim()
      return if (joined.length >= 2) joined.take(24) else "clip seleccionado"
    }

    fun buildOperationsSummary(
      timeline: TimelineState,
      targetClip: TimelineClip?,
      operationsContext: LocalAiOperationsContext,
      projectMetrics: ProjectEditMetrics? = null,
      suggestions: List<LocalEditSuggestion> = emptyList(),
    ): LocalAiOperationsSummary {
      val fxTags = collectActiveEffectTags(timeline)
      val session = operationsContext.aiPilotSession
      val adjustments = operationsContext.appliedAiAdjustments
      val decisions = session?.decisions.orEmpty()
      val isSessionRolledBack = session?.rolledBack == true

      val appliedDecisions =
        if (isSessionRolledBack) {
          emptyList()
        } else {
          decisions.filter {
            it.verdict == AiPilotDecisionVerdict.EXECUTED || it.verdict == AiPilotDecisionVerdict.ALLOWED
          }
        }
      val deniedDecisions =
        if (isSessionRolledBack) {
          emptyList()
        } else {
          decisions.filter { it.verdict == AiPilotDecisionVerdict.DENIED }
        }
      val revertedDecisions =
        if (isSessionRolledBack) {
          decisions.filter {
            it.actionType != AiPilotActionType.CHALLENGE_NOTICE && it.verdict == AiPilotDecisionVerdict.DENIED
          }
        } else {
          emptyList()
        }
      val proposedDecisions = decisions.filter { it.verdict == AiPilotDecisionVerdict.PROPOSED }
      val critiqueDecisions = decisions.filter { it.actionType == AiPilotActionType.CHALLENGE_NOTICE }
      val dismissedSuggestions = suggestions.filter { it.status == com.example.core.ai.api.EditFixStatus.DISMISSED }

      val appliedCount = maxOf(adjustments.size, appliedDecisions.size)
      val rejectedOrDeniedCount = deniedDecisions.size + dismissedSuggestions.size + critiqueDecisions.size
      val revertedCount = revertedDecisions.size
      val undoDepth = operationsContext.undoStepsCount.coerceAtLeast(0)
      val redoDepth = operationsContext.redoStepsCount.coerceAtLeast(0)

      val entries = mutableListOf<LocalAiOperationEntry>()
      adjustments.forEach { adj ->
        entries +=
          LocalAiOperationEntry(
            label = adj.title,
            detail = adj.parametersSummary,
            stateLabel = "Aplicada",
          )
      }
      if (adjustments.isEmpty()) {
        appliedDecisions.forEach { dec ->
          entries +=
            LocalAiOperationEntry(
              label = dec.title,
              detail = dec.parametersSummary,
              stateLabel = dec.verdict.label,
            )
        }
      }
      proposedDecisions.forEach { dec ->
        entries +=
          LocalAiOperationEntry(
            label = dec.title,
            detail = dec.parametersSummary,
            stateLabel = "Pendiente",
          )
      }
      deniedDecisions.forEach { dec ->
        entries +=
          LocalAiOperationEntry(
            label = dec.title,
            detail = dec.parametersSummary,
            stateLabel = "Rechazada",
          )
      }
      critiqueDecisions.forEach { dec ->
        entries +=
          LocalAiOperationEntry(
            label = dec.title,
            detail = dec.parametersSummary,
            stateLabel = "Objetada",
          )
      }
      revertedDecisions.forEach { dec ->
        entries +=
          LocalAiOperationEntry(
            label = dec.title,
            detail = dec.parametersSummary,
            stateLabel = "Revertida",
          )
      }
      dismissedSuggestions.forEach { sug ->
        entries +=
          LocalAiOperationEntry(
            label = sug.title,
            detail = sug.metricsEvidence,
            stateLabel = "Descartada",
          )
      }

      val distinctEntries = entries.distinctBy { "${it.label}|${it.stateLabel}" }.take(6)
      val totalOperationsCount =
        appliedCount + rejectedOrDeniedCount + revertedCount + proposedDecisions.size

      if (
        totalOperationsCount == 0 &&
        undoDepth == 0 &&
        redoDepth == 0 &&
        fxTags.isEmpty()
      ) {
        return LocalAiOperationsSummary(
          status = LocalAiOperationsStatus.EMPTY,
          headline =
            "Aún no hay operaciones registradas en este proyecto; aplica ajustes o ejecuta el Piloto IA para auditar su impacto.",
          totalOperationsCount = 0,
          appliedCount = 0,
          rejectedOrDeniedCount = 0,
          revertedCount = 0,
          undoDepth = 0,
          redoDepth = 0,
          activeEffectTags = emptyList(),
          entries = emptyList(),
        )
      }

      val status =
        when {
          isSessionRolledBack && appliedCount == 0 -> LocalAiOperationsStatus.REVERTED
          else -> LocalAiOperationsStatus.ACTIVE
        }

      val headline =
        buildList {
          if (appliedCount > 0) add("$appliedCount aplicadas")
          if (proposedDecisions.isNotEmpty()) add("${proposedDecisions.size} por aprobar")
          if (rejectedOrDeniedCount > 0) add("$rejectedOrDeniedCount rechazadas")
          if (revertedCount > 0) add("$revertedCount revertidas")
          if (undoDepth > 0 || redoDepth > 0) add("Historial $undoDepth/$redoDepth")
          if (fxTags.isNotEmpty()) add("FX: ${fxTags.take(4).joinToString(", ")}")
        }.joinToString(" · ")
          .ifBlank {
            targetClip?.let { "Estado limpio en ${sanitizeClipDisplayLabel(it.label)}" }
              ?: "Estado del proyecto verificado."
          }

      return LocalAiOperationsSummary(
        status = status,
        headline = headline,
        totalOperationsCount = totalOperationsCount,
        appliedCount = appliedCount,
        rejectedOrDeniedCount = rejectedOrDeniedCount,
        revertedCount = revertedCount,
        undoDepth = undoDepth,
        redoDepth = redoDepth,
        activeEffectTags = fxTags,
        entries = distinctEntries,
      )
    }

    /**
     * Generates deterministic, actionable editing fixes respecting [DeviceProfile] limits.
     */
    fun generateSuggestions(
      timeline: TimelineState,
      targetClip: TimelineClip,
      projectMetrics: ProjectEditMetrics,
      clipMetrics: ClipLumaMetrics?,
      deviceProfile: DeviceProfile,
    ): List<LocalEditSuggestion> {
      val list = mutableListOf<LocalEditSuggestion>()
      val safeClipLabel = sanitizeClipDisplayLabel(targetClip.label)

      // 1. Light & Color correction suggestion
      if (targetClip.kind == ClipKind.VIDEO || targetClip.kind == ClipKind.ADJUSTMENT) {
        when {
          clipMetrics != null && (clipMetrics.averageLuma < 0.40f || clipMetrics.darkFrameRatio >= 0.45f) -> {
            list +=
              LocalEditSuggestion(
                suggestionId = "fix_light_lift_${targetClip.clipId}",
                category = EditFixCategory.COLOR_LIGHT,
                title = "Realzar exposición y contraste en $safeClipLabel",
                rationale = "Se detectó luminancia media baja; eleva brillo y microcontraste sin quemar altas luces.",
                metricsEvidence =
                  "Luma media ${(clipMetrics.averageLuma * 100).roundToInt()}% · ${(clipMetrics.darkFrameRatio * 100).roundToInt()}% frames oscuros",
                targetClipId = targetClip.clipId,
                payload =
                  EditFixPayload.ColorLightFix(
                    targetClipId = targetClip.clipId,
                    brightness = 0.12f,
                    contrast = 1.12f,
                    saturation = 1.07f,
                    spanStartMs = targetClip.timelineStartMs,
                    spanEndMs = targetClip.timelineEndMs,
                  ),
              )
          }
          clipMetrics != null && clipMetrics.highlightsClippedRatio > 0.20f -> {
            list +=
              LocalEditSuggestion(
                suggestionId = "fix_light_recover_${targetClip.clipId}",
                category = EditFixCategory.COLOR_LIGHT,
                title = "Recuperar altas luces en $safeClipLabel",
                rationale = "Frames con zonas sobreexpuestas; atenúa brillo y suaviza contraste.",
                metricsEvidence =
                  "Sobreexposición ${(clipMetrics.highlightsClippedRatio * 100).roundToInt()}% · Luma ${(clipMetrics.averageLuma * 100).roundToInt()}%",
                targetClipId = targetClip.clipId,
                payload =
                  EditFixPayload.ColorLightFix(
                    targetClipId = targetClip.clipId,
                    brightness = -0.08f,
                    contrast = 0.94f,
                    saturation = 1.04f,
                    spanStartMs = targetClip.timelineStartMs,
                    spanEndMs = targetClip.timelineEndMs,
                  ),
              )
          }
          !projectMetrics.hasAdjustmentLayer -> {
            list +=
              LocalEditSuggestion(
                suggestionId = "fix_color_balance_${targetClip.clipId}",
                category = EditFixCategory.COLOR_LIGHT,
                title = "Añadir capa base de color para $safeClipLabel",
                rationale = "El clip no tiene capa de ajuste activa; aplica contraste balanceado y saturación limpia.",
                metricsEvidence =
                  if (clipMetrics != null) {
                    "Contraste ${(clipMetrics.contrastSpread * 100).roundToInt()}% · ${projectMetrics.videoClipCount} clips video"
                  } else {
                    "Sin capa LUT sobre ${targetClip.durationMs / 1000.0}s (${deviceProfile.tier.label})"
                  },
                targetClipId = targetClip.clipId,
                payload =
                  EditFixPayload.ColorLightFix(
                    targetClipId = targetClip.clipId,
                    brightness = 0.04f,
                    contrast = 1.10f,
                    saturation = 1.08f,
                    spanStartMs = targetClip.timelineStartMs,
                    spanEndMs = targetClip.timelineEndMs,
                  ),
              )
          }
        }
      }

      // 2. Cut markers suggestion
      val markersInsideClip =
        timeline.markers.count { it.positionMs in (targetClip.timelineStartMs + 250L) until (targetClip.timelineEndMs - 250L) }
      if (targetClip.durationMs >= 2_200L && markersInsideClip == 0) {
        val cutCount = if (targetClip.durationMs >= 6_000L && deviceProfile.tier != DeviceMemoryTier.CONSERVATIVE) 3 else 2
        val step = targetClip.durationMs / (cutCount + 1)
        val positions =
          (1..cutCount).mapNotNull { idx ->
            val pos = targetClip.timelineStartMs + step * idx
            val tooCloseToExisting = timeline.markers.any { abs(it.positionMs - pos) < 350L }
            if (tooCloseToExisting) null else pos
          }
        if (positions.isNotEmpty()) {
          list +=
            LocalEditSuggestion(
              suggestionId = "fix_cuts_${targetClip.clipId}",
              category = EditFixCategory.CUT_MARKERS,
              title = "Proponer ${positions.size} marcas de corte rítmico",
              rationale = "Divide tramos largos (${targetClip.durationMs / 1000}s) en puntos limpios para insertar B-roll o cortes.",
              metricsEvidence = "$markersInsideClip marcadores dentro del clip · Duración ${targetClip.durationMs} ms",
              targetClipId = targetClip.clipId,
              payload =
                EditFixPayload.CutMarkersFix(
                  positionsMs = positions,
                  labels = positions.indices.map { "Corte IA ${it + 1}" },
                ),
            )
        }
      }

      // 3. Initial keyframes (scale & subtle vertical framing)
      if (targetClip.kind == ClipKind.VIDEO && targetClip.durationMs >= 1_200L && projectMetrics.selectedClipKeyframeCount == 0) {
        val endOffset = (targetClip.durationMs * 0.85f).roundToInt().toLong().coerceAtLeast(600L)
        list +=
          LocalEditSuggestion(
            suggestionId = "fix_keyframes_${targetClip.clipId}",
            category = EditFixCategory.KEYFRAME_MOTION,
            title = "Keyframes iniciales de zoom suave (1.00x → 1.10x)",
            rationale = "Añade movimiento de escala y recentrado progresivo para dar dinamismo al plano.",
            metricsEvidence = "0 keyframes actuales · Clip de ${targetClip.durationMs} ms",
            targetClipId = targetClip.clipId,
            payload =
              EditFixPayload.InitialKeyframesFix(
                targetClipId = targetClip.clipId,
                keyframes =
                  listOf(
                    ClipKeyframe(
                      keyframeId = "kf_ai_in_${targetClip.clipId}",
                      offsetMs = 0L,
                      scale = 1.0f,
                      opacity = 1.0f,
                      offsetX = 0.0f,
                      offsetY = 0.02f,
                      rotationDegrees = 0.0f,
                    ),
                    ClipKeyframe(
                      keyframeId = "kf_ai_out_${targetClip.clipId}",
                      offsetMs = endOffset,
                      scale = 1.10f,
                      opacity = 1.0f,
                      offsetX = 0.0f,
                      offsetY = 0.0f,
                      rotationDegrees = 0.0f,
                    ),
                  ),
              ),
          )
      }

      // 4. Audio fade-in / fade-out smoothness
      if (projectMetrics.selectedClipHasAudio && !projectMetrics.selectedClipHasFades && targetClip.durationMs >= 1_500L) {
        val currentVol = targetClip.videoConfig?.volume ?: targetClip.audioConfig?.volume ?: 1.0f
        list +=
          LocalEditSuggestion(
            suggestionId = "fix_audio_fade_${targetClip.clipId}",
            category = EditFixCategory.AUDIO_FADE,
            title = "Suavizar entrada y salida de audio (Fade In/Out)",
            rationale = "Evita clics en los extremos del corte con rampas cortas de 250 ms y 350 ms.",
            metricsEvidence = "Fade actual: 0 ms · Volumen ${(currentVol * 100).roundToInt()}%",
            targetClipId = targetClip.clipId,
            payload =
              EditFixPayload.AudioFadeFix(
                targetClipId = targetClip.clipId,
                fadeInMs = 250L,
                fadeOutMs = 350L,
                volume = currentVol.coerceIn(0.65f, 1.0f),
              ),
          )
      }

      return list.take(deviceProfile.maxSuggestedFixes)
    }
  }
}
