package com.example.core.media.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.core.model.ClipKeyframe
import com.example.core.model.DuckingWindow
import com.example.core.model.SpeedCurveEngine
import com.example.core.model.SpeedCurvePoint
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class PreviewAudioSegmentContext(
  val isTrackAudible: Boolean,
  val clipStartOnTimelineMs: Long,
  val clipDurationMs: Long,
  val clipSpeed: Float,
  val baseVolume: Float,
  val trackVolume: Float,
  val fadeInMs: Long,
  val fadeOutMs: Long,
  val volumeKeyframes: List<ClipKeyframe> = emptyList(),
  val duckingWindows: List<DuckingWindow> = emptyList(),
  val anchorClipOffsetMs: Long = 0L,
  val pan: Float = 0.0f,
  val fadeCurve: AudioFadeCurve = AudioFadeCurve.SMOOTH_S_CURVE,
  val sourceSpanMs: Long = 0L,
  val speedCurve: List<SpeedCurvePoint> = emptyList(),
  val anchorSourceOffsetMs: Long = 0L,
)

/**
 * Seek-aware live preview 16-bit PCM [BaseAudioProcessor] sharing [AudioTrackMixer.computeClipEnvelopeGainAt]
 * with export [EnvelopeAudioProcessor] so keyframed volume, pan, smooth fades, and ducking match
 * between preview and render.
 */
@OptIn(UnstableApi::class)
class DynamicPreviewEnvelopeAudioProcessor : BaseAudioProcessor() {

  @Volatile
  private var segmentContext: PreviewAudioSegmentContext? = null

  @Volatile
  private var processedFramesSinceFlush: Long = 0L

  @Volatile
  private var hasInitializedGain: Boolean = false

  @Volatile
  private var lastLeftGain: Float = 1f

  @Volatile
  private var lastRightGain: Float = 1f

  fun updateContext(context: PreviewAudioSegmentContext?) {
    val resolved =
      context?.let { ctx ->
        val safeClipOffset = ctx.anchorClipOffsetMs.coerceAtLeast(0L)
        if (ctx.anchorSourceOffsetMs == 0L && safeClipOffset > 0L) {
          val anchorSrc =
            if (ctx.speedCurve.size >= 2 && ctx.sourceSpanMs > 0L) {
              SpeedCurveEngine.timelineOffsetMsToSourceMs(
                timelineOffsetMs = safeClipOffset,
                sourceSpanMs = ctx.sourceSpanMs,
                baseSpeed = ctx.clipSpeed,
                speedCurve = ctx.speedCurve,
              )
            } else {
              (safeClipOffset * ctx.clipSpeed.coerceIn(0.25f, 4.0f)).roundToLong()
            }
          ctx.copy(anchorClipOffsetMs = safeClipOffset, anchorSourceOffsetMs = anchorSrc)
        } else {
          ctx
        }
      }
    val hadActiveContext = segmentContext != null && hasInitializedGain
    segmentContext = resolved
    processedFramesSinceFlush = 0L
    // Preserve lastLeftGain / lastRightGain slew when transitioning smoothly between active contexts
    // (e.g., live mute/volume slider or clip cut) without a seek flush; reset only when clearing to null.
    if (resolved == null || !hadActiveContext) {
      hasInitializedGain = false
    }
  }

  /**
   * Updates audio mix parameters (mute, solo, volume, ducking, fade) mid-stream while
   * preserving continuous sample-rate slew and playhead anchor position without audible clicks.
   */
  fun hotUpdateContext(context: PreviewAudioSegmentContext?) {
    if (context == null || segmentContext == null || !hasInitializedGain) {
      updateContext(context)
      return
    }
    val safeClipOffset = context.anchorClipOffsetMs.coerceAtLeast(0L)
    val anchorSrc =
      if (context.anchorSourceOffsetMs == 0L && safeClipOffset > 0L) {
        if (context.speedCurve.size >= 2 && context.sourceSpanMs > 0L) {
          SpeedCurveEngine.timelineOffsetMsToSourceMs(
            timelineOffsetMs = safeClipOffset,
            sourceSpanMs = context.sourceSpanMs,
            baseSpeed = context.clipSpeed,
            speedCurve = context.speedCurve,
          )
        } else {
          (safeClipOffset * context.clipSpeed.coerceIn(0.25f, 4.0f)).roundToLong()
        }
      } else {
        context.anchorSourceOffsetMs
      }
    segmentContext = context.copy(anchorClipOffsetMs = safeClipOffset, anchorSourceOffsetMs = anchorSrc)
    processedFramesSinceFlush = 0L
  }

  fun updateAnchorOffsetMs(clipOffsetMs: Long) {
    segmentContext =
      segmentContext?.let { ctx ->
        val safeClipOffset = clipOffsetMs.coerceAtLeast(0L)
        val anchorSrc =
          if (ctx.speedCurve.size >= 2 && ctx.sourceSpanMs > 0L) {
            SpeedCurveEngine.timelineOffsetMsToSourceMs(
              timelineOffsetMs = safeClipOffset,
              sourceSpanMs = ctx.sourceSpanMs,
              baseSpeed = ctx.clipSpeed,
              speedCurve = ctx.speedCurve,
            )
          } else {
            (safeClipOffset * ctx.clipSpeed.coerceIn(0.25f, 4.0f)).roundToLong()
          }
        ctx.copy(anchorClipOffsetMs = safeClipOffset, anchorSourceOffsetMs = anchorSrc)
      }
    processedFramesSinceFlush = 0L
    hasInitializedGain = false
  }

  override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
    if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
      throw UnhandledAudioFormatException(inputAudioFormat)
    }
    return inputAudioFormat
  }

  override fun queueInput(inputBuffer: ByteBuffer) {
    if (!inputBuffer.hasRemaining()) return

    val ctx = segmentContext
    val channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
    val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(1)
    val bytesPerFrame = channelCount * 2
    val remainingBytes = inputBuffer.remaining()
    val outputBuffer = replaceOutputBuffer(remainingBytes)
    val frameCount = remainingBytes / bytesPerFrame
    val maxGainStepPerSample = (100.0 / sampleRate.toDouble()).toFloat().coerceIn(0.001f, 0.25f)

    if (ctx == null) {
      // Silence / gap window: smoothly ramp any residual gain to zero instead of passing raw unattenuated samples
      if (!hasInitializedGain || (lastLeftGain <= 0.0001f && lastRightGain <= 0.0001f)) {
        lastLeftGain = 0f
        lastRightGain = 0f
        hasInitializedGain = true
        repeat(frameCount * channelCount) {
          inputBuffer.short
          outputBuffer.putShort(0)
        }
      } else {
        for (frame in 0 until frameCount) {
          val leftGain = (lastLeftGain - maxGainStepPerSample).coerceAtLeast(0f)
          val rightGain = (lastRightGain - maxGainStepPerSample).coerceAtLeast(0f)
          lastLeftGain = leftGain
          lastRightGain = rightGain
          for (ch in 0 until channelCount) {
            val sample = inputBuffer.short
            val chGain = if (channelCount == 2 && ch == 1) rightGain else leftGain
            val scaled = (sample * chGain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            outputBuffer.putShort(scaled.toShort())
          }
        }
      }
      while (inputBuffer.hasRemaining()) {
        inputBuffer.get()
        outputBuffer.put(0)
      }
      processedFramesSinceFlush += frameCount
      outputBuffer.flip()
      return
    }

    val safeSpeed = ctx.clipSpeed.coerceIn(0.25f, 4.0f)
    for (frame in 0 until frameCount) {
      val currentFrameIndex = processedFramesSinceFlush + frame
      val elapsedSourceMs = (currentFrameIndex * 1000.0) / sampleRate.toDouble()
      val clipOffsetMs =
        if (ctx.speedCurve.size >= 2 && ctx.sourceSpanMs > 0L) {
          val absSourceMs = ctx.anchorSourceOffsetMs.toDouble() + elapsedSourceMs
          SpeedCurveEngine.sourceOffsetMsToTimelineMsDouble(
            sourceOffsetMs = absSourceMs,
            sourceSpanMs = ctx.sourceSpanMs,
            baseSpeed = safeSpeed,
            speedCurve = ctx.speedCurve,
          ).coerceIn(0.0, ctx.clipDurationMs.toDouble())
        } else {
          val elapsedTimelineMs = elapsedSourceMs / safeSpeed.toDouble()
          (ctx.anchorClipOffsetMs.toDouble() + elapsedTimelineMs).coerceIn(0.0, ctx.clipDurationMs.toDouble())
        }

      val targetMonoGain =
        if (!ctx.isTrackAudible) {
          0f
        } else {
          val rawGain =
            AudioTrackMixer.computeClipEnvelopeGainAtDouble(
              clipStartOnTimelineMs = ctx.clipStartOnTimelineMs.toDouble(),
              clipOffsetMs = clipOffsetMs,
              clipDurationMs = ctx.clipDurationMs.toDouble(),
              baseVolume = ctx.baseVolume,
              fadeInMs = ctx.fadeInMs,
              fadeOutMs = ctx.fadeOutMs,
              duckingWindows = ctx.duckingWindows,
              volumeKeyframes = ctx.volumeKeyframes,
              trackVolume = ctx.trackVolume,
              fadeCurve = ctx.fadeCurve,
            )
          val edgeDeclickFactor =
            EnvelopeAudioProcessor.computeEdgeDeclickMultiplier(
              clipOffsetMs = clipOffsetMs,
              clipDurationMs = ctx.clipDurationMs.toDouble(),
              fadeInMs = ctx.fadeInMs,
              fadeOutMs = ctx.fadeOutMs,
              sampleRate = sampleRate,
            )
          (rawGain * edgeDeclickFactor).coerceIn(0f, 2f)
        }

      val (targetLeft, targetRight) =
        if (channelCount == 2) {
          AudioTrackMixer.computeStereoChannelGains(targetMonoGain, ctx.pan)
        } else {
          targetMonoGain to targetMonoGain
        }

      val leftGain: Float
      val rightGain: Float
      if (!hasInitializedGain) {
        hasInitializedGain = true
        leftGain = targetLeft
        rightGain = targetRight
      } else {
        leftGain =
          lastLeftGain + (targetLeft - lastLeftGain).coerceIn(-maxGainStepPerSample, maxGainStepPerSample)
        rightGain =
          lastRightGain + (targetRight - lastRightGain).coerceIn(-maxGainStepPerSample, maxGainStepPerSample)
      }
      lastLeftGain = leftGain
      lastRightGain = rightGain

      for (ch in 0 until channelCount) {
        val sample = inputBuffer.short
        val chGain =
          when {
            channelCount == 2 && ch == 0 -> leftGain
            channelCount == 2 && ch == 1 -> rightGain
            else -> leftGain
          }
        val scaled = (sample * chGain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        outputBuffer.putShort(scaled.toShort())
      }
    }

    while (inputBuffer.hasRemaining()) {
      outputBuffer.put(inputBuffer.get())
    }

    processedFramesSinceFlush += frameCount
    outputBuffer.flip()
  }

  @Suppress("OVERRIDE_DEPRECATION")
  override fun onFlush() {
    processedFramesSinceFlush = 0L
    hasInitializedGain = false
  }

  override fun onReset() {
    processedFramesSinceFlush = 0L
    hasInitializedGain = false
  }
}
