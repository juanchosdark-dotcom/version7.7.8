package com.example.core.ai.agent.reactive

import kotlin.math.abs

/**
 * Agent #3: Calculates normalized crop/reframe plans whenever source and target dimensions/aspect differ.
 * Trigger: ONLY `AiEditRequested` or `TargetAspectChanged`, and ONLY when
 * `sourceResolution != targetResolution || sourceAspectRatio != targetAspectRatio`.
 */
class SmartReframeAgent : ReactiveAiAgent {

  override val agentName: String = "SmartReframeAgent"

  var latestPlan: ReframeTrackPlan? = null
    private set

  override var runCount: Int = 0
    private set

  override fun shouldRun(event: AgentTriggerEvent): Boolean =
    when (event) {
      is AgentTriggerEvent.TargetAspectChanged ->
        dimensionsDiffer(
          srcW = event.sourceWidth,
          srcH = event.sourceHeight,
          dstW = event.targetWidth,
          dstH = event.targetHeight,
        )
      is AgentTriggerEvent.AiEditRequested -> {
        val (srcW, srcH) = resolveSourceDims(event)
        val dstW = event.targetWidth ?: event.canvasSpec.width
        val dstH = event.targetHeight ?: event.canvasSpec.height
        dimensionsDiffer(srcW, srcH, dstW, dstH)
      }
      else -> false
    }

  override suspend fun onEvent(event: AgentTriggerEvent): Boolean {
    if (!shouldRun(event)) return false
    val plan =
      when (event) {
        is AgentTriggerEvent.TargetAspectChanged ->
          computeReframePlan(
            targetClipId = event.targetClipId,
            sourceWidth = event.sourceWidth,
            sourceHeight = event.sourceHeight,
            targetWidth = event.targetWidth,
            targetHeight = event.targetHeight,
            aspectLabel = event.targetAspectLabel ?: "${event.targetWidth}x${event.targetHeight}",
          )
        is AgentTriggerEvent.AiEditRequested -> {
          val (srcW, srcH) = resolveSourceDims(event)
          val dstW = event.targetWidth ?: event.canvasSpec.width
          val dstH = event.targetHeight ?: event.canvasSpec.height
          computeReframePlan(
            targetClipId = event.targetClip?.clipId,
            sourceWidth = srcW,
            sourceHeight = srcH,
            targetWidth = dstW,
            targetHeight = dstH,
            aspectLabel = event.targetAspectLabel ?: event.canvasSpec.aspectRatioLabel,
          )
        }
        else -> return false
      }
    runCount++
    latestPlan = plan
    return true
  }

  fun computeReframePlan(
    targetClipId: String?,
    sourceWidth: Int,
    sourceHeight: Int,
    targetWidth: Int,
    targetHeight: Int,
    aspectLabel: String = "${targetWidth}x${targetHeight}",
  ): ReframeTrackPlan {
    val safeSrcW = sourceWidth.coerceAtLeast(1)
    val safeSrcH = sourceHeight.coerceAtLeast(1)
    val safeDstW = targetWidth.coerceAtLeast(1)
    val safeDstH = targetHeight.coerceAtLeast(1)
    val srcAspect = safeSrcW.toFloat() / safeSrcH.toFloat()
    val dstAspect = safeDstW.toFloat() / safeDstH.toFloat()

    var cropLeft = 0f
    var cropTop = 0f
    var cropRight = 1f
    var cropBottom = 1f

    if (abs(srcAspect - dstAspect) > 0.005f) {
      if (srcAspect > dstAspect) {
        // Source is wider than target -> crop horizontally around center
        val keepFractionW = (dstAspect / srcAspect).coerceIn(0.15f, 1.0f)
        val marginX = ((1.0f - keepFractionW) / 2.0f).coerceIn(0f, 0.42f)
        cropLeft = marginX
        cropRight = 1.0f - marginX
      } else {
        // Source is taller than target -> crop vertically around upper-center focus
        val keepFractionH = (srcAspect / dstAspect).coerceIn(0.15f, 1.0f)
        val marginY = ((1.0f - keepFractionH) / 2.0f).coerceIn(0f, 0.42f)
        cropTop = marginY
        cropBottom = 1.0f - marginY
      }
    } else if (safeSrcW != safeDstW || safeSrcH != safeDstH) {
      // Exact same aspect ratio, differing pixel scale -> slight punch-in frame normalization
      cropLeft = 0.04f
      cropTop = 0.04f
      cropRight = 0.96f
      cropBottom = 0.96f
    }

    return ReframeTrackPlan(
      targetClipId = targetClipId,
      sourceWidth = safeSrcW,
      sourceHeight = safeSrcH,
      targetWidth = safeDstW,
      targetHeight = safeDstH,
      aspectLabel = aspectLabel,
      cropLeft = cropLeft,
      cropTop = cropTop,
      cropRight = cropRight,
      cropBottom = cropBottom,
      safeFocusX = 0.5f,
      safeFocusY = 0.48f,
    )
  }

  private fun resolveSourceDims(event: AgentTriggerEvent.AiEditRequested): Pair<Int, Int> {
    val assetById = event.assets.associateBy { it.assetId }
    val asset = event.targetAsset ?: event.targetClip?.assetId?.let { assetById[it] } ?: event.assets.firstOrNull()
    val (orientedW, orientedH) = asset?.fingerprint?.orientedResolution() ?: (null to null)
    val srcW = orientedW ?: event.canvasSpec.width
    val srcH = orientedH ?: event.canvasSpec.height
    return srcW to srcH
  }

  private fun dimensionsDiffer(
    srcW: Int,
    srcH: Int,
    dstW: Int,
    dstH: Int,
  ): Boolean {
    if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return false
    if (srcW != dstW || srcH != dstH) return true
    val srcAspect = srcW.toFloat() / srcH.toFloat()
    val dstAspect = dstW.toFloat() / dstH.toFloat()
    return abs(srcAspect - dstAspect) > 0.01f
  }
}
