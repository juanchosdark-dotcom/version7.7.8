package com.example.core.ai.agent.reactive

import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Moshi
import java.io.File
import java.time.Instant

/**
 * Agent #4: Persists distilled editor preferences in `editor_style_memory.json`.
 * Strict trigger contract:
 * - Reads ONLY on `Event.AiEditRequested` (never writes on read).
 * - Writes `editor_style_memory.json` ONLY on `Event.AiAdjustmentReverted`,
 *   `Event.ManualOverrideCommitted`, or `Event.ProjectExported`.
 */
class EditorStyleMemoryStore(
  storageDir: File = File("."),
  moshi: Moshi = Moshi.Builder().build(),
) : ReactiveAiAgent {

  override val agentName: String = "EditorStyleMemoryStore"

  val memoryFile: File = File(storageDir, MEMORY_FILE_NAME)

  private val adapter: JsonAdapter<EditorStyleProfile> =
    moshi.adapter(EditorStyleProfile::class.java).indent("  ")

  var latestProfile: EditorStyleProfile = EditorStyleProfile()
    private set

  override var runCount: Int = 0
    private set

  var readCount: Int = 0
    private set

  var writeCount: Int = 0
    private set

  private val observedTrimRatios = mutableListOf<Float>()

  override fun shouldRun(event: AgentTriggerEvent): Boolean =
    when (event) {
      is AgentTriggerEvent.AiEditRequested,
      is AgentTriggerEvent.AiAdjustmentReverted,
      is AgentTriggerEvent.ManualOverrideCommitted,
      is AgentTriggerEvent.ProjectExported -> true
      else -> false
    }

  override suspend fun onEvent(event: AgentTriggerEvent): Boolean {
    if (!shouldRun(event)) return false
    when (event) {
      is AgentTriggerEvent.AiEditRequested -> {
        latestProfile = readProfileFromDisk()
        readCount++
        runCount++
        return true
      }
      is AgentTriggerEvent.AiAdjustmentReverted -> {
        val current = readProfileFromDisk()
        val nextMap = current.revertedEffectCategories.toMutableMap()
        nextMap[event.category] = (nextMap[event.category] ?: 0) + 1
        val updated =
          current.copy(
            revertedEffectCategories = nextMap,
            revisionCount = current.revisionCount + 1,
            lastUpdatedIso = Instant.now().toString(),
          )
        writeProfileToDisk(updated)
        latestProfile = updated
        writeCount++
        runCount++
        return true
      }
      is AgentTriggerEvent.ManualOverrideCommitted -> {
        val current = readProfileFromDisk()
        if (event.originalDurationMs > 0L && event.resultingDurationMs > 0L) {
          val ratio = (event.resultingDurationMs.toFloat() / event.originalDurationMs.toFloat()).coerceIn(0.1f, 2.0f)
          observedTrimRatios += ratio
        }
        val avgTrim =
          if (observedTrimRatios.isNotEmpty()) {
            observedTrimRatios.average().toFloat().coerceIn(0.1f, 2.0f)
          } else {
            current.typicalTrimRatio
          }
        val updated =
          current.copy(
            typicalTrimRatio = avgTrim,
            preferredTargetWidth = event.targetWidth ?: current.preferredTargetWidth,
            preferredTargetHeight = event.targetHeight ?: current.preferredTargetHeight,
            preferredAspectLabel = event.targetAspectLabel ?: current.preferredAspectLabel,
            revisionCount = current.revisionCount + 1,
            lastUpdatedIso = Instant.now().toString(),
          )
        writeProfileToDisk(updated)
        latestProfile = updated
        writeCount++
        runCount++
        return true
      }
      is AgentTriggerEvent.ProjectExported -> {
        val current = readProfileFromDisk()
        val mergedHooks =
          (event.keptHookTexts + current.keptHooks)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(8)
        val updated =
          current.copy(
            preferredTargetWidth = event.width.coerceAtLeast(1),
            preferredTargetHeight = event.height.coerceAtLeast(1),
            preferredAspectLabel = event.aspectLabel ?: current.preferredAspectLabel,
            keptHooks = mergedHooks,
            revisionCount = current.revisionCount + 1,
            lastUpdatedIso = Instant.now().toString(),
          )
        writeProfileToDisk(updated)
        latestProfile = updated
        writeCount++
        runCount++
        return true
      }
      else -> return false
    }
  }

  fun readProfileFromDisk(): EditorStyleProfile {
    if (!memoryFile.exists() || memoryFile.length() == 0L) {
      return latestProfile
    }
    return runCatching {
      val parsed = adapter.fromJson(memoryFile.readText(Charsets.UTF_8)) ?: return latestProfile
      parsed.copy(
        typicalTrimRatio = parsed.typicalTrimRatio.coerceIn(0.1f, 2.0f),
        preferredTargetWidth = parsed.preferredTargetWidth.coerceAtLeast(1),
        preferredTargetHeight = parsed.preferredTargetHeight.coerceAtLeast(1),
      )
    }.getOrDefault(latestProfile)
  }

  private fun writeProfileToDisk(profile: EditorStyleProfile) {
    memoryFile.parentFile?.mkdirs()
    memoryFile.writeText(adapter.toJson(profile), Charsets.UTF_8)
  }

  companion object {
    const val MEMORY_FILE_NAME = "editor_style_memory.json"
  }
}
