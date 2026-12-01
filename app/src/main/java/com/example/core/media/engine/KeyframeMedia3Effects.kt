package com.example.core.media.engine

import android.content.Context
import android.graphics.Matrix
import android.opengl.GLES20
import android.opengl.Matrix as GlMatrix
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.Crop
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import android.util.LruCache
import com.example.core.media.model.EngineTelemetryTracker
import com.example.core.model.AdjustmentClipConfig
import com.example.core.model.BuiltInEffectCatalog
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.ClipTransition
import com.example.core.model.ColorGradeBounds
import com.example.core.model.ColorGradeStageParams
import com.example.core.model.ColorGradingEngine
import com.example.core.model.CubeLutData
import com.example.core.model.CubeLutRegistry
import com.example.core.model.DepthBlurMaskMode
import com.example.core.model.EvaluatedClipProperties
import com.example.core.model.LutPreset
import com.example.core.model.ShaderEffectSpec
import com.example.core.model.ShaderEffectType
import com.example.core.model.SpeedCurveEngine
import com.example.core.model.SpeedCurvePoint
import com.example.core.model.TimelineClip
import com.example.core.model.TransitionType
import com.example.core.model.VideoClipConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Runtime GLSL fragment precision switch controlled by [DeviceCapabilityProfiler].
 * Flagship devices unlock `highp` fragment shaders across preview and export.
 */
object TurboShaderPrecisionConfig {
  @Volatile var useHighpPrecision: Boolean = false

  fun resolveFragmentGlsl(
    baseFragmentGlsl: String,
    highp: Boolean = useHighpPrecision,
  ): String =
    if (highp) {
      baseFragmentGlsl.replaceFirst("precision mediump float;", "precision highp float;")
    } else {
      baseFragmentGlsl
    }
}

/**
 * Time-varying Media3 [RgbMatrix] shader effect applying keyframed clip opacity
 * deterministically at each frame's `presentationTimeUs` across preview and export.
 */
@OptIn(UnstableApi::class)
class AnimatedOpacityRgbEffect(
  private val opacityProvider: (presentationTimeUs: Long) -> Float,
) : RgbMatrix {

  override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
    val alpha = ColorGradeBounds.clampFinite(opacityProvider(presentationTimeUs), 0.05f, 1.0f, 1.0f)
    return FloatArray(16).apply {
      GlMatrix.setIdentityM(this, 0)
      GlMatrix.scaleM(this, 0, alpha, alpha, alpha)
    }
  }

  override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

/**
 * Resolved frame parameters for [SelectiveDepthBlurEffect] supporting rack-focus keyframes and
 * consistent optical bokeh across 540p proxy preview and 1080p export.
 */
data class SelectiveDepthBlurParams(
  val strength: Float = 0.0f,
  val radiusPx540p: Float = ColorGradeBounds.DEFAULT_DEPTH_BLUR_RADIUS,
  val feather: Float = ColorGradeBounds.DEFAULT_DEPTH_BLUR_FEATHER,
  val mode: DepthBlurMaskMode = DepthBlurMaskMode.RADIAL,
  val focusX: Float = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
  val focusY: Float = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
  val focusRange: Float = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_RANGE,
) {
  val isNoOp: Boolean
    get() = strength <= 0.005f || radiusPx540p <= 0.05f
}

/**
 * OpenGL ES Media3 [GlEffect] implementing optical lens blur with radial, linear (tilt-shift),
 * and foreground-subject coherence masking plus per-frame rack-focus keyframe interpolation.
 */
@OptIn(UnstableApi::class)
class SelectiveDepthBlurEffect(
  private val permanentDynamic: Boolean = false,
  private val isStaticNoOp: Boolean? = null,
  private val paramsProvider: (presentationTimeUs: Long) -> SelectiveDepthBlurParams,
) : GlEffect {

  fun evaluateParams(presentationTimeUs: Long): SelectiveDepthBlurParams =
    paramsProvider(presentationTimeUs)

  override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
    SelectiveDepthBlurShaderProgram(useHdr = useHdr, paramsProvider = paramsProvider)

  override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
    when {
      permanentDynamic -> false
      isStaticNoOp != null -> isStaticNoOp
      else -> paramsProvider(0L).isNoOp
    }
}

@OptIn(UnstableApi::class)
private class SelectiveDepthBlurShaderProgram(
  useHdr: Boolean,
  private val paramsProvider: (presentationTimeUs: Long) -> SelectiveDepthBlurParams,
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity = */ 1) {

  private var width: Int = 540
  private var height: Int = 540

  private val glProgram: GlProgram =
    try {
      GlProgram(VERTEX_SHADER_GLSL, TurboShaderPrecisionConfig.resolveFragmentGlsl(FRAGMENT_SHADER_GLSL)).apply {
        setBufferAttribute(
          "aFramePosition",
          GlUtil.getNormalizedCoordinateBounds(),
          GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
        )
      }
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("SelectiveDepthBlur", "Shader init failed", e) }
      throw VideoFrameProcessingException("SelectiveDepthBlur shader init failed: ${e.message}", e)
    }

  override fun configure(inputWidth: Int, inputHeight: Int): Size {
    width = inputWidth.coerceAtLeast(2)
    height = inputHeight.coerceAtLeast(2)
    return Size(width, height)
  }

  override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
    val p = paramsProvider(presentationTimeUs)
    val safeStrength = ColorGradeBounds.clampDepthBlur(p.strength)
    val scaledRadiusPx =
      KeyframeMedia3Effects.resolveDepthBlurRadiusForHeight(
        baseRadiusPx540p = p.radiusPx540p,
        blurStrength = safeStrength,
        frameHeight = height,
      )
    val modeIndex =
      when (p.mode) {
        DepthBlurMaskMode.RADIAL -> 0
        DepthBlurMaskMode.LINEAR -> 1
        DepthBlurMaskMode.FOREGROUND_SUBJECT -> 2
      }
    try {
      glProgram.use()
      glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
      glProgram.setFloatsUniform("uTexelSize", floatArrayOf(1f / width.toFloat(), 1f / height.toFloat()))
      glProgram.setFloatUniform("uBlurStrength", safeStrength)
      glProgram.setFloatUniform("uBlurRadiusPx", scaledRadiusPx)
      glProgram.setFloatUniform("uFeather", ColorGradeBounds.clampDepthBlurFeather(p.feather))
      glProgram.setFloatsUniform(
        "uFocusPoint",
        floatArrayOf(
          ColorGradeBounds.clampDepthFocusCoord(p.focusX),
          ColorGradeBounds.clampDepthFocusCoord(p.focusY),
        ),
      )
      glProgram.setFloatUniform("uFocusRange", ColorGradeBounds.clampDepthFocusRange(p.focusRange))
      glProgram.setIntUniform("uMaskMode", modeIndex)
      glProgram.bindAttributesAndUniforms()
      GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
      GlUtil.checkGlError()
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("SelectiveDepthBlur", "drawFrame failed at ${presentationTimeUs}us", e) }
      throw VideoFrameProcessingException("SelectiveDepthBlur draw failed: ${e.message}", e, presentationTimeUs)
    }
  }

  override fun release() {
    super.release()
    try {
      glProgram.delete()
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("SelectiveDepthBlur", "Shader release failed", e) }
      throw VideoFrameProcessingException("SelectiveDepthBlur shader release failed: ${e.message}", e)
    }
  }

  companion object {
    private const val VERTEX_SHADER_GLSL = """
      #version 100
      attribute vec4 aFramePosition;
      varying vec2 vTexSamplingCoord;
      void main() {
        gl_Position = aFramePosition;
        vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
      }
    """

    private const val FRAGMENT_SHADER_GLSL = """
      #version 100
      precision mediump float;
      uniform sampler2D uTexSampler;
      uniform vec2 uTexelSize;
      uniform float uBlurStrength;
      uniform float uBlurRadiusPx;
      uniform float uFeather;
      uniform vec2 uFocusPoint;
      uniform float uFocusRange;
      uniform int uMaskMode;
      varying vec2 vTexSamplingCoord;

      float computeMaskWeight(vec2 uv, vec4 centerColor, vec4 focusColor) {
        if (uMaskMode == 1) {
          float band = uFocusRange * 0.8;
          float d = abs(uv.y - uFocusPoint.y);
          return smoothstep(band, band + uFeather * 0.5, d);
        }
        float d = distance(uv, uFocusPoint);
        if (uMaskMode == 2) {
          float spatial = smoothstep(uFocusRange * 0.85, uFocusRange * 0.85 + uFeather * 0.55, d);
          float colorDiff = length(centerColor.rgb - focusColor.rgb);
          float similarity = clamp(1.0 - colorDiff * 1.45, 0.0, 1.0);
          return clamp(spatial * (1.0 - similarity * 0.72), 0.0, 1.0);
        }
        return smoothstep(uFocusRange, uFocusRange + uFeather * 0.55, d);
      }

      void main() {
        vec4 center = texture2D(uTexSampler, vTexSamplingCoord);
        if (uBlurStrength <= 0.005 || uBlurRadiusPx <= 0.1) {
          gl_FragColor = center;
          return;
        }
        vec4 focusSample = texture2D(uTexSampler, uFocusPoint);
        float maskWeight = computeMaskWeight(vTexSamplingCoord, center, focusSample);
        float effRadius = uBlurRadiusPx * maskWeight;
        if (effRadius <= 0.15) {
          gl_FragColor = center;
          return;
        }

        vec2 stepSize = uTexelSize * effRadius;
        vec4 accum = center * 1.5;
        float totalW = 1.5;

        accum += texture2D(uTexSampler, clamp(vTexSamplingCoord + vec2( 0.866,  0.500) * stepSize, 0.001, 0.999));
        accum += texture2D(uTexSampler, clamp(vTexSamplingCoord + vec2(-0.866,  0.500) * stepSize, 0.001, 0.999));
        accum += texture2D(uTexSampler, clamp(vTexSamplingCoord + vec2( 0.866, -0.500) * stepSize, 0.001, 0.999));
        accum += texture2D(uTexSampler, clamp(vTexSamplingCoord + vec2(-0.866, -0.500) * stepSize, 0.001, 0.999));
        accum += texture2D(uTexSampler, clamp(vTexSamplingCoord + vec2( 0.000,  1.000) * stepSize, 0.001, 0.999));
        accum += texture2D(uTexSampler, clamp(vTexSamplingCoord + vec2( 0.000, -1.000) * stepSize, 0.001, 0.999));
        totalW += 6.0;

        vec2 innerStep = stepSize * 0.52;
        accum += texture2D(uTexSampler, clamp(vTexSamplingCoord + vec2( 0.707,  0.707) * innerStep, 0.001, 0.999)) * 0.85;
        accum += texture2D(uTexSampler, clamp(vTexSamplingCoord + vec2(-0.707,  0.707) * innerStep, 0.001, 0.999)) * 0.85;
        accum += texture2D(uTexSampler, clamp(vTexSamplingCoord + vec2( 0.707, -0.707) * innerStep, 0.001, 0.999)) * 0.85;
        accum += texture2D(uTexSampler, clamp(vTexSamplingCoord + vec2(-0.707, -0.707) * innerStep, 0.001, 0.999)) * 0.85;
        totalW += 3.4;

        gl_FragColor = accum / totalW;
      }
    """
  }
}

data class ChromaticGlitchParams(
  val chromaticAberration: Float = 0.0f,
  val glitchIntensity: Float = 0.0f,
  val vignette: Float = 0.0f,
  val vignetteRadius: Float = ColorGradeBounds.DEFAULT_VIGNETTE_RADIUS,
) {
  val isNoOp: Boolean
    get() = chromaticAberration <= 0.005f && glitchIntensity <= 0.005f && vignette <= 0.005f
}

/**
 * OpenGL ES Media3 [GlEffect] implementing radial/horizontal RGB chromatic aberration,
 * scanline glitch displacement, and soft edge vignette with configurable radius.
 */
@OptIn(UnstableApi::class)
class ChromaticGlitchGlEffect(
  private val permanentDynamic: Boolean = false,
  private val isStaticNoOp: Boolean? = null,
  private val paramsProvider: (presentationTimeUs: Long) -> ChromaticGlitchParams,
) : GlEffect {

  fun evaluateParams(presentationTimeUs: Long): ChromaticGlitchParams =
    paramsProvider(presentationTimeUs)

  override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
    ChromaticGlitchShaderProgram(useHdr = useHdr, paramsProvider = paramsProvider)

  override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
    when {
      permanentDynamic -> false
      isStaticNoOp != null -> isStaticNoOp
      else -> paramsProvider(0L).isNoOp
    }
}

@OptIn(UnstableApi::class)
private class ChromaticGlitchShaderProgram(
  useHdr: Boolean,
  private val paramsProvider: (presentationTimeUs: Long) -> ChromaticGlitchParams,
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity = */ 1) {

  private var width: Int = 540
  private var height: Int = 540

  private val glProgram: GlProgram =
    try {
      GlProgram(VERTEX_SHADER_GLSL, TurboShaderPrecisionConfig.resolveFragmentGlsl(FRAGMENT_SHADER_GLSL)).apply {
        setBufferAttribute(
          "aFramePosition",
          GlUtil.getNormalizedCoordinateBounds(),
          GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
        )
      }
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("ChromaticGlitchShader", "Shader init failed", e) }
      throw VideoFrameProcessingException("ChromaticGlitch shader init failed: ${e.message}", e)
    }

  override fun configure(inputWidth: Int, inputHeight: Int): Size {
    width = inputWidth.coerceAtLeast(2)
    height = inputHeight.coerceAtLeast(2)
    return Size(width, height)
  }

  override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
    val p = paramsProvider(presentationTimeUs)
    val timeSec = (presentationTimeUs.coerceAtLeast(0L) / 1_000_000.0f)
    try {
      glProgram.use()
      glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
      glProgram.setFloatUniform("uChromatic", ColorGradeBounds.clampChromaticAberration(p.chromaticAberration))
      glProgram.setFloatUniform("uGlitch", ColorGradeBounds.clampGlitchIntensity(p.glitchIntensity))
      glProgram.setFloatUniform("uVignette", ColorGradeBounds.clampVignette(p.vignette))
      glProgram.setFloatUniform("uVignetteRadius", ColorGradeBounds.clampVignetteRadius(p.vignetteRadius))
      glProgram.setFloatUniform("uTimeSec", timeSec)
      glProgram.bindAttributesAndUniforms()
      GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
      GlUtil.checkGlError()
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("ChromaticGlitchShader", "drawFrame failed at ${presentationTimeUs}us", e) }
      throw VideoFrameProcessingException("ChromaticGlitch draw failed: ${e.message}", e, presentationTimeUs)
    }
  }

  override fun release() {
    super.release()
    try {
      glProgram.delete()
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("ChromaticGlitchShader", "Shader release failed", e) }
      throw VideoFrameProcessingException("ChromaticGlitch shader release failed: ${e.message}", e)
    }
  }

  companion object {
    private const val VERTEX_SHADER_GLSL = """
      #version 100
      attribute vec4 aFramePosition;
      varying vec2 vTexSamplingCoord;
      void main() {
        gl_Position = aFramePosition;
        vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
      }
    """

    private const val FRAGMENT_SHADER_GLSL = """
      #version 100
      precision mediump float;
      uniform sampler2D uTexSampler;
      uniform float uChromatic;
      uniform float uGlitch;
      uniform float uVignette;
      uniform float uVignetteRadius;
      uniform float uTimeSec;
      varying vec2 vTexSamplingCoord;

      float hash12(vec2 p) {
        return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
      }

      void main() {
        vec2 uv = vTexSamplingCoord;
        if (uGlitch > 0.005) {
          float slice = floor(uv.y * 26.0);
          float pulse = hash12(vec2(slice, floor(uTimeSec * 14.0)));
          if (pulse > 1.0 - (0.35 * uGlitch)) {
            float jitter = (hash12(vec2(slice + 5.0, floor(uTimeSec * 18.0))) - 0.5) * 0.075 * uGlitch;
            uv.x = fract(uv.x + jitter);
          }
        }

        float totalShift = uChromatic * 0.014 + uGlitch * 0.010;
        vec2 centerDir = (uv - vec2(0.5, 0.5)) * 1.3;
        vec2 caOffset = vec2(totalShift, 0.0) + centerDir * (uChromatic * 0.008);

        float r = texture2D(uTexSampler, clamp(uv + caOffset, 0.001, 0.999)).r;
        float g = texture2D(uTexSampler, clamp(uv, 0.001, 0.999)).g;
        float b = texture2D(uTexSampler, clamp(uv - caOffset, 0.001, 0.999)).b;
        float a = texture2D(uTexSampler, clamp(uv, 0.001, 0.999)).a;

        vec3 rgb = vec3(r, g, b);
        if (uGlitch > 0.005) {
          float scan = 1.0 - (0.14 * uGlitch * abs(sin(uv.y * 220.0 + uTimeSec * 20.0)));
          rgb *= scan;
        }
        if (uVignette > 0.005) {
          float dist = distance(uv, vec2(0.5, 0.5));
          float outer = clamp(uVignetteRadius + 0.25 - (0.14 * uVignette), 0.42, 1.25);
          float inner = clamp(uVignetteRadius * 0.38, 0.08, 0.55);
          float vig = smoothstep(outer, inner, dist);
          rgb *= mix(1.0, vig, uVignette * 0.88);
        }
        gl_FragColor = vec4(rgb, a);
      }
    """
  }
}

data class CinematicFinishParams(
  val filmGrain: Float = 0.0f,
  val highlightGlow: Float = 0.0f,
) {
  val isNoOp: Boolean
    get() = filmGrain <= 0.005f && highlightGlow <= 0.005f
}

/**
 * Chainable GPU effect combining Shader #2 (frame-animated organic film grain)
 * and Shader #3 (warm highlight glow / halation).
 */
@OptIn(UnstableApi::class)
class CinematicFinishGlEffect(
  private val permanentDynamic: Boolean = false,
  private val isStaticNoOp: Boolean? = null,
  private val paramsProvider: (presentationTimeUs: Long) -> CinematicFinishParams,
) : GlEffect {
  fun evaluateParams(presentationTimeUs: Long): CinematicFinishParams = paramsProvider(presentationTimeUs)

  override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
    CinematicFinishShaderProgram(useHdr = useHdr, paramsProvider = paramsProvider)

  override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
    when {
      permanentDynamic -> false
      isStaticNoOp != null -> isStaticNoOp
      else -> paramsProvider(0L).isNoOp
    }
}

@OptIn(UnstableApi::class)
private class CinematicFinishShaderProgram(
  useHdr: Boolean,
  private val paramsProvider: (presentationTimeUs: Long) -> CinematicFinishParams,
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity = */ 1) {

  private var width: Int = 540
  private var height: Int = 540

  private val glProgram: GlProgram =
    try {
      GlProgram(VERTEX_SHADER_GLSL, TurboShaderPrecisionConfig.resolveFragmentGlsl(FRAGMENT_SHADER_GLSL)).apply {
        setBufferAttribute(
          "aFramePosition",
          GlUtil.getNormalizedCoordinateBounds(),
          GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
        )
      }
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("CinematicFinishShader", "Shader init failed", e) }
      throw VideoFrameProcessingException("CinematicFinish shader init failed: ${e.message}", e)
    }

  override fun configure(inputWidth: Int, inputHeight: Int): Size {
    width = inputWidth.coerceAtLeast(2)
    height = inputHeight.coerceAtLeast(2)
    return Size(width, height)
  }

  override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
    val p = paramsProvider(presentationTimeUs)
    val timeSec = (presentationTimeUs.coerceAtLeast(0L) / 1_000_000.0f)
    try {
      glProgram.use()
      glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
      glProgram.setFloatsUniform("uTexelSize", floatArrayOf(1f / width.toFloat(), 1f / height.toFloat()))
      glProgram.setFloatUniform("uFilmGrain", ColorGradeBounds.clampFilmGrain(p.filmGrain))
      glProgram.setFloatUniform("uHighlightGlow", ColorGradeBounds.clampHighlightGlow(p.highlightGlow))
      glProgram.setFloatUniform("uTimeSec", timeSec)
      glProgram.bindAttributesAndUniforms()
      GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
      GlUtil.checkGlError()
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("CinematicFinishShader", "drawFrame failed at ${presentationTimeUs}us", e) }
      throw VideoFrameProcessingException("CinematicFinish draw failed: ${e.message}", e, presentationTimeUs)
    }
  }

  override fun release() {
    super.release()
    try {
      glProgram.delete()
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("CinematicFinishShader", "Shader release failed", e) }
      throw VideoFrameProcessingException("CinematicFinish shader release failed: ${e.message}", e)
    }
  }

  companion object {
    private const val VERTEX_SHADER_GLSL = """
      #version 100
      attribute vec4 aFramePosition;
      varying vec2 vTexSamplingCoord;
      void main() {
        gl_Position = aFramePosition;
        vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
      }
    """

    private const val FRAGMENT_SHADER_GLSL = """
      #version 100
      precision mediump float;
      uniform sampler2D uTexSampler;
      uniform vec2 uTexelSize;
      uniform float uFilmGrain;
      uniform float uHighlightGlow;
      uniform float uTimeSec;
      varying vec2 vTexSamplingCoord;

      float hash13(vec3 p3) {
        p3 = fract(p3 * 0.1031);
        p3 += dot(p3, p3.yzx + 33.33);
        return fract((p3.x + p3.y) * p3.z);
      }

      void main() {
        vec2 uv = vTexSamplingCoord;
        vec4 src = texture2D(uTexSampler, uv);
        vec3 rgb = src.rgb;

        if (uHighlightGlow > 0.005) {
          vec2 tap = uTexelSize * (4.0 + uHighlightGlow * 6.0);
          vec3 s1 = texture2D(uTexSampler, clamp(uv + vec2(tap.x, 0.0), 0.001, 0.999)).rgb;
          vec3 s2 = texture2D(uTexSampler, clamp(uv - vec2(tap.x, 0.0), 0.001, 0.999)).rgb;
          vec3 s3 = texture2D(uTexSampler, clamp(uv + vec2(0.0, tap.y), 0.001, 0.999)).rgb;
          vec3 s4 = texture2D(uTexSampler, clamp(uv - vec2(0.0, tap.y), 0.001, 0.999)).rgb;
          vec3 avg = (s1 + s2 + s3 + s4) * 0.25;
          float lum = dot(avg, vec3(0.2126, 0.7152, 0.0722));
          float bloomMask = smoothstep(0.62, 0.98, lum);
          vec3 halationTint = vec3(1.06, 0.96, 0.88);
          rgb = clamp(rgb + avg * halationTint * bloomMask * (uHighlightGlow * 0.65), 0.0, 1.0);
        }

        if (uFilmGrain > 0.005) {
          float frameTick = floor(uTimeSec * 24.0);
          float n1 = hash13(vec3(floor(uv / max(uTexelSize * 1.4, vec2(0.0005))), frameTick));
          float n2 = hash13(vec3(floor(uv / max(uTexelSize * 2.8, vec2(0.001))), frameTick + 17.0));
          float grain = ((n1 * 0.65 + n2 * 0.35) - 0.5) * 2.0;
          float luma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
          float midtoneWeight = 1.0 - pow(abs(luma - 0.5) * 2.0, 1.6) * 0.55;
          rgb = clamp(rgb + vec3(grain * uFilmGrain * 0.085 * midtoneWeight), 0.0, 1.0);
        }

        gl_FragColor = vec4(rgb, src.a);
      }
    """
  }
}

data class AdaptiveSharpenZoomBlurParams(
  val sharpen: Float = 0.0f,
  val radialBlur: Float = 0.0f,
) {
  val isNoOp: Boolean
    get() = sharpen <= 0.005f && radialBlur <= 0.005f
}

/**
 * Chainable GPU effect combining Shader #5 (adaptive Unsharp Mask sharpening)
 * and Shader #6 (radial zoom / motion blur).
 */
@OptIn(UnstableApi::class)
class AdaptiveSharpenZoomBlurGlEffect(
  private val permanentDynamic: Boolean = false,
  private val isStaticNoOp: Boolean? = null,
  private val paramsProvider: (presentationTimeUs: Long) -> AdaptiveSharpenZoomBlurParams,
) : GlEffect {
  fun evaluateParams(presentationTimeUs: Long): AdaptiveSharpenZoomBlurParams = paramsProvider(presentationTimeUs)

  override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
    AdaptiveSharpenZoomBlurShaderProgram(useHdr = useHdr, paramsProvider = paramsProvider)

  override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
    when {
      permanentDynamic -> false
      isStaticNoOp != null -> isStaticNoOp
      else -> paramsProvider(0L).isNoOp
    }
}

@OptIn(UnstableApi::class)
private class AdaptiveSharpenZoomBlurShaderProgram(
  useHdr: Boolean,
  private val paramsProvider: (presentationTimeUs: Long) -> AdaptiveSharpenZoomBlurParams,
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity = */ 1) {

  private var width: Int = 540
  private var height: Int = 540

  private val glProgram: GlProgram =
    try {
      GlProgram(VERTEX_SHADER_GLSL, TurboShaderPrecisionConfig.resolveFragmentGlsl(FRAGMENT_SHADER_GLSL)).apply {
        setBufferAttribute(
          "aFramePosition",
          GlUtil.getNormalizedCoordinateBounds(),
          GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
        )
      }
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("SharpenZoomShader", "Shader init failed", e) }
      throw VideoFrameProcessingException("AdaptiveSharpenZoomBlur shader init failed: ${e.message}", e)
    }

  override fun configure(inputWidth: Int, inputHeight: Int): Size {
    width = inputWidth.coerceAtLeast(2)
    height = inputHeight.coerceAtLeast(2)
    return Size(width, height)
  }

  override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
    val p = paramsProvider(presentationTimeUs)
    try {
      glProgram.use()
      glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
      glProgram.setFloatsUniform("uTexelSize", floatArrayOf(1f / width.toFloat(), 1f / height.toFloat()))
      glProgram.setFloatUniform("uSharpen", ColorGradeBounds.clampSharpen(p.sharpen))
      glProgram.setFloatUniform("uRadialBlur", ColorGradeBounds.clampRadialBlur(p.radialBlur))
      glProgram.bindAttributesAndUniforms()
      GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
      GlUtil.checkGlError()
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("SharpenZoomShader", "drawFrame failed at ${presentationTimeUs}us", e) }
      throw VideoFrameProcessingException("AdaptiveSharpenZoomBlur draw failed: ${e.message}", e, presentationTimeUs)
    }
  }

  override fun release() {
    super.release()
    try {
      glProgram.delete()
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("SharpenZoomShader", "Shader release failed", e) }
      throw VideoFrameProcessingException("AdaptiveSharpenZoomBlur shader release failed: ${e.message}", e)
    }
  }

  companion object {
    private const val VERTEX_SHADER_GLSL = """
      #version 100
      attribute vec4 aFramePosition;
      varying vec2 vTexSamplingCoord;
      void main() {
        gl_Position = aFramePosition;
        vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
      }
    """

    private const val FRAGMENT_SHADER_GLSL = """
      #version 100
      precision mediump float;
      uniform sampler2D uTexSampler;
      uniform vec2 uTexelSize;
      uniform float uSharpen;
      uniform float uRadialBlur;
      varying vec2 vTexSamplingCoord;

      void main() {
        vec2 uv = vTexSamplingCoord;
        vec4 center = texture2D(uTexSampler, uv);
        vec3 rgb = center.rgb;

        if (uSharpen > 0.005) {
          vec3 top = texture2D(uTexSampler, clamp(uv + vec2(0.0, uTexelSize.y), 0.001, 0.999)).rgb;
          vec3 bottom = texture2D(uTexSampler, clamp(uv - vec2(0.0, uTexelSize.y), 0.001, 0.999)).rgb;
          vec3 left = texture2D(uTexSampler, clamp(uv - vec2(uTexelSize.x, 0.0), 0.001, 0.999)).rgb;
          vec3 right = texture2D(uTexSampler, clamp(uv + vec2(uTexelSize.x, 0.0), 0.001, 0.999)).rgb;
          vec3 blurAvg = (top + bottom + left + right) * 0.25;
          vec3 detail = rgb - blurAvg;
          float localContrast = length(detail);
          float adaptiveGain = uSharpen * (1.25 / (1.0 + localContrast * 3.0));
          rgb = clamp(rgb + detail * adaptiveGain, 0.0, 1.0);
        }

        if (uRadialBlur > 0.005) {
          vec2 dir = uv - vec2(0.5, 0.5);
          float dist = length(dir);
          float strength = uRadialBlur * 0.045 * smoothstep(0.06, 0.72, dist);
          vec3 accum = rgb;
          accum += texture2D(uTexSampler, clamp(uv - dir * strength * 0.25, 0.001, 0.999)).rgb;
          accum += texture2D(uTexSampler, clamp(uv - dir * strength * 0.50, 0.001, 0.999)).rgb;
          accum += texture2D(uTexSampler, clamp(uv - dir * strength * 0.75, 0.001, 0.999)).rgb;
          accum += texture2D(uTexSampler, clamp(uv - dir * strength * 1.00, 0.001, 0.999)).rgb;
          accum += texture2D(uTexSampler, clamp(uv - dir * strength * 1.25, 0.001, 0.999)).rgb;
          rgb = accum / 6.0;
        }

        gl_FragColor = vec4(rgb, center.a);
      }
    """
  }
}

/**
 * Deterministic transition visual state shared across Compose preview standby and Media3 GL shaders.
 */
data class ClipTransitionVisualState(
  val type: TransitionType? = null,
  val alpha: Float = 1.0f,
  val flashColorWhiteFraction: Float = 0.0f,
  val slideOffsetXFraction: Float = 0.0f,
  val wipeVisibleFraction: Float = 1.0f,
  val wipeFromRight: Boolean = false,
  val slideOffsetYFraction: Float = 0.0f,
  val zoomFactor: Float = 1.0f,
) {
  val isActive: Boolean
    get() = type != null

  val isNoOp: Boolean
    get() =
      !isActive ||
        (
          alpha >= 0.999f &&
            abs(slideOffsetXFraction) <= 0.001f &&
            abs(slideOffsetYFraction) <= 0.001f &&
            abs(zoomFactor - 1.0f) <= 0.001f &&
            wipeVisibleFraction >= 0.999f
        )
}

object TransitionVisualMath {
  private fun smoothstep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
  }

  fun evaluate(
    transitionIn: ClipTransition?,
    transitionOut: ClipTransition?,
    offsetMs: Long,
    clipDurationMs: Long,
  ): ClipTransitionVisualState {
    val safeDuration = clipDurationMs.coerceAtLeast(1L)
    val safeOffset = offsetMs.coerceIn(0L, safeDuration)
    val rawInDur = transitionIn?.durationMs?.coerceAtLeast(0L) ?: 0L
    val rawOutDur = transitionOut?.durationMs?.coerceAtLeast(0L) ?: 0L
    val (effInDur, effOutDur) =
      if (rawInDur > 0L && rawOutDur > 0L && (rawInDur + rawOutDur) > safeDuration) {
        if (safeDuration <= 1L) {
          1L to 0L
        } else {
          val total = (rawInDur + rawOutDur).toDouble()
          val scaledIn = ((rawInDur.toDouble() / total) * safeDuration.toDouble()).roundToLong()
            .coerceIn(1L, safeDuration - 1L)
          val scaledOut = (safeDuration - scaledIn).coerceAtLeast(1L)
          scaledIn to scaledOut
        }
      } else {
        minOf(rawInDur, safeDuration) to minOf(rawOutDur, safeDuration)
      }

    if (transitionIn != null && effInDur > 0L && safeOffset < effInDur) {
      val dur = effInDur.coerceAtLeast(1L).toFloat()
      val t = smoothstep(safeOffset.toFloat() / dur)
      return when (transitionIn.type) {
        TransitionType.CROSS_DISSOLVE ->
          ClipTransitionVisualState(type = transitionIn.type, alpha = 0.25f + 0.75f * t)
        TransitionType.FADE_BLACK ->
          ClipTransitionVisualState(type = transitionIn.type, alpha = t, flashColorWhiteFraction = 0.0f)
        TransitionType.FADE_WHITE ->
          ClipTransitionVisualState(type = transitionIn.type, alpha = t, flashColorWhiteFraction = 1.0f)
        TransitionType.SLIDE_LEFT ->
          ClipTransitionVisualState(type = transitionIn.type, slideOffsetXFraction = 1.0f - t)
        TransitionType.SLIDE_RIGHT ->
          ClipTransitionVisualState(type = transitionIn.type, slideOffsetXFraction = -(1.0f - t))
        TransitionType.SLIDE_UP ->
          ClipTransitionVisualState(type = transitionIn.type, slideOffsetYFraction = 1.0f - t)
        TransitionType.SLIDE_DOWN ->
          ClipTransitionVisualState(type = transitionIn.type, slideOffsetYFraction = -(1.0f - t))
        TransitionType.ZOOM_IN ->
          ClipTransitionVisualState(type = transitionIn.type, alpha = 0.25f + 0.75f * t, zoomFactor = 0.72f + 0.28f * t)
        TransitionType.ZOOM_OUT ->
          ClipTransitionVisualState(type = transitionIn.type, alpha = 0.25f + 0.75f * t, zoomFactor = 1.35f - 0.35f * t)
        TransitionType.WIPE_LEFT ->
          ClipTransitionVisualState(type = transitionIn.type, wipeVisibleFraction = t, wipeFromRight = false)
        TransitionType.WIPE_RIGHT ->
          ClipTransitionVisualState(type = transitionIn.type, wipeVisibleFraction = t, wipeFromRight = true)
      }
    }

    if (transitionOut != null && effOutDur > 0L) {
      val durLong = effOutDur.coerceAtLeast(1L)
      val outStart = (safeDuration - durLong).coerceAtLeast(0L)
      if (safeOffset >= outStart) {
        val elapsedOut = (safeOffset - outStart).toFloat() / durLong.toFloat()
        val t = smoothstep(elapsedOut)
        return when (transitionOut.type) {
          TransitionType.CROSS_DISSOLVE ->
            ClipTransitionVisualState(type = transitionOut.type, alpha = 1.0f - 0.75f * t)
          TransitionType.FADE_BLACK ->
            ClipTransitionVisualState(type = transitionOut.type, alpha = 1.0f - t, flashColorWhiteFraction = 0.0f)
          TransitionType.FADE_WHITE ->
            ClipTransitionVisualState(type = transitionOut.type, alpha = 1.0f - t, flashColorWhiteFraction = 1.0f)
          TransitionType.SLIDE_LEFT ->
            ClipTransitionVisualState(type = transitionOut.type, slideOffsetXFraction = -t)
          TransitionType.SLIDE_RIGHT ->
            ClipTransitionVisualState(type = transitionOut.type, slideOffsetXFraction = t)
          TransitionType.SLIDE_UP ->
            ClipTransitionVisualState(type = transitionOut.type, slideOffsetYFraction = -t)
          TransitionType.SLIDE_DOWN ->
            ClipTransitionVisualState(type = transitionOut.type, slideOffsetYFraction = t)
          TransitionType.ZOOM_IN ->
            ClipTransitionVisualState(type = transitionOut.type, alpha = 1.0f - 0.75f * t, zoomFactor = 1.0f + 0.35f * t)
          TransitionType.ZOOM_OUT ->
            ClipTransitionVisualState(type = transitionOut.type, alpha = 1.0f - 0.75f * t, zoomFactor = 1.0f - 0.28f * t)
          TransitionType.WIPE_LEFT ->
            ClipTransitionVisualState(type = transitionOut.type, wipeVisibleFraction = 1.0f - t, wipeFromRight = true)
          TransitionType.WIPE_RIGHT ->
            ClipTransitionVisualState(type = transitionOut.type, wipeVisibleFraction = 1.0f - t, wipeFromRight = false)
        }
      }
    }

    return ClipTransitionVisualState()
  }
}

@OptIn(UnstableApi::class)
class ClipTransitionGlEffect(
  private val permanentDynamic: Boolean = false,
  private val isStaticNoOp: Boolean? = null,
  private val stateProvider: (presentationTimeUs: Long) -> ClipTransitionVisualState,
) : GlEffect {
  fun evaluateState(presentationTimeUs: Long): ClipTransitionVisualState =
    stateProvider(presentationTimeUs)

  override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
    ClipTransitionShaderProgram(useHdr = useHdr, stateProvider = stateProvider)

  override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
    when {
      permanentDynamic -> false
      isStaticNoOp != null -> isStaticNoOp
      else -> stateProvider(0L).isNoOp
    }
}

@OptIn(UnstableApi::class)
private class ClipTransitionShaderProgram(
  useHdr: Boolean,
  private val stateProvider: (presentationTimeUs: Long) -> ClipTransitionVisualState,
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity = */ 1) {

  private var width: Int = 540
  private var height: Int = 540

  private val glProgram: GlProgram =
    try {
      GlProgram(VERTEX_SHADER_GLSL, TurboShaderPrecisionConfig.resolveFragmentGlsl(FRAGMENT_SHADER_GLSL)).apply {
        setBufferAttribute(
          "aFramePosition",
          GlUtil.getNormalizedCoordinateBounds(),
          GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
        )
      }
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("ClipTransitionShader", "Shader init failed", e) }
      throw VideoFrameProcessingException("ClipTransition shader init failed: ${e.message}", e)
    }

  override fun configure(inputWidth: Int, inputHeight: Int): Size {
    width = inputWidth.coerceAtLeast(2)
    height = inputHeight.coerceAtLeast(2)
    return Size(width, height)
  }

  override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
    val st = stateProvider(presentationTimeUs)
    try {
      glProgram.use()
      glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
      glProgram.setFloatUniform("uAlpha", ColorGradeBounds.clampFinite(st.alpha, 0f, 1f, 1f))
      glProgram.setFloatUniform("uFlashWhite", ColorGradeBounds.clampFinite(st.flashColorWhiteFraction, 0f, 1f, 0f))
      glProgram.setFloatUniform("uSlideX", ColorGradeBounds.clampFinite(st.slideOffsetXFraction, -1f, 1f, 0f))
      glProgram.setFloatUniform("uSlideY", ColorGradeBounds.clampFinite(st.slideOffsetYFraction, -1f, 1f, 0f))
      glProgram.setFloatUniform("uZoomFactor", ColorGradeBounds.clampFinite(st.zoomFactor, 0.25f, 3.0f, 1.0f))
      glProgram.setFloatUniform("uWipeVisible", ColorGradeBounds.clampFinite(st.wipeVisibleFraction, 0f, 1f, 1f))
      glProgram.setIntUniform("uWipeFromRight", if (st.wipeFromRight) 1 else 0)
      glProgram.bindAttributesAndUniforms()
      GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
      GlUtil.checkGlError()
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("ClipTransitionShader", "drawFrame failed at ${presentationTimeUs}us", e) }
      throw VideoFrameProcessingException("ClipTransition draw failed: ${e.message}", e, presentationTimeUs)
    }
  }

  override fun release() {
    super.release()
    try {
      glProgram.delete()
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("ClipTransitionShader", "Shader release failed", e) }
      throw VideoFrameProcessingException("ClipTransition shader release failed: ${e.message}", e)
    }
  }

  companion object {
    private const val VERTEX_SHADER_GLSL = """
      #version 100
      attribute vec4 aFramePosition;
      varying vec2 vTexSamplingCoord;
      void main() {
        gl_Position = aFramePosition;
        vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
      }
    """

    private const val FRAGMENT_SHADER_GLSL = """
      #version 100
      precision mediump float;
      uniform sampler2D uTexSampler;
      uniform float uAlpha;
      uniform float uFlashWhite;
      uniform float uSlideX;
      uniform float uSlideY;
      uniform float uZoomFactor;
      uniform float uWipeVisible;
      uniform int uWipeFromRight;
      varying vec2 vTexSamplingCoord;

      void main() {
        vec2 zoomedUv = (vTexSamplingCoord - vec2(0.5, 0.5)) / max(uZoomFactor, 0.25) + vec2(0.5, 0.5);
        vec2 shiftedUv = vec2(zoomedUv.x - uSlideX, zoomedUv.y - uSlideY);
        if (shiftedUv.x < 0.0 || shiftedUv.x > 1.0 || shiftedUv.y < 0.0 || shiftedUv.y > 1.0) {
          gl_FragColor = vec4(vec3(uFlashWhite), 1.0);
          return;
        }
        float wipeMask = 1.0;
        if (uWipeVisible < 0.999) {
          if (uWipeFromRight == 1) {
            wipeMask = smoothstep(1.0 - uWipeVisible - 0.015, 1.0 - uWipeVisible + 0.015, shiftedUv.x);
          } else {
            wipeMask = 1.0 - smoothstep(uWipeVisible - 0.015, uWipeVisible + 0.015, shiftedUv.x);
          }
        }
        vec4 src = texture2D(uTexSampler, clamp(shiftedUv, 0.001, 0.999));
        vec3 bg = vec3(uFlashWhite);
        vec3 mixed = mix(bg, src.rgb, clamp(uAlpha * wipeMask, 0.0, 1.0));
        gl_FragColor = vec4(mixed, src.a);
      }
    """
  }
}

/**
 * Shared deterministic Media3 visual-effect pipeline used by both [CompositionCompiler]
 * (final export / 540p proxy compilation) and [com.example.core.media.playback.PreviewPlayerController]
 * (real-time preview playback) to guarantee preview/render parity.
 *
 * Processing order is strictly:
 * 1. Crop (when active on clip)
 * 2. Geometric Transform ([MatrixTransformation] / [ScaleAndRotateTransformation] with OpenGL NDC +Y alignment)
 * 3. Unified Color Grading, 3D LUTs, Whites/Blacks/Vibrance, Lift/Gamma/Gain & Opacity via [DynamicLiveColorGradingGlEffect]
 * 4. Selective Optical Depth / Lens Blur (when active or rack-focus keyframed)
 * 5. Cut Transitions (when active)
 * 6. Chromatic Aberration, Glitch & Vignette (when active)
 */
@OptIn(UnstableApi::class)
object KeyframeMedia3Effects {

  const val MIN_EVEN_DIMENSION_PX = 16
  const val MAX_RENDER_DIMENSION_PX = 4096
  const val MIN_CROP_NDC_SPAN = 0.05f

  data class ValidatedCropNdc(
    val left: Float,
    val right: Float,
    val bottom: Float,
    val top: Float,
  ) {
    init {
      require(left.isFinite() && right.isFinite() && bottom.isFinite() && top.isFinite()) {
        "Crop NDC coordinates must be finite"
      }
      require(left >= -1.0f && right <= 1.0f && right > left) {
        "Invalid horizontal Crop NDC range [$left, $right]"
      }
      require(bottom >= -1.0f && top <= 1.0f && top > bottom) {
        "Invalid vertical Crop NDC range [$bottom, $top]"
      }
    }
  }

  /**
   * Aligns any pixel dimension (720p, 1080p, proxy heights, overlay bitmaps) to a safe positive
   * even integer (`% 2 == 0`) for Media3 GL FBOs and H.264/HEVC YUV420 hardware encoders.
   */
  @JvmOverloads
  fun alignEvenDimension(
    value: Int,
    minSize: Int = MIN_EVEN_DIMENSION_PX,
    maxSize: Int = MAX_RENDER_DIMENSION_PX,
  ): Int {
    val safeMinRaw = minSize.coerceAtLeast(2)
    val safeMin = if (safeMinRaw % 2 == 0) safeMinRaw else safeMinRaw + 1
    val safeMaxRaw = maxSize.coerceAtLeast(safeMin)
    val safeMax = if (safeMaxRaw % 2 == 0) safeMaxRaw else (safeMaxRaw - 1).coerceAtLeast(safeMin)
    val clamped = value.coerceIn(safeMin, safeMax)
    return if (clamped % 2 == 0) clamped else (clamped - 1).coerceAtLeast(safeMin)
  }

  @JvmOverloads
  fun sanitizeRenderDimensions(
    width: Int,
    height: Int,
    minSize: Int = MIN_EVEN_DIMENSION_PX,
  ): Pair<Int, Int> = alignEvenDimension(width, minSize) to alignEvenDimension(height, minSize)

  fun sanitizeFps(fps: Int): Int = fps.coerceIn(1, 120)

  private fun snapEvenCropPixels(
    startNorm: Float,
    endNorm: Float,
    totalPx: Int,
  ): Pair<Int, Int> {
    val maxEvenTotal = if (totalPx % 2 == 0) totalPx else (totalPx - 1).coerceAtLeast(2)
    val minSpanPx = minOf(MIN_EVEN_DIMENSION_PX, maxEvenTotal).coerceAtLeast(2)
    var startPx = (startNorm * totalPx).roundToInt().coerceIn(0, (totalPx - minSpanPx).coerceAtLeast(0))
    var endPx = (endNorm * totalPx).roundToInt().coerceIn((startPx + minSpanPx).coerceAtMost(totalPx), totalPx)
    var spanPx = endPx - startPx
    if (spanPx % 2 != 0) {
      if (endPx + 1 <= totalPx) {
        endPx += 1
      } else if (startPx - 1 >= 0) {
        startPx -= 1
      } else if (spanPx - 1 >= 2) {
        endPx -= 1
      }
      spanPx = endPx - startPx
    }
    if (spanPx < 2) {
      startPx = 0
      endPx = maxEvenTotal
    }
    return startPx to endPx
  }

  /**
   * Scales an optical bokeh radius calibrated at 540p preview resolution to any render height
   * (e.g. 540p proxy -> `1.0x`, 1080p export -> `2.0x`) for exact preview/export parity.
   */
  fun resolveDepthBlurRadiusForHeight(
    baseRadiusPx540p: Float,
    blurStrength: Float,
    frameHeight: Int,
  ): Float {
    val safeRadius = ColorGradeBounds.clampDepthBlurRadius(baseRadiusPx540p)
    val safeStrength = ColorGradeBounds.clampDepthBlur(blurStrength)
    val heightScale = frameHeight.coerceAtLeast(1).toFloat() / 540.0f
    return (safeRadius * safeStrength * heightScale).coerceIn(0f, 96f)
  }

  /**
   * Maps a frame timestamp `presentationTimeUs` (in clip-source time starting at `0`)
   * onto the clip's timeline-relative keyframe offset in milliseconds, accounting for [speed].
   */
  fun presentationTimeUsToClipOffsetMs(
    presentationTimeUs: Long,
    clipDurationMs: Long,
    speed: Float = 1.0f,
    sourceSpanMs: Long = 0L,
    speedCurve: List<SpeedCurvePoint> = emptyList(),
  ): Long {
    val safeSpeed = ColorGradeBounds.clampFinite(speed, 0.25f, 4.0f, 1.0f)
    val sourceElapsedMs = presentationTimeUs.coerceAtLeast(0L).toDouble() / 1_000.0
    val clipOffsetMs =
      if (SpeedCurveEngine.hasVariableCurve(speedCurve) && sourceSpanMs > 0L) {
        SpeedCurveEngine.sourceOffsetMsToTimelineMsDouble(
          sourceOffsetMs = sourceElapsedMs,
          sourceSpanMs = sourceSpanMs,
          baseSpeed = safeSpeed,
          speedCurve = speedCurve,
        ).roundToLong()
      } else {
        (sourceElapsedMs / safeSpeed.toDouble()).roundToLong()
      }
    return clipOffsetMs.coerceIn(0L, clipDurationMs.coerceAtLeast(0L))
  }

  /**
   * Evaluates a [TimelineClip] deterministically at [presentationTimeUs] inside the clip.
   */
  fun evaluateClipAtPresentationUs(
    clip: TimelineClip,
    presentationTimeUs: Long,
  ): EvaluatedClipProperties {
    val offsetMs =
      presentationTimeUsToClipOffsetMs(
        presentationTimeUs = presentationTimeUs,
        clipDurationMs = clip.durationMs,
        speed = clip.speed,
        sourceSpanMs = clip.sourceSpanMs,
        speedCurve = clip.speedCurve,
      )
    return clip.evaluatePropertiesAt(offsetMs)
  }

  fun evaluateTransitionAtPresentationUs(
    clip: TimelineClip,
    presentationTimeUs: Long,
  ): ClipTransitionVisualState {
    val cfg = clip.videoConfig ?: return ClipTransitionVisualState()
    if (cfg.transitionIn == null && cfg.transitionOut == null) return ClipTransitionVisualState()
    val offsetMs =
      presentationTimeUsToClipOffsetMs(
        presentationTimeUs = presentationTimeUs,
        clipDurationMs = clip.durationMs,
        speed = clip.speed,
        sourceSpanMs = clip.sourceSpanMs,
        speedCurve = clip.speedCurve,
      )
    return TransitionVisualMath.evaluate(
      transitionIn = cfg.transitionIn,
      transitionOut = cfg.transitionOut,
      offsetMs = offsetMs,
      clipDurationMs = clip.durationMs,
    )
  }

  /**
   * Computes validated OpenGL NDC `[-1f, 1f]` crop coordinates (`+Y` up) from top-left normalized
   * `[0..1]` bounds, optionally snapping to even pixel dimensions when [sourceWidth] and
   * [sourceHeight] are known so Media3 FBOs and downstream shaders stay even-aligned.
   */
  @JvmOverloads
  fun computeSafeCropNdc(
    videoCfg: VideoClipConfig?,
    sourceWidth: Int? = null,
    sourceHeight: Int? = null,
  ): ValidatedCropNdc? {
    if (videoCfg == null || !videoCfg.hasCrop) return null
    val safeLeft = ColorGradeBounds.clampCropLeft(videoCfg.cropLeft)
    val safeTop = ColorGradeBounds.clampCropTop(videoCfg.cropTop)
    val safeRight = ColorGradeBounds.clampCropRight(videoCfg.cropRight, safeLeft)
    val safeBottom = ColorGradeBounds.clampCropBottom(videoCfg.cropBottom, safeTop)

    return if (sourceWidth != null && sourceWidth >= 2 && sourceHeight != null && sourceHeight >= 2) {
      val (leftPx, rightPx) = snapEvenCropPixels(safeLeft, safeRight, sourceWidth)
      val (topPx, bottomPx) = snapEvenCropPixels(safeTop, safeBottom, sourceHeight)
      val ndcLeft =
        ((leftPx.toFloat() / sourceWidth.toFloat()) * 2.0f - 1.0f)
          .coerceIn(-1.0f, 1.0f - MIN_CROP_NDC_SPAN)
      val ndcRight =
        ((rightPx.toFloat() / sourceWidth.toFloat()) * 2.0f - 1.0f)
          .coerceIn(ndcLeft + MIN_CROP_NDC_SPAN, 1.0f)
      val ndcTop =
        (1.0f - (topPx.toFloat() / sourceHeight.toFloat()) * 2.0f)
          .coerceIn(-1.0f + MIN_CROP_NDC_SPAN, 1.0f)
      val ndcBottom =
        (1.0f - (bottomPx.toFloat() / sourceHeight.toFloat()) * 2.0f)
          .coerceIn(-1.0f, ndcTop - MIN_CROP_NDC_SPAN)
      ValidatedCropNdc(left = ndcLeft, right = ndcRight, bottom = ndcBottom, top = ndcTop)
    } else {
      val ndcLeft = (safeLeft * 2.0f - 1.0f).coerceIn(-1.0f, 0.9f)
      val ndcRight = (safeRight * 2.0f - 1.0f).coerceIn((ndcLeft + MIN_CROP_NDC_SPAN).coerceAtMost(1.0f), 1.0f)
      val ndcTop = (1.0f - safeTop * 2.0f).coerceIn(-0.9f, 1.0f)
      val ndcBottom = (1.0f - safeBottom * 2.0f).coerceIn(-1.0f, (ndcTop - MIN_CROP_NDC_SPAN).coerceAtLeast(-1.0f))
      ValidatedCropNdc(left = ndcLeft, right = ndcRight, bottom = ndcBottom, top = ndcTop)
    }
  }

  /**
   * Maps top-left UI normalized crop bounds `[0..1]` onto Media3 OpenGL NDC `[-1, 1]`
   * where `+Y` points upward. Returns `null` when [videoCfg] has no active crop.
   */
  @JvmOverloads
  fun buildCropEffect(
    videoCfg: VideoClipConfig?,
    sourceWidth: Int? = null,
    sourceHeight: Int? = null,
  ): Crop? {
    val ndc = computeSafeCropNdc(videoCfg, sourceWidth, sourceHeight) ?: return null
    return Crop(ndc.left, ndc.right, ndc.bottom, ndc.top)
  }

  /**
   * Builds the deterministic Android 2D transform [Matrix] matching preview and final export.
   * Negates `offsetY` because Media3's OpenGL NDC has `+Y` pointing upward while UI/overlays
   * define `+offsetY` downward.
   */
  fun buildTransformMatrix(evaluated: EvaluatedClipProperties): Matrix =
    Matrix().apply {
      val safeRotation =
        if (evaluated.rotationDegrees.isFinite()) (evaluated.rotationDegrees % 360.0f) else 0.0f
      val safeScale = ColorGradeBounds.clampFinite(evaluated.scale, 0.1f, 4.0f, 1.0f)
      val safeOffsetX = ColorGradeBounds.clampFinite(evaluated.offsetX, -1.5f, 1.5f, 0.0f)
      val safeOffsetY = ColorGradeBounds.clampFinite(evaluated.offsetY, -1.5f, 1.5f, 0.0f)
      if (abs(safeRotation) > 0.0001f) {
        postRotate(safeRotation)
      }
      if (abs(safeScale - 1.0f) > 0.0001f) {
        postScale(safeScale, safeScale)
      }
      if (abs(safeOffsetX) > 0.0001f || abs(safeOffsetY) > 0.0001f) {
        postTranslate(safeOffsetX, -safeOffsetY)
      }
    }

  /**
   * Builds per-clip Media3 GL [Effect]s for a single [clip] (used directly per [androidx.media3.transformer.EditedMediaItem]).
   */
  @JvmOverloads
  fun buildEffectsForClip(
    clip: TimelineClip,
    adjustment: AdjustmentClipConfig?,
    customLutPresets: List<LutPreset> = BuiltInLutPresets.registeredCustomPresets(),
    sourceWidth: Int? = null,
    sourceHeight: Int? = null,
    suppressTransitionIn: Boolean = false,
    suppressTransitionOut: Boolean = false,
  ): List<Effect> {
    val effectiveTransitionIn =
      if (suppressTransitionIn) null else clip.videoConfig?.transitionIn
    val effectiveTransitionOut =
      if (suppressTransitionOut) null else clip.videoConfig?.transitionOut
    val hasActiveTransition = effectiveTransitionIn != null || effectiveTransitionOut != null
    val evalClip =
      if (suppressTransitionIn || suppressTransitionOut) {
        clip.copy(
          videoConfig =
            clip.videoConfig?.copy(
              transitionIn = effectiveTransitionIn,
              transitionOut = effectiveTransitionOut,
            ),
        )
      } else {
        clip
      }
    return buildEffectsWithEvaluator(
      videoCfg = evalClip.videoConfig,
      adjustment = adjustment,
      customLutPresets = customLutPresets,
      sourceWidth = sourceWidth,
      sourceHeight = sourceHeight,
      hasTransitionOverride = hasActiveTransition,
      transitionEvaluator =
        if (hasActiveTransition) {
          { presentationTimeUs -> evaluateTransitionAtPresentationUs(evalClip, presentationTimeUs) }
        } else {
          null
        },
      evaluator = { presentationTimeUs ->
        evaluateClipAtPresentationUs(clip, presentationTimeUs)
      },
    )
  }

  /**
   * Builds Media3 GL [Effect]s given a [videoCfg], optional [adjustment], and custom
   * timestamp [evaluator] in strict deterministic order:
   * Crop -> Transform -> Unified Color/LUT/Opacity -> Depth Blur (if active) -> Transition (if active) -> Chromatic/Glitch/Vignette (if active).
   */
  @JvmOverloads
  fun buildEffectsWithEvaluator(
    videoCfg: VideoClipConfig?,
    adjustment: AdjustmentClipConfig?,
    hasKeyframesOverride: Boolean? = null,
    hasAnimatedOpacityOverride: Boolean? = null,
    customLutPresets: List<LutPreset> = BuiltInLutPresets.registeredCustomPresets(),
    hasTransitionOverride: Boolean? = null,
    transitionEvaluator: ((presentationTimeUs: Long) -> ClipTransitionVisualState)? = null,
    sourceWidth: Int? = null,
    sourceHeight: Int? = null,
    evaluator: (presentationTimeUs: Long) -> EvaluatedClipProperties,
  ): List<Effect> {
    val effects = mutableListOf<Effect>()
    val pipeline =
      ColorGradingEngine.buildPipeline(
        videoCfg = videoCfg,
        adjustmentCfg = adjustment,
        customPresets = customLutPresets,
      )

    // 0. Crop & Geometric transform
    var shouldEmitAnimatedOpacity = false
    videoCfg?.let { cfg ->
      buildCropEffect(cfg, sourceWidth, sourceHeight)?.let { effects.add(it) }

      val safeOffsetX = ColorGradeBounds.clampFinite(cfg.offsetX, -1.5f, 1.5f, 0.0f)
      val safeOffsetY = ColorGradeBounds.clampFinite(cfg.offsetY, -1.5f, 1.5f, 0.0f)
      val safeScale = ColorGradeBounds.clampFinite(cfg.scale, 0.1f, 4.0f, 1.0f)
      val safeRotation = if (cfg.rotationDegrees.isFinite()) (cfg.rotationDegrees % 360.0f) else 0.0f

      val hasKeyframes = hasKeyframesOverride ?: cfg.keyframes.isNotEmpty()
      val hasTranslation = abs(safeOffsetX) > 0.0001f || abs(safeOffsetY) > 0.0001f
      val hasScaleOrRotate = abs(safeScale - 1.0f) > 0.0001f || abs(safeRotation) > 0.0001f

      if (hasKeyframes || hasTranslation) {
        effects.add(
          MatrixTransformation { presentationTimeUs ->
            buildTransformMatrix(evaluator(presentationTimeUs))
          },
        )
      } else if (hasScaleOrRotate) {
        effects.add(
          ScaleAndRotateTransformation.Builder()
            .setScale(safeScale, safeScale)
            .setRotationDegrees(safeRotation)
            .build(),
        )
      }

      val safeOpacity = ColorGradeBounds.clampFinite(cfg.opacity, 0.0f, 1.0f, 1.0f)
      shouldEmitAnimatedOpacity =
        hasAnimatedOpacityOverride
          ?: (safeOpacity < 0.999f || cfg.keyframes.any {
            ColorGradeBounds.clampFinite(it.opacity, 0.0f, 1.0f, 1.0f) < 0.999f
          })
    }

    // 1..3. Unified Clip + Adjustment Color Grading, LUTs & Continuous Opacity
    val clipStageUniforms =
      if (videoCfg != null) {
        buildDynamicColorStageUniforms(
          baseStage = pipeline.clipBaseStage,
          lutStage = pipeline.clipLutStage,
          lutLookup = { LutPresetTextureCache.getOrBuild(it) },
        )
      } else {
        DynamicLiveColorStageUniforms()
      }
    val adjStageUniforms =
      if (pipeline.adjustmentBaseStage != null || pipeline.adjustmentLutStage != null) {
        buildDynamicColorStageUniforms(
          baseStage = pipeline.adjustmentBaseStage,
          lutStage = pipeline.adjustmentLutStage,
          lutLookup = { LutPresetTextureCache.getOrBuild(it) },
        )
      } else {
        null
      }
    val hasColorKeyframes =
      videoCfg?.keyframes?.any {
        it.temperature != null || it.tint != null || it.sCurveContrast != null
      } == true
    val hasColorGrading =
      !clipStageUniforms.isIdentity ||
        (adjStageUniforms != null && !adjStageUniforms.isIdentity) ||
        hasColorKeyframes

    if (hasColorGrading || shouldEmitAnimatedOpacity) {
      effects.add(
        DynamicLiveColorGradingGlEffect(
          permanentDynamic = false,
          isStaticNoOp = false,
        ) { presentationTimeUs ->
          val evaluated =
            if (shouldEmitAnimatedOpacity || hasColorKeyframes) evaluator(presentationTimeUs) else null
          val frameOpacity =
            if (shouldEmitAnimatedOpacity && evaluated != null) evaluated.opacity else 1.0f
          val resolvedClipStage =
            if (hasColorKeyframes && evaluated != null) {
              clipStageUniforms.copy(
                temperature = ColorGradeBounds.clampTemperature(evaluated.temperature),
                tint = ColorGradeBounds.clampTint(evaluated.tint),
                sCurveContrast = ColorGradeBounds.clampSCurveContrast(evaluated.sCurveContrast),
              )
            } else {
              clipStageUniforms
            }
          DynamicLiveColorFrameState(
            bypass = false,
            opacity = frameOpacity,
            clipStage = resolvedClipStage,
            adjustmentStage = adjStageUniforms,
          )
        },
      )
    }

    // 4. Selective Optical Depth / Lens Blur (emitted only when enabled or keyframed)
    val adjDepth = pipeline.adjustmentBaseStage?.depthBlur ?: 0f
    val hasDepth =
      pipeline.combinedGrade.depthBlur > 0.005f ||
        (videoCfg?.keyframes?.any { (it.depthBlur ?: 0f) > 0.005f } == true)
    if (hasDepth) {
      val adjStage = pipeline.adjustmentBaseStage
      val useAdjOverlay = adjDepth > 0.005f && adjStage != null
      val staticRadius =
        if (useAdjOverlay) adjStage.depthBlurRadius
        else videoCfg?.depthBlurRadius ?: ColorGradeBounds.DEFAULT_DEPTH_BLUR_RADIUS
      val staticFeather =
        if (useAdjOverlay) adjStage.depthBlurFeather
        else videoCfg?.depthBlurFeather ?: ColorGradeBounds.DEFAULT_DEPTH_BLUR_FEATHER
      val staticMode =
        if (useAdjOverlay) adjStage.depthBlurMode
        else videoCfg?.depthBlurMode ?: DepthBlurMaskMode.RADIAL

      effects.add(
        SelectiveDepthBlurEffect(
          permanentDynamic = false,
          isStaticNoOp = false,
        ) { presentationTimeUs ->
          val evaluated = evaluator(presentationTimeUs)
          val totalStrength = (evaluated.depthBlur + adjDepth).coerceIn(0f, 1f)
          val fx = if (useAdjOverlay) adjStage.depthFocusX else evaluated.depthFocusX
          val fy = if (useAdjOverlay) adjStage.depthFocusY else evaluated.depthFocusY
          val range = if (useAdjOverlay) adjStage.depthFocusRange else evaluated.depthFocusRange
          SelectiveDepthBlurParams(
            strength = totalStrength,
            radiusPx540p = staticRadius,
            feather = staticFeather,
            mode = staticMode,
            focusX = fx,
            focusY = fy,
            focusRange = range,
          )
        },
      )
    }

    // 5. Cut transitions (emitted strictly when transitionIn or transitionOut is configured)
    val hasTransitions =
      hasTransitionOverride ?: (videoCfg?.transitionIn != null || videoCfg?.transitionOut != null)
    if (hasTransitions && transitionEvaluator != null) {
      effects.add(
        ClipTransitionGlEffect(
          permanentDynamic = false,
          isStaticNoOp = false,
          stateProvider = transitionEvaluator,
        ),
      )
    }

    // 6..8. Data-driven Shader Chain Passes from BuiltInEffectCatalog.SHADER_SPECS
    val activeShaderSpecs = resolveActiveShaderSpecs(videoCfg, adjustment, customLutPresets)

    // 6. Adaptive Sharpen & Radial Zoom Blur (emitted strictly when active or keyframed)
    val adjSharpen = pipeline.adjustmentBaseStage?.sharpen ?: 0f
    val adjRadialBlur = pipeline.adjustmentBaseStage?.radialBlur ?: 0f
    val needSharpenZoom =
      activeShaderSpecs.any {
        it.type == ShaderEffectType.ADAPTIVE_SHARPEN || it.type == ShaderEffectType.RADIAL_ZOOM_BLUR
      }
    if (needSharpenZoom) {
      effects.add(
        AdaptiveSharpenZoomBlurGlEffect(
          permanentDynamic = false,
          isStaticNoOp = false,
        ) { presentationTimeUs ->
          val evaluated = evaluator(presentationTimeUs)
          AdaptiveSharpenZoomBlurParams(
            sharpen = ColorGradeBounds.clampSharpen(evaluated.sharpen + adjSharpen),
            radialBlur = ColorGradeBounds.clampRadialBlur(evaluated.radialBlur + adjRadialBlur),
          )
        },
      )
    }

    // 7. Chromatic aberration, Glitch, and explicit Vignette shader pass
    val adjCa = pipeline.adjustmentBaseStage?.chromaticAberration ?: 0f
    val adjGlitch = pipeline.adjustmentBaseStage?.glitchIntensity ?: 0f
    val adjVignette = pipeline.adjustmentBaseStage?.vignette ?: 0f
    val adjVigRadius = pipeline.adjustmentBaseStage?.vignetteRadius
    val ca = pipeline.combinedGrade.chromaticAberration
    val glitch = pipeline.combinedGrade.glitchIntensity
    val explicitVignette =
      (videoCfg?.vignette ?: 0f) + (adjustment?.let { it.vignette * it.blendOpacity } ?: 0f)
    val hasChromaticKeyframes =
      videoCfg?.keyframes?.any {
        (it.chromaticAberration ?: 0f) > 0.005f ||
          (it.glitchIntensity ?: 0f) > 0.005f ||
          (it.vignette ?: 0f) > 0.005f ||
          it.vignetteRadius != null
      } == true
    val needChromaticGlitchVignette =
      activeShaderSpecs.any {
        it.type == ShaderEffectType.CHROMATIC_ABERRATION ||
          it.type == ShaderEffectType.DIGITAL_GLITCH_RGB ||
          it.type == ShaderEffectType.CINEMATIC_VIGNETTE
      }
    if (needChromaticGlitchVignette) {
      val lutVignetteFloor =
        (
          (pipeline.clipLutStage.takeIf { it.hasLutApplication }?.let { (it.activeLut?.vignette ?: 0f) * it.lutStrength } ?: 0f) +
            (pipeline.adjustmentLutStage?.takeIf { it.hasLutApplication }?.let { (it.activeLut?.vignette ?: 0f) * it.lutStrength } ?: 0f)
        ).coerceAtLeast(0f)
      effects.add(
        ChromaticGlitchGlEffect(
          permanentDynamic = false,
          isStaticNoOp = false,
        ) { presentationTimeUs ->
          if (hasChromaticKeyframes) {
            val evaluated = evaluator(presentationTimeUs)
            ChromaticGlitchParams(
              chromaticAberration = ColorGradeBounds.clampChromaticAberration(evaluated.chromaticAberration + adjCa),
              glitchIntensity = ColorGradeBounds.clampGlitchIntensity(evaluated.glitchIntensity + adjGlitch),
              vignette = ColorGradeBounds.clampVignette((evaluated.vignette + adjVignette).coerceAtLeast(lutVignetteFloor)),
              vignetteRadius = ColorGradeBounds.clampVignetteRadius(adjVigRadius ?: evaluated.vignetteRadius),
            )
          } else {
            val vignette = pipeline.combinedGrade.vignette.coerceAtLeast(explicitVignette)
            ChromaticGlitchParams(
              chromaticAberration = ca,
              glitchIntensity = glitch,
              vignette = vignette,
              vignetteRadius = ColorGradeBounds.clampVignetteRadius(adjVigRadius ?: pipeline.combinedGrade.vignetteRadius),
            )
          }
        },
      )
    }

    // 8. Cinematic Film Grain & Highlight Glow / Halation (emitted strictly when active or keyframed)
    val adjGrain = pipeline.adjustmentBaseStage?.filmGrain ?: 0f
    val adjGlow = pipeline.adjustmentBaseStage?.highlightGlow ?: 0f
    val needCinematicFinish =
      activeShaderSpecs.any {
        it.type == ShaderEffectType.FILM_GRAIN || it.type == ShaderEffectType.HIGHLIGHT_GLOW
      }
    if (needCinematicFinish) {
      effects.add(
        CinematicFinishGlEffect(
          permanentDynamic = false,
          isStaticNoOp = false,
        ) { presentationTimeUs ->
          val evaluated = evaluator(presentationTimeUs)
          CinematicFinishParams(
            filmGrain = ColorGradeBounds.clampFilmGrain(evaluated.filmGrain + adjGrain),
            highlightGlow = ColorGradeBounds.clampHighlightGlow(evaluated.highlightGlow + adjGlow),
          )
        },
      )
    }

    return effects
  }

  /**
   * Resolves active [ShaderEffectSpec] entries declaratively from [BuiltInEffectCatalog.SHADER_SPECS]
   * based on static parameters, merged adjustments, and keyframe tracks.
   */
  fun resolveActiveShaderSpecs(
    videoCfg: VideoClipConfig?,
    adjustment: AdjustmentClipConfig?,
    customLutPresets: List<LutPreset> = BuiltInLutPresets.registeredCustomPresets(),
  ): List<ShaderEffectSpec> {
    val pipeline =
      ColorGradingEngine.buildPipeline(
        videoCfg = videoCfg,
        adjustmentCfg = adjustment,
        customPresets = customLutPresets,
      )
    val g = pipeline.combinedGrade
    val kfs = videoCfg?.keyframes.orEmpty()
    val explicitVignette =
      (videoCfg?.vignette ?: 0f) + (adjustment?.let { it.vignette * it.blendOpacity } ?: 0f)
    return BuiltInEffectCatalog.SHADER_SPECS.filter { spec ->
      when (spec.type) {
        ShaderEffectType.CINEMATIC_VIGNETTE ->
          explicitVignette > 0.005f ||
            kfs.any { (it.vignette ?: 0f) > 0.005f || it.vignetteRadius != null }
        ShaderEffectType.FILM_GRAIN ->
          g.filmGrain > 0.005f || kfs.any { (it.filmGrain ?: 0f) > 0.005f }
        ShaderEffectType.HIGHLIGHT_GLOW ->
          g.highlightGlow > 0.005f || kfs.any { (it.highlightGlow ?: 0f) > 0.005f }
        ShaderEffectType.CHROMATIC_ABERRATION ->
          g.chromaticAberration > 0.005f || kfs.any { (it.chromaticAberration ?: 0f) > 0.005f }
        ShaderEffectType.ADAPTIVE_SHARPEN ->
          g.sharpen > 0.005f || kfs.any { (it.sharpen ?: 0f) > 0.005f }
        ShaderEffectType.RADIAL_ZOOM_BLUR ->
          g.radialBlur > 0.005f || kfs.any { (it.radialBlur ?: 0f) > 0.005f }
        ShaderEffectType.TONAL_SCURVE_WB ->
          abs(g.sCurveContrast) > 0.005f ||
            abs(g.temperature) > 0.005f ||
            abs(g.tint) > 0.005f ||
            kfs.any { it.sCurveContrast != null || it.temperature != null || it.tint != null }
        ShaderEffectType.DIGITAL_GLITCH_RGB ->
          g.glitchIntensity > 0.005f || kfs.any { (it.glitchIntensity ?: 0f) > 0.005f }
      }
    }
  }

  fun buildDynamicColorStageUniforms(
    baseStage: ColorGradeStageParams?,
    lutStage: ColorGradeStageParams?,
    lutLookup: (LutPreset?) -> PackedLutTextureData? = { LutPresetTextureCache.getIfCached(it) },
  ): DynamicLiveColorStageUniforms {
    val s = baseStage ?: ColorGradeStageParams()
    val lutStrength =
      if (lutStage?.hasLutApplication == true) {
        ColorGradeBounds.clampLutStrength(lutStage.lutStrength)
      } else {
        0f
      }
    val lutData =
      if (lutStrength > 0.005f) {
        lutLookup(lutStage?.activeLut)
      } else {
        null
      }

    fun wheelOffsets(x: Float, y: Float): Triple<Float, Float, Float> {
      val cx = ColorGradeBounds.clampWheelCoord(x)
      val cy = ColorGradeBounds.clampWheelCoord(y)
      val dr = (0.65f * cx + 0.35f * cy).coerceIn(-1f, 1f)
      val dg = (-0.15f * cx - 0.60f * cy).coerceIn(-1f, 1f)
      val db = (-0.65f * cx + 0.35f * cy).coerceIn(-1f, 1f)
      return Triple(dr, dg, db)
    }

    val (liftR, liftG, liftB) = wheelOffsets(s.liftX, s.liftY)
    val (gammaR, gammaG, gammaB) = wheelOffsets(s.gammaX, s.gammaY)
    val (gainR, gainG, gainB) = wheelOffsets(s.gainX, s.gainY)

    return DynamicLiveColorStageUniforms(
      exposure = ColorGradeBounds.clampExposure(s.exposure),
      brightness = ColorGradeBounds.clampBrightness(s.brightness),
      contrast = ColorGradeBounds.clampContrast(s.contrast),
      temperature = ColorGradeBounds.clampTemperature(s.temperature),
      tint = ColorGradeBounds.clampTint(s.tint),
      saturation = ColorGradeBounds.clampSaturation(s.saturation),
      vibrance = ColorGradeBounds.clampVibrance(s.vibrance),
      whites = ColorGradeBounds.clampWhites(s.whites),
      blacks = ColorGradeBounds.clampBlacks(s.blacks),
      shadows = ColorGradeBounds.clampShadows(s.shadows),
      midtones = ColorGradeBounds.clampMidtones(s.midtones),
      highlights = ColorGradeBounds.clampHighlights(s.highlights),
      liftR = liftR,
      liftG = liftG,
      liftB = liftB,
      gammaR = gammaR,
      gammaG = gammaG,
      gammaB = gammaB,
      gainR = gainR,
      gainG = gainG,
      gainB = gainB,
      lutStrength = lutStrength,
      lutData = lutData,
      sCurveContrast = ColorGradeBounds.clampSCurveContrast(s.sCurveContrast),
    )
  }
}

/**
 * Packed 2D tile representation (`(size * size) x size` RGBA8 bytes) of a 3D [LutPreset] cube
 * ready for non-blocking GPU upload without ARGB/BGRA endianness swapping.
 */
data class PackedLutTextureData(
  val key: String,
  val size: Int,
  val rgbaBytes: ByteArray,
) {
  val textureWidth: Int get() = size * size
  val textureHeight: Int get() = size

  @Transient
  @Volatile
  private var cachedDirectBuffer: ByteBuffer? = null

  fun toDirectByteBuffer(): ByteBuffer {
    val existing = cachedDirectBuffer
    if (existing != null) {
      return existing.duplicate().apply { position(0) }
    }
    val created =
      ByteBuffer.allocateDirect(rgbaBytes.size).order(ByteOrder.nativeOrder()).apply {
        put(rgbaBytes)
        position(0)
      }
    cachedDirectBuffer = created
    return created.duplicate().apply { position(0) }
  }

  override fun equals(other: Any?): Boolean =
    this === other || (other is PackedLutTextureData && key == other.key && size == other.size)

  override fun hashCode(): Int = 31 * key.hashCode() + size
}

/**
 * Thread-safe LRU cache converting [LutPreset] looks into GPU-ready [PackedLutTextureData].
 * Warm-ups execute asynchronously off the main thread so live slider drags and playback never block.
 */
object LutPresetTextureCache {
  private const val LUT_SIZE = 17
  const val LUT_CACHE_BUDGET_BYTES: Int = 16 * 1024 * 1024
  private const val MIN_BUDGET_BYTES: Int = 2 * 1024 * 1024
  private const val MAX_BUDGET_BYTES: Int = 512 * 1024 * 1024

  @Volatile
  private var activeBudgetBytes: Int = LUT_CACHE_BUDGET_BYTES

  private val lru =
    object : LruCache<String, PackedLutTextureData>(LUT_CACHE_BUDGET_BYTES) {
      override fun sizeOf(key: String, value: PackedLutTextureData): Int =
        value.rgbaBytes.size.coerceAtLeast(1)
    }

  fun cacheKeyFor(preset: LutPreset): String = "${preset.id}:${preset.hashCode()}"

  fun currentUsedBytes(): Long = synchronized(lru) { lru.size().toLong() }

  fun currentBudgetBytes(): Long = activeBudgetBytes.toLong()

  fun entryCount(): Int = synchronized(lru) { lru.snapshot().size }

  fun configureBudgetBytes(budgetBytes: Long) {
    val clamped = budgetBytes.coerceIn(MIN_BUDGET_BYTES.toLong(), MAX_BUDGET_BYTES.toLong()).toInt()
    activeBudgetBytes = clamped
    synchronized(lru) {
      runCatching { lru.resize(clamped) }.onFailure { lru.trimToSize(clamped) }
      EngineTelemetryTracker.updateLutCacheStats(lru.size().toLong(), activeBudgetBytes.toLong())
    }
  }

  fun trimToBudgetBytes(targetBudgetBytes: Int) {
    val safeTarget = targetBudgetBytes.coerceAtLeast(0)
    synchronized(lru) {
      lru.trimToSize(safeTarget)
      EngineTelemetryTracker.updateLutCacheStats(lru.size().toLong(), activeBudgetBytes.toLong())
    }
  }

  fun clear() {
    synchronized(lru) {
      lru.evictAll()
      EngineTelemetryTracker.updateLutCacheStats(0L, activeBudgetBytes.toLong())
    }
  }

  fun getIfCached(preset: LutPreset?): PackedLutTextureData? {
    if (preset == null || preset.id == BuiltInLutPresets.ID_NONE) return null
    val key = cacheKeyFor(preset)
    val hit = synchronized(lru) { lru.get(key) }
    if (hit != null) {
      EngineTelemetryTracker.recordCacheAccess(hit = true)
    }
    return hit
  }

  fun getOrBuildFromCube(cube: CubeLutData): PackedLutTextureData {
    CubeLutRegistry.register(cube)
    val preset = cube.toLutPreset()
    val key = cacheKeyFor(preset)
    synchronized(lru) {
      lru.get(key)?.let {
        EngineTelemetryTracker.recordCacheAccess(hit = true)
        return it
      }
    }
    EngineTelemetryTracker.recordCacheAccess(hit = false)
    val packed =
      PackedLutTextureData(
        key = key,
        size = LUT_SIZE,
        rgbaBytes = cube.toPackedRgbaBytes(LUT_SIZE),
      )
    synchronized(lru) {
      lru.put(key, packed)
      EngineTelemetryTracker.updateLutCacheStats(lru.size().toLong(), activeBudgetBytes.toLong())
    }
    return packed
  }

  fun getOrBuild(preset: LutPreset?): PackedLutTextureData? {
    if (preset == null || preset.id == BuiltInLutPresets.ID_NONE) return null
    val key = cacheKeyFor(preset)
    synchronized(lru) {
      lru.get(key)?.let {
        EngineTelemetryTracker.recordCacheAccess(hit = true)
        return it
      }
    }
    EngineTelemetryTracker.recordCacheAccess(hit = false)

    val registeredCube = CubeLutRegistry.findById(preset.id)
    val bytes =
      if (registeredCube != null) {
        registeredCube.toPackedRgbaBytes(LUT_SIZE)
      } else {
        val fullStage =
          ColorGradeStageParams(
            lutStrength = 1.0f,
            activeLut = preset,
          )
        val cube =
          ColorGradingEngine.buildStage3dLutCube(
            size = LUT_SIZE,
            toneStage = null,
            lutStage = fullStage,
          )
        val width = LUT_SIZE * LUT_SIZE
        val out = ByteArray(width * LUT_SIZE * 4)
        for (rIdx in 0 until LUT_SIZE) {
          for (gIdx in 0 until LUT_SIZE) {
            val bArray = cube[rIdx][gIdx]
            for (bIdx in 0 until LUT_SIZE) {
              val argb = bArray[bIdx]
              val x = bIdx * LUT_SIZE + rIdx
              val y = gIdx
              val offset = (y * width + x) * 4
              out[offset] = ((argb shr 16) and 0xFF).toByte()
              out[offset + 1] = ((argb shr 8) and 0xFF).toByte()
              out[offset + 2] = (argb and 0xFF).toByte()
              out[offset + 3] = 255.toByte()
            }
          }
        }
        out
      }
    val packed = PackedLutTextureData(key = key, size = LUT_SIZE, rgbaBytes = bytes)
    synchronized(lru) {
      lru.put(key, packed)
      EngineTelemetryTracker.updateLutCacheStats(lru.size().toLong(), activeBudgetBytes.toLong())
    }
    return packed
  }
}

data class DynamicLiveColorStageUniforms(
  val exposure: Float = 0f,
  val brightness: Float = 0f,
  val contrast: Float = 1f,
  val temperature: Float = 0f,
  val tint: Float = 0f,
  val saturation: Float = 1f,
  val vibrance: Float = 0f,
  val whites: Float = 0f,
  val blacks: Float = 0f,
  val shadows: Float = 0f,
  val midtones: Float = 0f,
  val highlights: Float = 0f,
  val liftR: Float = 0f,
  val liftG: Float = 0f,
  val liftB: Float = 0f,
  val gammaR: Float = 0f,
  val gammaG: Float = 0f,
  val gammaB: Float = 0f,
  val gainR: Float = 0f,
  val gainG: Float = 0f,
  val gainB: Float = 0f,
  val lutStrength: Float = 0f,
  val lutData: PackedLutTextureData? = null,
  val sCurveContrast: Float = 0f,
) {
  val isIdentity: Boolean
    get() =
      abs(exposure) <= 0.005f &&
        abs(brightness) <= 0.005f &&
        abs(contrast - 1f) <= 0.005f &&
        abs(temperature) <= 0.005f &&
        abs(tint) <= 0.005f &&
        abs(saturation - 1f) <= 0.005f &&
        abs(vibrance) <= 0.005f &&
        abs(whites) <= 0.005f &&
        abs(blacks) <= 0.005f &&
        abs(shadows) <= 0.005f &&
        abs(midtones) <= 0.005f &&
        abs(highlights) <= 0.005f &&
        abs(liftR) <= 0.005f &&
        abs(liftG) <= 0.005f &&
        abs(liftB) <= 0.005f &&
        abs(gammaR) <= 0.005f &&
        abs(gammaG) <= 0.005f &&
        abs(gammaB) <= 0.005f &&
        abs(gainR) <= 0.005f &&
        abs(gainG) <= 0.005f &&
        abs(gainB) <= 0.005f &&
        abs(sCurveContrast) <= 0.005f &&
        (lutStrength <= 0.005f || lutData == null)
}

data class DynamicLiveColorFrameState(
  val bypass: Boolean = false,
  val opacity: Float = 1.0f,
  val clipStage: DynamicLiveColorStageUniforms = DynamicLiveColorStageUniforms(),
  val adjustmentStage: DynamicLiveColorStageUniforms? = null,
) {
  val isNoOp: Boolean
    get() =
      bypass ||
        (opacity >= 0.999f && clipStage.isIdentity && (adjustmentStage == null || adjustmentStage.isIdentity))
}

/**
 * Uniform-driven permanent Media3 [GlEffect] evaluating Clip + Adjustment color grading,
 * 3-way wheels, 3D LUTs, and opacity per frame without tearing down or calling
 * `ExoPlayer.setVideoEffects(...)` during playback.
 */
@OptIn(UnstableApi::class)
class DynamicLiveColorGradingGlEffect(
  private val permanentDynamic: Boolean = false,
  private val isStaticNoOp: Boolean? = null,
  private val frameStateProvider: (presentationTimeUs: Long) -> DynamicLiveColorFrameState,
) : GlEffect {

  fun evaluateFrameState(presentationTimeUs: Long): DynamicLiveColorFrameState =
    frameStateProvider(presentationTimeUs)

  override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
    DynamicLiveColorGradingShaderProgram(useHdr = useHdr, frameStateProvider = frameStateProvider)

  override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
    when {
      permanentDynamic -> false
      isStaticNoOp != null -> isStaticNoOp
      else -> frameStateProvider(0L).isNoOp
    }
}

@OptIn(UnstableApi::class)
private class DynamicLiveColorGradingShaderProgram(
  useHdr: Boolean,
  private val frameStateProvider: (presentationTimeUs: Long) -> DynamicLiveColorFrameState,
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity = */ 1) {

  private var width: Int = 540
  private var height: Int = 540
  private val lutTexIds = IntArray(2)
  private var lastClipLutKey: String? = null
  private var lastAdjLutKey: String? = null

  private val glProgram: GlProgram =
    try {
      GlProgram(VERTEX_SHADER_GLSL, TurboShaderPrecisionConfig.resolveFragmentGlsl(FRAGMENT_SHADER_GLSL)).apply {
        setBufferAttribute(
          "aFramePosition",
          GlUtil.getNormalizedCoordinateBounds(),
          GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
        )
      }
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("DynamicColorShader", "Shader init failed", e) }
      throw VideoFrameProcessingException("DynamicLiveColorGrading shader init failed: ${e.message}", e)
    }

  init {
    try {
      val dummyPixel =
        ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).apply {
          put(byteArrayOf(255.toByte(), 255.toByte(), 255.toByte(), 255.toByte()))
          position(0)
        }
      GLES20.glGenTextures(2, lutTexIds, 0)
      lutTexIds.forEach { texId ->
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        dummyPixel.position(0)
        GLES20.glTexImage2D(
          GLES20.GL_TEXTURE_2D,
          0,
          GLES20.GL_RGBA,
          1,
          1,
          0,
          GLES20.GL_RGBA,
          GLES20.GL_UNSIGNED_BYTE,
          dummyPixel,
        )
      }
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
      GlUtil.checkGlError()
    } catch (e: GlUtil.GlException) {
      if (lutTexIds.any { it != 0 }) {
        runCatching { GLES20.glDeleteTextures(lutTexIds.size, lutTexIds, 0) }
        lutTexIds.fill(0)
      }
      runCatching { glProgram.delete() }
      runCatching { Log.e("DynamicColorShader", "LUT texture init failed", e) }
      throw VideoFrameProcessingException("DynamicLiveColorGrading LUT texture init failed: ${e.message}", e)
    }
  }

  override fun configure(inputWidth: Int, inputHeight: Int): Size {
    width = inputWidth.coerceAtLeast(2)
    height = inputHeight.coerceAtLeast(2)
    return Size(width, height)
  }

  private fun syncLutTextureIfNeeded(
    slotIndex: Int,
    lutData: PackedLutTextureData?,
    lastKey: String?,
  ): String? {
    if (lutData == null) return null
    if (lutData.key == lastKey) return lastKey
    GLES20.glActiveTexture(GLES20.GL_TEXTURE1 + slotIndex)
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexIds[slotIndex])
    GLES20.glTexImage2D(
      GLES20.GL_TEXTURE_2D,
      0,
      GLES20.GL_RGBA,
      lutData.textureWidth,
      lutData.textureHeight,
      0,
      GLES20.GL_RGBA,
      GLES20.GL_UNSIGNED_BYTE,
      lutData.toDirectByteBuffer(),
    )
    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    GlUtil.checkGlError()
    return lutData.key
  }

  private fun bindStageUniforms(
    prefix: String,
    stage: DynamicLiveColorStageUniforms?,
    lutTexId: Int,
    lutUnit: Int,
  ) {
    val s = stage ?: DynamicLiveColorStageUniforms()
    val hasStage = stage != null && !stage.isIdentity
    val safeExposure = ColorGradeBounds.clampExposure(s.exposure)
    val exposureGain = 2.0.pow(safeExposure.toDouble() * 0.55).toFloat().coerceIn(0.25f, 4.0f)
    val tempShift = (ColorGradeBounds.clampTemperature(s.temperature) * 0.18f).coerceIn(-0.35f, 0.35f)
    val tintShift = (ColorGradeBounds.clampTint(s.tint) * 0.16f).coerceIn(-0.32f, 0.32f)
    val wbR = (1.0f + tempShift + tintShift * 0.5f).coerceAtLeast(0.2f)
    val wbG = (1.0f - tintShift).coerceAtLeast(0.2f)
    val wbB = (1.0f - tempShift + tintShift * 0.5f).coerceAtLeast(0.2f)
    val safeLutStrength = ColorGradeBounds.clampLutStrength(s.lutStrength)
    val hasLut = hasStage && safeLutStrength > 0.005f && s.lutData != null

    glProgram.setIntUniform("${prefix}Enabled", if (hasStage) 1 else 0)
    glProgram.setFloatUniform("${prefix}ExposureGain", exposureGain)
    glProgram.setFloatUniform("${prefix}Brightness", ColorGradeBounds.clampBrightness(s.brightness))
    glProgram.setFloatUniform("${prefix}Contrast", ColorGradeBounds.clampContrast(s.contrast))
    glProgram.setFloatUniform("${prefix}SCurve", ColorGradeBounds.clampSCurveContrast(s.sCurveContrast))
    glProgram.setFloatsUniform("${prefix}WbScale", floatArrayOf(wbR, wbG, wbB))
    glProgram.setFloatUniform("${prefix}Saturation", ColorGradeBounds.clampSaturation(s.saturation))
    glProgram.setFloatUniform("${prefix}Vibrance", ColorGradeBounds.clampVibrance(s.vibrance))
    glProgram.setFloatUniform("${prefix}Whites", ColorGradeBounds.clampWhites(s.whites))
    glProgram.setFloatUniform("${prefix}Blacks", ColorGradeBounds.clampBlacks(s.blacks))
    glProgram.setFloatUniform("${prefix}Shadows", ColorGradeBounds.clampShadows(s.shadows))
    glProgram.setFloatUniform("${prefix}Midtones", ColorGradeBounds.clampMidtones(s.midtones))
    glProgram.setFloatUniform("${prefix}Highlights", ColorGradeBounds.clampHighlights(s.highlights))
    glProgram.setFloatsUniform(
      "${prefix}Lift",
      floatArrayOf(
        ColorGradeBounds.clampWheelCoord(s.liftR),
        ColorGradeBounds.clampWheelCoord(s.liftG),
        ColorGradeBounds.clampWheelCoord(s.liftB),
      ),
    )
    glProgram.setFloatsUniform(
      "${prefix}Gamma",
      floatArrayOf(
        ColorGradeBounds.clampWheelCoord(s.gammaR),
        ColorGradeBounds.clampWheelCoord(s.gammaG),
        ColorGradeBounds.clampWheelCoord(s.gammaB),
      ),
    )
    glProgram.setFloatsUniform(
      "${prefix}Gain",
      floatArrayOf(
        ColorGradeBounds.clampWheelCoord(s.gainR),
        ColorGradeBounds.clampWheelCoord(s.gainG),
        ColorGradeBounds.clampWheelCoord(s.gainB),
      ),
    )
    glProgram.setFloatUniform("${prefix}LutStrength", if (hasLut) safeLutStrength else 0f)
    glProgram.setSamplerTexIdUniform("${prefix}LutTex", lutTexId, lutUnit)
  }

  override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
    val st = frameStateProvider(presentationTimeUs)
    try {
      glProgram.use()
      glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
      if (st.isNoOp) {
        glProgram.setIntUniform("uBypass", 1)
        glProgram.setFloatUniform("uOpacity", 1.0f)
        glProgram.setIntUniform("uClipEnabled", 0)
        glProgram.setIntUniform("uAdjEnabled", 0)
        glProgram.setSamplerTexIdUniform("uClipLutTex", lutTexIds[0], 1)
        glProgram.setSamplerTexIdUniform("uAdjLutTex", lutTexIds[1], 2)
      } else {
        lastClipLutKey = syncLutTextureIfNeeded(0, st.clipStage.lutData, lastClipLutKey)
        lastAdjLutKey = syncLutTextureIfNeeded(1, st.adjustmentStage?.lutData, lastAdjLutKey)
        glProgram.setIntUniform("uBypass", 0)
        glProgram.setFloatUniform(
          "uOpacity",
          ColorGradeBounds.clampFinite(st.opacity, 0.05f, 1.0f, 1.0f),
        )
        bindStageUniforms("uClip", st.clipStage, lutTexIds[0], 1)
        bindStageUniforms("uAdj", st.adjustmentStage, lutTexIds[1], 2)
      }
      glProgram.bindAttributesAndUniforms()
      GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
      GlUtil.checkGlError()
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("DynamicColorShader", "drawFrame failed at ${presentationTimeUs}us", e) }
      throw VideoFrameProcessingException("DynamicLiveColorGrading draw failed: ${e.message}", e, presentationTimeUs)
    }
  }

  override fun release() {
    super.release()
    if (lutTexIds.any { it != 0 }) {
      runCatching { GLES20.glDeleteTextures(lutTexIds.size, lutTexIds, 0) }
      lutTexIds.fill(0)
    }
    lastClipLutKey = null
    lastAdjLutKey = null
    try {
      glProgram.delete()
    } catch (e: GlUtil.GlException) {
      runCatching { Log.e("DynamicColorShader", "Shader release failed", e) }
      throw VideoFrameProcessingException("DynamicLiveColorGrading shader release failed: ${e.message}", e)
    }
  }

  companion object {
    private const val VERTEX_SHADER_GLSL = """
      #version 100
      attribute vec4 aFramePosition;
      varying vec2 vTexSamplingCoord;
      void main() {
        gl_Position = aFramePosition;
        vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
      }
    """

    private const val FRAGMENT_SHADER_GLSL = """
      #version 100
      precision mediump float;
      uniform sampler2D uTexSampler;
      uniform int uBypass;
      uniform float uOpacity;

      uniform int uClipEnabled;
      uniform float uClipExposureGain;
      uniform float uClipBrightness;
      uniform float uClipContrast;
      uniform float uClipSCurve;
      uniform vec3 uClipWbScale;
      uniform float uClipSaturation;
      uniform float uClipVibrance;
      uniform float uClipWhites;
      uniform float uClipBlacks;
      uniform float uClipShadows;
      uniform float uClipMidtones;
      uniform float uClipHighlights;
      uniform vec3 uClipLift;
      uniform vec3 uClipGamma;
      uniform vec3 uClipGain;
      uniform float uClipLutStrength;
      uniform sampler2D uClipLutTex;

      uniform int uAdjEnabled;
      uniform float uAdjExposureGain;
      uniform float uAdjBrightness;
      uniform float uAdjContrast;
      uniform float uAdjSCurve;
      uniform vec3 uAdjWbScale;
      uniform float uAdjSaturation;
      uniform float uAdjVibrance;
      uniform float uAdjWhites;
      uniform float uAdjBlacks;
      uniform float uAdjShadows;
      uniform float uAdjMidtones;
      uniform float uAdjHighlights;
      uniform vec3 uAdjLift;
      uniform vec3 uAdjGamma;
      uniform vec3 uAdjGain;
      uniform float uAdjLutStrength;
      uniform sampler2D uAdjLutTex;

      varying vec2 vTexSamplingCoord;

      float mapToneChannel(float x, float baseLift, float baseGain, float baseGammaExp, float wLift, float wGamma, float wGain) {
        float c = clamp(x, 0.0, 1.0);
        float cLift = baseLift + wLift * 0.16;
        float cGain = max(baseGain + wGain * 0.28, 0.2);
        float cGamma = clamp(baseGammaExp * pow(2.0, -wGamma * 0.42), 0.25, 3.5);
        float lifted = clamp(c + cLift * (1.0 - c), 0.0, 1.0);
        float gained = clamp(lifted * cGain, 0.0, 1.0);
        return clamp(pow(max(gained, 0.0001), cGamma), 0.0, 1.0);
      }

      vec3 applyStageBase(
        vec3 rgb,
        float expGain,
        float brightness,
        float contrast,
        float sCurve,
        vec3 wbScale,
        float saturation,
        float vibrance,
        float whites,
        float blacks,
        float shadows,
        float midtones,
        float highlights,
        vec3 wLift,
        vec3 wGamma,
        vec3 wGain
      ) {
        vec3 c = clamp(rgb * expGain + vec3(brightness), 0.0, 1.0);
        c = clamp((c - 0.5) * contrast + 0.5, 0.0, 1.0);
        if (abs(sCurve) > 0.0001) {
          vec3 smoothC = c * c * (3.0 - 2.0 * c);
          c = clamp(c + (smoothC - c) * sCurve, 0.0, 1.0);
        }
        c = clamp(c * wbScale, 0.0, 1.0);

        float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
        c = clamp(mix(vec3(luma), c, saturation), 0.0, 1.0);

        if (abs(vibrance) > 0.0001) {
          float maxC = max(c.r, max(c.g, c.b));
          float minC = min(c.r, min(c.g, c.b));
          float curSat = clamp(maxC - minC, 0.0, 1.0);
          float avg = (c.r + c.g + c.b) / 3.0;
          float vFactor = vibrance * (1.0 - curSat) * 0.85;
          c = clamp(c + (c - vec3(avg)) * vFactor, 0.0, 1.0);
        }

        if (abs(blacks) > 0.0001 || abs(whites) > 0.0001) {
          float blackOffset = blacks * 0.14;
          float whiteGain = 1.0 + whites * 0.22;
          vec3 inv = vec3(1.0) - c;
          vec3 afterBlack = c + blackOffset * (inv * inv);
          vec3 shoulder = c * c;
          c = clamp(afterBlack * (vec3(1.0) + (whiteGain - 1.0) * shoulder), 0.0, 1.0);
        }

        float baseLift = shadows * 0.25;
        float baseGain = 1.0 + highlights * 0.35;
        float baseGammaExp = pow(2.0, -midtones * 0.65);
        return vec3(
          mapToneChannel(c.r, baseLift, baseGain, baseGammaExp, wLift.r, wGamma.r, wGain.r),
          mapToneChannel(c.g, baseLift, baseGain, baseGammaExp, wLift.g, wGamma.g, wGain.g),
          mapToneChannel(c.b, baseLift, baseGain, baseGammaExp, wLift.b, wGamma.b, wGain.b)
        );
      }

      vec3 sampleLut17(sampler2D lutTex, vec3 rgb) {
        float size = 17.0;
        float maxIdx = 16.0;
        float width = 289.0;
        vec3 c = clamp(rgb, 0.0, 1.0);
        float bScaled = c.b * maxIdx;
        float b0 = floor(bScaled);
        float b1 = min(b0 + 1.0, maxIdx);
        float bFrac = bScaled - b0;
        float rCoord = 0.5 + c.r * maxIdx;
        float u0 = (b0 * size + rCoord) / width;
        float u1 = (b1 * size + rCoord) / width;
        float v = (0.5 + c.g * maxIdx) / size;
        vec3 s0 = texture2D(lutTex, vec2(u0, v)).rgb;
        vec3 s1 = texture2D(lutTex, vec2(u1, v)).rgb;
        return mix(s0, s1, bFrac);
      }

      void main() {
        vec4 src = texture2D(uTexSampler, vTexSamplingCoord);
        if (uBypass == 1) {
          gl_FragColor = src;
          return;
        }
        vec3 rgb = src.rgb;
        if (uClipEnabled == 1) {
          rgb = applyStageBase(
            rgb,
            uClipExposureGain,
            uClipBrightness,
            uClipContrast,
            uClipSCurve,
            uClipWbScale,
            uClipSaturation,
            uClipVibrance,
            uClipWhites,
            uClipBlacks,
            uClipShadows,
            uClipMidtones,
            uClipHighlights,
            uClipLift,
            uClipGamma,
            uClipGain
          );
          if (uClipLutStrength > 0.005) {
            vec3 lutColor = sampleLut17(uClipLutTex, rgb);
            rgb = mix(rgb, lutColor, clamp(uClipLutStrength, 0.0, 1.0));
          }
        }
        if (uAdjEnabled == 1) {
          rgb = applyStageBase(
            rgb,
            uAdjExposureGain,
            uAdjBrightness,
            uAdjContrast,
            uAdjSCurve,
            uAdjWbScale,
            uAdjSaturation,
            uAdjVibrance,
            uAdjWhites,
            uAdjBlacks,
            uAdjShadows,
            uAdjMidtones,
            uAdjHighlights,
            uAdjLift,
            uAdjGamma,
            uAdjGain
          );
          if (uAdjLutStrength > 0.005) {
            vec3 lutColor = sampleLut17(uAdjLutTex, rgb);
            rgb = mix(rgb, lutColor, clamp(uAdjLutStrength, 0.0, 1.0));
          }
        }
        rgb = clamp(rgb * uOpacity, 0.0, 1.0);
        gl_FragColor = vec4(rgb, src.a);
      }
    """
  }
}
