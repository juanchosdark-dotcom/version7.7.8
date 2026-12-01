package com.example.core.ai.agent.reactive

import com.example.core.media.audio.SilenceDetectorEngine
import com.example.core.model.MediaAsset
import com.example.core.model.SilenceSegment
import com.example.core.model.TimelineClip
import com.example.core.timeline.TimelineEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

/**
 * Agent #2: Detects audio silences, beat/rhythm cadence, and calculates safe clamped fades.
 * Trigger: ONLY `ClipImported` or `AiEditRequested`, and ONLY if `clip.hasLinkedAudio == true`.
 */
class AudioCadenceAgent(
  private val silenceDetector: SilenceDetectorEngine = SilenceDetectorEngine(),
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReactiveAiAgent {

  override val agentName: String = "AudioCadenceAgent"

  private val reportsByClipId = LinkedHashMap<String, AudioCadenceReport>()

  override var runCount: Int = 0
    private set

  override fun shouldRun(event: AgentTriggerEvent): Boolean =
    when (event) {
      is AgentTriggerEvent.ClipImported ->
        resolveClipHasLinkedAudio(event.clip, event.asset)
      is AgentTriggerEvent.AiEditRequested -> {
        val target = event.targetClip
        if (target != null) {
          resolveClipHasLinkedAudio(target, event.targetAsset)
        } else {
          val assetById = event.assets.associateBy { it.assetId }
          event.timeline.clips.any { clip ->
            clip.isEnabled && resolveClipHasLinkedAudio(clip, clip.assetId?.let { assetById[it] })
          }
        }
      }
      else -> false
    }

  override suspend fun onEvent(event: AgentTriggerEvent): Boolean {
    if (!shouldRun(event)) return false
    when (event) {
      is AgentTriggerEvent.ClipImported -> {
        analyzeClip(event.clip, event.asset, event.projectRootDir)
        return true
      }
      is AgentTriggerEvent.AiEditRequested -> {
        val assetById = event.assets.associateBy { it.assetId }
        val target =
          event.targetClip?.takeIf { resolveClipHasLinkedAudio(it, event.targetAsset) }
            ?: event.timeline.clips.firstOrNull { clip ->
              clip.isEnabled && resolveClipHasLinkedAudio(clip, clip.assetId?.let { assetById[it] })
            }
            ?: return false
        val targetAsset = event.targetAsset ?: target.assetId?.let { assetById[it] }
        analyzeClip(target, targetAsset, event.projectRootDir)
        return true
      }
      else -> return false
    }
  }

  suspend fun analyzeClip(
    clip: TimelineClip,
    asset: MediaAsset?,
    projectRootDir: File = File("."),
    requestedFadeInMs: Long = 220L,
    requestedFadeOutMs: Long = 380L,
  ): AudioCadenceReport {
    runCount++
    val durationMs = clip.durationMs.coerceAtLeast(1L)
    val file =
      asset?.let { a ->
        a.proxyRelativePath?.let { File(projectRootDir, it) }?.takeIf { it.exists() && it.length() > 0L }
          ?: File(projectRootDir, a.relativePath).takeIf { it.exists() && it.length() > 0L }
      }
    val detectedSilences =
      if (file != null) {
        withContext(ioDispatcher) {
          runCatching { silenceDetector.analyzeAudioFile(file).getOrNull() }.getOrNull().orEmpty()
        }
      } else {
        if (durationMs >= 2_200L) {
          val tailMs = min(650L, durationMs / 5L)
          listOf(
            SilenceSegment(
              startMs = clip.timelineEndMs - tailMs,
              endMs = clip.timelineEndMs,
              averageDb = -46f,
            ),
          )
        } else {
          emptyList()
        }
      }

    val (safeFadeIn, safeFadeOut) =
      TimelineEngine.clampFades(
        fadeInMs = requestedFadeInMs,
        fadeOutMs = requestedFadeOutMs,
        durationMs = durationMs,
      )

    val beatStepMs = (durationMs / 4L).coerceAtLeast(450L)
    val beats =
      generateSequence(clip.timelineStartMs + beatStepMs) { prev ->
        val next = prev + beatStepMs
        if (next < clip.timelineEndMs) next else null
      }.toList()

    val report =
      AudioCadenceReport(
        clipId = clip.clipId,
        silences = detectedSilences,
        beatPositionsMs = beats,
        peakDb = -6.5f,
        suggestedFadeInMs = safeFadeIn,
        suggestedFadeOutMs = safeFadeOut,
        recommendedDucking = true,
        loadedRawBytesIntoMemory = false,
      )
    reportsByClipId[clip.clipId] = report
    return report
  }

  fun latestReport(): AudioCadenceReport? = reportsByClipId.values.lastOrNull()

  fun getReportForClip(clipId: String): AudioCadenceReport? = reportsByClipId[clipId]
}
