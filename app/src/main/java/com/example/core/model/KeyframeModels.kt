package com.example.core.model

import kotlin.math.abs

/**
 * Interpolation curve governing transitions from a keyframe to the next keyframe.
 */
enum class KeyframeInterpolation(val displayLabel: String) {
  LINEAR("Lineal"),
  EASE_IN("Ease In"),
  EASE_OUT("Ease Out"),
  EASE_IN_OUT("Ease In-Out"),
  CUBIC_BEZIER("Bézier"),
}

/**
 * Common presets for customizable Cubic Bézier easing control points `(x1, y1, x2, y2)`.
 */
enum class BezierCurvePreset(
  val label: String,
  val x1: Float,
  val y1: Float,
  val x2: Float,
  val y2: Float,
) {
  SMOOTH(label = "Suave", x1 = 0.42f, y1 = 0.0f, x2 = 0.58f, y2 = 1.0f),
  SNAPPY(label = "Rápida", x1 = 0.16f, y1 = 1.0f, x2 = 0.30f, y2 = 1.0f),
  DRAMATIC(label = "Dramática", x1 = 0.78f, y1 = 0.0f, x2 = 0.22f, y2 = 1.0f),
  PUNCH(label = "Impacto", x1 = 0.25f, y1 = 1.15f, x2 = 0.45f, y2 = 1.0f),
}

/**
 * Deterministically evaluated animation state at a specific clip-relative timestamp.
 */
data class EvaluatedClipProperties(
  val offsetMs: Long,
  val scale: Float,
  val opacity: Float,
  val offsetX: Float,
  val offsetY: Float,
  val rotationDegrees: Float,
  val volume: Float,
  val interpolation: KeyframeInterpolation = KeyframeInterpolation.LINEAR,
  val depthBlur: Float = ColorGradeBounds.DEFAULT_DEPTH_BLUR,
  val depthFocusX: Float = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
  val depthFocusY: Float = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
  val depthFocusRange: Float = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_RANGE,
  val bezierX1: Float = 0.42f,
  val bezierY1: Float = 0.0f,
  val bezierX2: Float = 0.58f,
  val bezierY2: Float = 1.0f,
  val vignette: Float = ColorGradeBounds.DEFAULT_VIGNETTE,
  val vignetteRadius: Float = ColorGradeBounds.DEFAULT_VIGNETTE_RADIUS,
  val filmGrain: Float = ColorGradeBounds.DEFAULT_FILM_GRAIN,
  val highlightGlow: Float = ColorGradeBounds.DEFAULT_HIGHLIGHT_GLOW,
  val chromaticAberration: Float = ColorGradeBounds.DEFAULT_CHROMATIC_ABERRATION,
  val sharpen: Float = ColorGradeBounds.DEFAULT_SHARPEN,
  val radialBlur: Float = ColorGradeBounds.DEFAULT_RADIAL_BLUR,
  val sCurveContrast: Float = ColorGradeBounds.DEFAULT_SCURVE_CONTRAST,
  val glitchIntensity: Float = ColorGradeBounds.DEFAULT_GLITCH_INTENSITY,
  val temperature: Float = ColorGradeBounds.DEFAULT_TEMPERATURE,
  val tint: Float = ColorGradeBounds.DEFAULT_TINT,
) {
  fun toClipKeyframe(
    keyframeId: String,
    includeVolume: Boolean = true,
    includeDepth: Boolean = false,
    includeShaders: Boolean = false,
  ): ClipKeyframe =
    ClipKeyframe(
      keyframeId = keyframeId,
      offsetMs = offsetMs,
      scale = scale,
      opacity = opacity,
      offsetX = offsetX,
      offsetY = offsetY,
      rotationDegrees = rotationDegrees,
      volume = if (includeVolume) volume else null,
      interpolation = interpolation,
      depthBlur = if (includeDepth) depthBlur else null,
      depthFocusX = if (includeDepth) depthFocusX else null,
      depthFocusY = if (includeDepth) depthFocusY else null,
      depthFocusRange = if (includeDepth) depthFocusRange else null,
      bezierX1 = bezierX1,
      bezierY1 = bezierY1,
      bezierX2 = bezierX2,
      bezierY2 = bezierY2,
      vignette = if (includeShaders) vignette else null,
      vignetteRadius = if (includeShaders) vignetteRadius else null,
      filmGrain = if (includeShaders) filmGrain else null,
      highlightGlow = if (includeShaders) highlightGlow else null,
      chromaticAberration = if (includeShaders) chromaticAberration else null,
      sharpen = if (includeShaders) sharpen else null,
      radialBlur = if (includeShaders) radialBlur else null,
      sCurveContrast = if (includeShaders) sCurveContrast else null,
      glitchIntensity = if (includeShaders) glitchIntensity else null,
      temperature = if (includeShaders) temperature else null,
      tint = if (includeShaders) tint else null,
    )
}

enum class KeyframeValidationErrorCode {
  NEGATIVE_OFFSET,
  OFFSET_EXCEEDS_CLIP_DURATION,
  NON_FINITE_VALUE,
  SCALE_OUT_OF_RANGE,
  OPACITY_OUT_OF_RANGE,
  POSITION_OUT_OF_RANGE,
  ROTATION_OUT_OF_RANGE,
  VOLUME_OUT_OF_RANGE,
  DUPLICATE_KEYFRAME_ID,
  DEPTH_BLUR_OUT_OF_RANGE,
  DEPTH_FOCUS_OUT_OF_RANGE,
  BEZIER_OUT_OF_RANGE,
  SHADER_PARAM_OUT_OF_RANGE,
}

data class KeyframeValidationIssue(
  val keyframeId: String,
  val code: KeyframeValidationErrorCode,
  val message: String,
)

data class KeyframeValidationResult(
  val issues: List<KeyframeValidationIssue> = emptyList(),
) {
  val isValid: Boolean
    get() = issues.isEmpty()
}

/**
 * Validates and sanitizes per-clip keyframes against domain and bounds invariants.
 */
object KeyframeValidator {
  const val MIN_SCALE = 0.1f
  const val MAX_SCALE = 4.0f
  const val MIN_OPACITY = 0.0f
  const val MAX_OPACITY = 1.0f
  const val MIN_OFFSET = -2.0f
  const val MAX_OFFSET = 2.0f
  const val MIN_ROTATION_DEGREES = -360.0f
  const val MAX_ROTATION_DEGREES = 360.0f
  const val MIN_VOLUME = 0.0f
  const val MAX_VOLUME = 2.0f
  const val MIN_DEPTH_BLUR = 0.0f
  const val MAX_DEPTH_BLUR = 1.0f
  const val MIN_DEPTH_FOCUS = 0.0f
  const val MAX_DEPTH_FOCUS = 1.0f
  const val MIN_DEPTH_FOCUS_RANGE = 0.05f
  const val MAX_DEPTH_FOCUS_RANGE = 0.85f
  const val MIN_BEZIER_X = 0.0f
  const val MAX_BEZIER_X = 1.0f
  const val MIN_BEZIER_Y = -0.5f
  const val MAX_BEZIER_Y = 1.5f

  fun validateKeyframe(
    keyframe: ClipKeyframe,
    clipDurationMs: Long? = null,
  ): KeyframeValidationResult {
    val issues = mutableListOf<KeyframeValidationIssue>()
    val id = keyframe.keyframeId

    if (keyframe.offsetMs < 0L) {
      issues +=
        KeyframeValidationIssue(
          keyframeId = id,
          code = KeyframeValidationErrorCode.NEGATIVE_OFFSET,
          message = "El tiempo del keyframe (${keyframe.offsetMs} ms) no puede ser negativo.",
        )
    }
    if (clipDurationMs != null && clipDurationMs >= 0L && keyframe.offsetMs > clipDurationMs) {
      issues +=
        KeyframeValidationIssue(
          keyframeId = id,
          code = KeyframeValidationErrorCode.OFFSET_EXCEEDS_CLIP_DURATION,
          message = "El tiempo (${keyframe.offsetMs} ms) excede la duración del clip ($clipDurationMs ms).",
        )
    }

    val numericFields =
      listOfNotNull(
        keyframe.scale,
        keyframe.opacity,
        keyframe.offsetX,
        keyframe.offsetY,
        keyframe.rotationDegrees,
        keyframe.volume,
        keyframe.depthBlur,
        keyframe.depthFocusX,
        keyframe.depthFocusY,
        keyframe.depthFocusRange,
        keyframe.bezierX1,
        keyframe.bezierY1,
        keyframe.bezierX2,
        keyframe.bezierY2,
        keyframe.vignette,
        keyframe.vignetteRadius,
        keyframe.filmGrain,
        keyframe.highlightGlow,
        keyframe.chromaticAberration,
        keyframe.sharpen,
        keyframe.radialBlur,
        keyframe.sCurveContrast,
        keyframe.glitchIntensity,
        keyframe.temperature,
        keyframe.tint,
      )
    if (numericFields.any { !it.isFinite() }) {
      issues +=
        KeyframeValidationIssue(
          keyframeId = id,
          code = KeyframeValidationErrorCode.NON_FINITE_VALUE,
          message = "Los valores numéricos del keyframe deben ser finitos.",
        )
    } else {
      if (keyframe.scale !in MIN_SCALE..MAX_SCALE) {
        issues +=
          KeyframeValidationIssue(
            keyframeId = id,
            code = KeyframeValidationErrorCode.SCALE_OUT_OF_RANGE,
            message = "Escala ${keyframe.scale} fuera de rango [$MIN_SCALE, $MAX_SCALE].",
          )
      }
      if (keyframe.opacity !in MIN_OPACITY..MAX_OPACITY) {
        issues +=
          KeyframeValidationIssue(
            keyframeId = id,
            code = KeyframeValidationErrorCode.OPACITY_OUT_OF_RANGE,
            message = "Opacidad ${keyframe.opacity} fuera de rango [$MIN_OPACITY, $MAX_OPACITY].",
          )
      }
      if (keyframe.offsetX !in MIN_OFFSET..MAX_OFFSET || keyframe.offsetY !in MIN_OFFSET..MAX_OFFSET) {
        issues +=
          KeyframeValidationIssue(
            keyframeId = id,
            code = KeyframeValidationErrorCode.POSITION_OUT_OF_RANGE,
            message = "Posición (${keyframe.offsetX}, ${keyframe.offsetY}) fuera de rango [$MIN_OFFSET, $MAX_OFFSET].",
          )
      }
      if (keyframe.rotationDegrees !in MIN_ROTATION_DEGREES..MAX_ROTATION_DEGREES) {
        issues +=
          KeyframeValidationIssue(
            keyframeId = id,
            code = KeyframeValidationErrorCode.ROTATION_OUT_OF_RANGE,
            message = "Rotación ${keyframe.rotationDegrees}° fuera de rango [$MIN_ROTATION_DEGREES, $MAX_ROTATION_DEGREES].",
          )
      }
      val vol = keyframe.volume
      if (vol != null && vol !in MIN_VOLUME..MAX_VOLUME) {
        issues +=
          KeyframeValidationIssue(
            keyframeId = id,
            code = KeyframeValidationErrorCode.VOLUME_OUT_OF_RANGE,
            message = "Volumen $vol fuera de rango [$MIN_VOLUME, $MAX_VOLUME].",
          )
      }
      val db = keyframe.depthBlur
      if (db != null && db !in MIN_DEPTH_BLUR..MAX_DEPTH_BLUR) {
        issues +=
          KeyframeValidationIssue(
            keyframeId = id,
            code = KeyframeValidationErrorCode.DEPTH_BLUR_OUT_OF_RANGE,
            message = "Profundidad $db fuera de rango [$MIN_DEPTH_BLUR, $MAX_DEPTH_BLUR].",
          )
      }
      val fx = keyframe.depthFocusX
      val fy = keyframe.depthFocusY
      val fr = keyframe.depthFocusRange
      if ((fx != null && fx !in MIN_DEPTH_FOCUS..MAX_DEPTH_FOCUS) ||
        (fy != null && fy !in MIN_DEPTH_FOCUS..MAX_DEPTH_FOCUS) ||
        (fr != null && fr !in MIN_DEPTH_FOCUS_RANGE..MAX_DEPTH_FOCUS_RANGE)
      ) {
        issues +=
          KeyframeValidationIssue(
            keyframeId = id,
            code = KeyframeValidationErrorCode.DEPTH_FOCUS_OUT_OF_RANGE,
            message = "Foco de profundidad fuera de rango.",
          )
      }
      if (keyframe.bezierX1 !in MIN_BEZIER_X..MAX_BEZIER_X ||
        keyframe.bezierX2 !in MIN_BEZIER_X..MAX_BEZIER_X ||
        keyframe.bezierY1 !in MIN_BEZIER_Y..MAX_BEZIER_Y ||
        keyframe.bezierY2 !in MIN_BEZIER_Y..MAX_BEZIER_Y
      ) {
        issues +=
          KeyframeValidationIssue(
            keyframeId = id,
            code = KeyframeValidationErrorCode.BEZIER_OUT_OF_RANGE,
            message = "Puntos de control Bézier fuera de rango.",
          )
      }
    }

    return KeyframeValidationResult(issues)
  }

  fun validateKeyframes(
    keyframes: List<ClipKeyframe>,
    clipDurationMs: Long? = null,
  ): KeyframeValidationResult {
    val issues = mutableListOf<KeyframeValidationIssue>()
    val seenIds = mutableSetOf<String>()
    for (kf in keyframes) {
      if (!seenIds.add(kf.keyframeId)) {
        issues +=
          KeyframeValidationIssue(
            keyframeId = kf.keyframeId,
            code = KeyframeValidationErrorCode.DUPLICATE_KEYFRAME_ID,
            message = "Keyframe duplicado con id '${kf.keyframeId}'.",
          )
      }
      issues += validateKeyframe(kf, clipDurationMs).issues
    }
    return KeyframeValidationResult(issues)
  }

  fun sanitizeKeyframe(
    keyframe: ClipKeyframe,
    clipDurationMs: Long? = null,
  ): ClipKeyframe {
    val maxOffset = clipDurationMs?.coerceAtLeast(0L) ?: Long.MAX_VALUE
    return keyframe.copy(
      offsetMs = keyframe.offsetMs.coerceIn(0L, maxOffset),
      scale = (if (keyframe.scale.isFinite()) keyframe.scale else 1.0f).coerceIn(MIN_SCALE, MAX_SCALE),
      opacity = (if (keyframe.opacity.isFinite()) keyframe.opacity else 1.0f).coerceIn(MIN_OPACITY, MAX_OPACITY),
      offsetX = (if (keyframe.offsetX.isFinite()) keyframe.offsetX else 0.0f).coerceIn(MIN_OFFSET, MAX_OFFSET),
      offsetY = (if (keyframe.offsetY.isFinite()) keyframe.offsetY else 0.0f).coerceIn(MIN_OFFSET, MAX_OFFSET),
      rotationDegrees =
        (if (keyframe.rotationDegrees.isFinite()) keyframe.rotationDegrees else 0.0f)
          .coerceIn(MIN_ROTATION_DEGREES, MAX_ROTATION_DEGREES),
      volume =
        keyframe.volume?.let { v ->
          (if (v.isFinite()) v else 1.0f).coerceIn(MIN_VOLUME, MAX_VOLUME)
        },
      depthBlur =
        keyframe.depthBlur?.let { d ->
          (if (d.isFinite()) d else 0.0f).coerceIn(MIN_DEPTH_BLUR, MAX_DEPTH_BLUR)
        },
      depthFocusX =
        keyframe.depthFocusX?.let { fx ->
          (if (fx.isFinite()) fx else ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD)
            .coerceIn(MIN_DEPTH_FOCUS, MAX_DEPTH_FOCUS)
        },
      depthFocusY =
        keyframe.depthFocusY?.let { fy ->
          (if (fy.isFinite()) fy else ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD)
            .coerceIn(MIN_DEPTH_FOCUS, MAX_DEPTH_FOCUS)
        },
      depthFocusRange =
        keyframe.depthFocusRange?.let { fr ->
          (if (fr.isFinite()) fr else ColorGradeBounds.DEFAULT_DEPTH_FOCUS_RANGE)
            .coerceIn(MIN_DEPTH_FOCUS_RANGE, MAX_DEPTH_FOCUS_RANGE)
        },
      bezierX1 = (if (keyframe.bezierX1.isFinite()) keyframe.bezierX1 else 0.42f).coerceIn(MIN_BEZIER_X, MAX_BEZIER_X),
      bezierY1 = (if (keyframe.bezierY1.isFinite()) keyframe.bezierY1 else 0.0f).coerceIn(MIN_BEZIER_Y, MAX_BEZIER_Y),
      bezierX2 = (if (keyframe.bezierX2.isFinite()) keyframe.bezierX2 else 0.58f).coerceIn(MIN_BEZIER_X, MAX_BEZIER_X),
      bezierY2 = (if (keyframe.bezierY2.isFinite()) keyframe.bezierY2 else 1.0f).coerceIn(MIN_BEZIER_Y, MAX_BEZIER_Y),
      vignette = keyframe.vignette?.let { ColorGradeBounds.clampVignette(it) },
      vignetteRadius = keyframe.vignetteRadius?.let { ColorGradeBounds.clampVignetteRadius(it) },
      filmGrain = keyframe.filmGrain?.let { ColorGradeBounds.clampFilmGrain(it) },
      highlightGlow = keyframe.highlightGlow?.let { ColorGradeBounds.clampHighlightGlow(it) },
      chromaticAberration = keyframe.chromaticAberration?.let { ColorGradeBounds.clampChromaticAberration(it) },
      sharpen = keyframe.sharpen?.let { ColorGradeBounds.clampSharpen(it) },
      radialBlur = keyframe.radialBlur?.let { ColorGradeBounds.clampRadialBlur(it) },
      sCurveContrast = keyframe.sCurveContrast?.let { ColorGradeBounds.clampSCurveContrast(it) },
      glitchIntensity = keyframe.glitchIntensity?.let { ColorGradeBounds.clampGlitchIntensity(it) },
      temperature = keyframe.temperature?.let { ColorGradeBounds.clampTemperature(it) },
      tint = keyframe.tint?.let { ColorGradeBounds.clampTint(it) },
    )
  }

  fun normalizeKeyframes(
    keyframes: List<ClipKeyframe>,
    clipDurationMs: Long? = null,
  ): List<ClipKeyframe> {
    if (keyframes.isEmpty()) return emptyList()
    val byOffset = LinkedHashMap<Long, ClipKeyframe>(keyframes.size)
    for (kf in keyframes) {
      val clean = sanitizeKeyframe(kf, clipDurationMs)
      byOffset[clean.offsetMs] = clean
    }
    return byOffset.values.sortedBy { it.offsetMs }
  }
}

/**
 * Deterministic keyframe interpolator shared by live preview, timeline scrubbing,
 * range slicing, and Media3 Transformer export.
 */
object ClipKeyframeEvaluator {

  private fun sampleBezierCoord(t: Double, p1: Double, p2: Double): Double {
    val u = 1.0 - t
    return 3.0 * u * u * t * p1 + 3.0 * u * t * t * p2 + t * t * t
  }

  private fun sampleBezierSlope(t: Double, p1: Double, p2: Double): Double {
    val u = 1.0 - t
    return 3.0 * u * u * p1 + 6.0 * u * t * (p2 - p1) + 3.0 * t * t * (1.0 - p2)
  }

  /**
   * Solves cubic Bézier curve `B_y(t)` where `B_x(t) == x` for normalized time `x` in `[0, 1]`,
   * using Newton-Raphson refinement plus guaranteed-convergent bisection fallback.
   */
  fun solveCubicBezier(
    x: Double,
    x1: Double,
    y1: Double,
    x2: Double,
    y2: Double,
  ): Double {
    val targetX = x.coerceIn(0.0, 1.0)
    if (targetX <= 0.0) return 0.0
    if (targetX >= 1.0) return 1.0

    val cx1 = x1.coerceIn(0.0, 1.0)
    val cx2 = x2.coerceIn(0.0, 1.0)
    val cy1 = y1.coerceIn(-0.5, 1.5)
    val cy2 = y2.coerceIn(-0.5, 1.5)

    var t = targetX
    for (i in 0 until 6) {
      val err = sampleBezierCoord(t, cx1, cx2) - targetX
      if (abs(err) < 1e-5) {
        return sampleBezierCoord(t, cy1, cy2)
      }
      val slope = sampleBezierSlope(t, cx1, cx2)
      if (abs(slope) < 1e-5) break
      t = (t - err / slope).coerceIn(0.0, 1.0)
    }

    var lo = 0.0
    var hi = 1.0
    t = targetX
    for (i in 0 until 14) {
      val currentX = sampleBezierCoord(t, cx1, cx2)
      if (abs(currentX - targetX) < 1e-5) break
      if (currentX < targetX) {
        lo = t
      } else {
        hi = t
      }
      t = 0.5 * (lo + hi)
    }
    return sampleBezierCoord(t, cy1, cy2)
  }

  /**
   * Computes eased progress in `[0.0, 1.0]` for normalized linear time `rawT`
   * using the outgoing [interpolation] curve of the left keyframe.
   */
  fun applyEasing(
    rawT: Double,
    interpolation: KeyframeInterpolation,
  ): Double = applyEasing(rawT, interpolation, 0.42, 0.0, 0.58, 1.0)

  fun applyEasing(
    rawT: Double,
    interpolation: KeyframeInterpolation,
    bezierX1: Double,
    bezierY1: Double,
    bezierX2: Double,
    bezierY2: Double,
  ): Double {
    val t = rawT.coerceIn(0.0, 1.0)
    return when (interpolation) {
      KeyframeInterpolation.LINEAR -> t
      KeyframeInterpolation.EASE_IN -> t * t * t
      KeyframeInterpolation.EASE_OUT -> {
        val inv = 1.0 - t
        1.0 - (inv * inv * inv)
      }
      KeyframeInterpolation.EASE_IN_OUT -> {
        if (t < 0.5) {
          4.0 * t * t * t
        } else {
          val u = -2.0 * t + 2.0
          1.0 - ((u * u * u) / 2.0)
        }
      }
      KeyframeInterpolation.CUBIC_BEZIER ->
        solveCubicBezier(t, bezierX1, bezierY1, bezierX2, bezierY2)
    }
  }

  fun evaluateAt(
    offsetMs: Long,
    keyframes: List<ClipKeyframe>,
    baseScale: Float = 1.0f,
    baseOpacity: Float = 1.0f,
    baseOffsetX: Float = 0.0f,
    baseOffsetY: Float = 0.0f,
    baseRotationDegrees: Float = 0.0f,
    baseVolume: Float = 1.0f,
    baseDepthBlur: Float = ColorGradeBounds.DEFAULT_DEPTH_BLUR,
    baseDepthFocusX: Float = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
    baseDepthFocusY: Float = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
    baseDepthFocusRange: Float = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_RANGE,
    baseVignette: Float = ColorGradeBounds.DEFAULT_VIGNETTE,
    baseVignetteRadius: Float = ColorGradeBounds.DEFAULT_VIGNETTE_RADIUS,
    baseFilmGrain: Float = ColorGradeBounds.DEFAULT_FILM_GRAIN,
    baseHighlightGlow: Float = ColorGradeBounds.DEFAULT_HIGHLIGHT_GLOW,
    baseChromaticAberration: Float = ColorGradeBounds.DEFAULT_CHROMATIC_ABERRATION,
    baseSharpen: Float = ColorGradeBounds.DEFAULT_SHARPEN,
    baseRadialBlur: Float = ColorGradeBounds.DEFAULT_RADIAL_BLUR,
    baseSCurveContrast: Float = ColorGradeBounds.DEFAULT_SCURVE_CONTRAST,
    baseGlitchIntensity: Float = ColorGradeBounds.DEFAULT_GLITCH_INTENSITY,
    baseTemperature: Float = ColorGradeBounds.DEFAULT_TEMPERATURE,
    baseTint: Float = ColorGradeBounds.DEFAULT_TINT,
  ): EvaluatedClipProperties {
    val safeOffsetMs = offsetMs.coerceAtLeast(0L)
    if (keyframes.isEmpty()) {
      return EvaluatedClipProperties(
        offsetMs = safeOffsetMs,
        scale = baseScale,
        opacity = baseOpacity,
        offsetX = baseOffsetX,
        offsetY = baseOffsetY,
        rotationDegrees = baseRotationDegrees,
        volume = baseVolume,
        interpolation = KeyframeInterpolation.LINEAR,
        depthBlur = baseDepthBlur,
        depthFocusX = baseDepthFocusX,
        depthFocusY = baseDepthFocusY,
        depthFocusRange = baseDepthFocusRange,
        vignette = baseVignette,
        vignetteRadius = baseVignetteRadius,
        filmGrain = baseFilmGrain,
        highlightGlow = baseHighlightGlow,
        chromaticAberration = baseChromaticAberration,
        sharpen = baseSharpen,
        radialBlur = baseRadialBlur,
        sCurveContrast = baseSCurveContrast,
        glitchIntensity = baseGlitchIntensity,
        temperature = baseTemperature,
        tint = baseTint,
      )
    }

    fun exactSnapshot(kf: ClipKeyframe): EvaluatedClipProperties =
      EvaluatedClipProperties(
        offsetMs = safeOffsetMs,
        scale = kf.scale,
        opacity = kf.opacity,
        offsetX = kf.offsetX,
        offsetY = kf.offsetY,
        rotationDegrees = kf.rotationDegrees,
        volume = kf.volume ?: baseVolume,
        interpolation = kf.interpolation,
        depthBlur = kf.depthBlur ?: baseDepthBlur,
        depthFocusX = kf.depthFocusX ?: baseDepthFocusX,
        depthFocusY = kf.depthFocusY ?: baseDepthFocusY,
        depthFocusRange = kf.depthFocusRange ?: baseDepthFocusRange,
        bezierX1 = kf.bezierX1,
        bezierY1 = kf.bezierY1,
        bezierX2 = kf.bezierX2,
        bezierY2 = kf.bezierY2,
        vignette = kf.vignette ?: baseVignette,
        vignetteRadius = kf.vignetteRadius ?: baseVignetteRadius,
        filmGrain = kf.filmGrain ?: baseFilmGrain,
        highlightGlow = kf.highlightGlow ?: baseHighlightGlow,
        chromaticAberration = kf.chromaticAberration ?: baseChromaticAberration,
        sharpen = kf.sharpen ?: baseSharpen,
        radialBlur = kf.radialBlur ?: baseRadialBlur,
        sCurveContrast = kf.sCurveContrast ?: baseSCurveContrast,
        glitchIntensity = kf.glitchIntensity ?: baseGlitchIntensity,
        temperature = kf.temperature ?: baseTemperature,
        tint = kf.tint ?: baseTint,
      )

    val sorted = keyframes.sortedBy { it.offsetMs }
    val first = sorted.first()
    if (safeOffsetMs <= first.offsetMs) {
      return exactSnapshot(first)
    }

    val last = sorted.last()
    if (safeOffsetMs >= last.offsetMs) {
      return exactSnapshot(last)
    }

    var leftIndex = 0
    for (i in 0 until sorted.lastIndex) {
      if (sorted[i].offsetMs <= safeOffsetMs && sorted[i + 1].offsetMs >= safeOffsetMs) {
        leftIndex = i
        if (sorted[i].offsetMs < sorted[i + 1].offsetMs) {
          break
        }
      }
    }
    val left = sorted[leftIndex]
    val right = sorted[leftIndex + 1]

    if (safeOffsetMs == right.offsetMs) {
      return exactSnapshot(right)
    }
    if (safeOffsetMs == left.offsetMs || right.offsetMs <= left.offsetMs) {
      return exactSnapshot(left)
    }

    val span = (right.offsetMs - left.offsetMs).toDouble()
    val rawT = ((safeOffsetMs - left.offsetMs).toDouble() / span).coerceIn(0.0, 1.0)
    val eased =
      applyEasing(
        rawT = rawT,
        interpolation = left.interpolation,
        bezierX1 = left.bezierX1.toDouble(),
        bezierY1 = left.bezierY1.toDouble(),
        bezierX2 = left.bezierX2.toDouble(),
        bezierY2 = left.bezierY2.toDouble(),
      )

    return EvaluatedClipProperties(
      offsetMs = safeOffsetMs,
      scale = lerpFloat(left.scale, right.scale, eased),
      opacity = lerpFloat(left.opacity, right.opacity, eased),
      offsetX = lerpFloat(left.offsetX, right.offsetX, eased),
      offsetY = lerpFloat(left.offsetY, right.offsetY, eased),
      rotationDegrees = lerpFloat(left.rotationDegrees, right.rotationDegrees, eased),
      volume = lerpFloat(left.volume ?: baseVolume, right.volume ?: baseVolume, eased),
      interpolation = left.interpolation,
      depthBlur = lerpFloat(left.depthBlur ?: baseDepthBlur, right.depthBlur ?: baseDepthBlur, eased),
      depthFocusX = lerpFloat(left.depthFocusX ?: baseDepthFocusX, right.depthFocusX ?: baseDepthFocusX, eased),
      depthFocusY = lerpFloat(left.depthFocusY ?: baseDepthFocusY, right.depthFocusY ?: baseDepthFocusY, eased),
      depthFocusRange = lerpFloat(left.depthFocusRange ?: baseDepthFocusRange, right.depthFocusRange ?: baseDepthFocusRange, eased),
      bezierX1 = left.bezierX1,
      bezierY1 = left.bezierY1,
      bezierX2 = left.bezierX2,
      bezierY2 = left.bezierY2,
      vignette = lerpFloat(left.vignette ?: baseVignette, right.vignette ?: baseVignette, eased),
      vignetteRadius = lerpFloat(left.vignetteRadius ?: baseVignetteRadius, right.vignetteRadius ?: baseVignetteRadius, eased),
      filmGrain = lerpFloat(left.filmGrain ?: baseFilmGrain, right.filmGrain ?: baseFilmGrain, eased),
      highlightGlow = lerpFloat(left.highlightGlow ?: baseHighlightGlow, right.highlightGlow ?: baseHighlightGlow, eased),
      chromaticAberration = lerpFloat(left.chromaticAberration ?: baseChromaticAberration, right.chromaticAberration ?: baseChromaticAberration, eased),
      sharpen = lerpFloat(left.sharpen ?: baseSharpen, right.sharpen ?: baseSharpen, eased),
      radialBlur = lerpFloat(left.radialBlur ?: baseRadialBlur, right.radialBlur ?: baseRadialBlur, eased),
      sCurveContrast = lerpFloat(left.sCurveContrast ?: baseSCurveContrast, right.sCurveContrast ?: baseSCurveContrast, eased),
      glitchIntensity = lerpFloat(left.glitchIntensity ?: baseGlitchIntensity, right.glitchIntensity ?: baseGlitchIntensity, eased),
      temperature = lerpFloat(left.temperature ?: baseTemperature, right.temperature ?: baseTemperature, eased),
      tint = lerpFloat(left.tint ?: baseTint, right.tint ?: baseTint, eased),
    )
  }

  /**
   * Slices and shifts keyframes to match a sub-range `[rangeOffsetStartMs, rangeOffsetEndMs]`
   * within a clip, inserting deterministic boundary keyframes when keyframes span an edge.
   */
  fun sliceKeyframesForRange(
    keyframes: List<ClipKeyframe>,
    rangeOffsetStartMs: Long,
    rangeOffsetEndMs: Long,
    baseScale: Float = 1.0f,
    baseOpacity: Float = 1.0f,
    baseOffsetX: Float = 0.0f,
    baseOffsetY: Float = 0.0f,
    baseRotationDegrees: Float = 0.0f,
    baseVolume: Float = 1.0f,
    idPrefix: String = "kf_slice",
    baseDepthBlur: Float = ColorGradeBounds.DEFAULT_DEPTH_BLUR,
    baseDepthFocusX: Float = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
    baseDepthFocusY: Float = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_COORD,
    baseDepthFocusRange: Float = ColorGradeBounds.DEFAULT_DEPTH_FOCUS_RANGE,
    baseVignette: Float = ColorGradeBounds.DEFAULT_VIGNETTE,
    baseVignetteRadius: Float = ColorGradeBounds.DEFAULT_VIGNETTE_RADIUS,
    baseFilmGrain: Float = ColorGradeBounds.DEFAULT_FILM_GRAIN,
    baseHighlightGlow: Float = ColorGradeBounds.DEFAULT_HIGHLIGHT_GLOW,
    baseChromaticAberration: Float = ColorGradeBounds.DEFAULT_CHROMATIC_ABERRATION,
    baseSharpen: Float = ColorGradeBounds.DEFAULT_SHARPEN,
    baseRadialBlur: Float = ColorGradeBounds.DEFAULT_RADIAL_BLUR,
    baseSCurveContrast: Float = ColorGradeBounds.DEFAULT_SCURVE_CONTRAST,
    baseGlitchIntensity: Float = ColorGradeBounds.DEFAULT_GLITCH_INTENSITY,
    baseTemperature: Float = ColorGradeBounds.DEFAULT_TEMPERATURE,
    baseTint: Float = ColorGradeBounds.DEFAULT_TINT,
  ): List<ClipKeyframe> {
    if (keyframes.isEmpty() || rangeOffsetEndMs <= rangeOffsetStartMs) return emptyList()
    val sorted = keyframes.sortedBy { it.offsetMs }
    val hasVolumeKeyframes = sorted.any { it.volume != null }
    val hasDepthKeyframes =
      sorted.any {
        it.depthBlur != null ||
          it.depthFocusX != null ||
          it.depthFocusY != null ||
          it.depthFocusRange != null
      }
    val hasShaderKeyframes =
      sorted.any {
        it.vignette != null ||
          it.vignetteRadius != null ||
          it.filmGrain != null ||
          it.highlightGlow != null ||
          it.chromaticAberration != null ||
          it.sharpen != null ||
          it.radialBlur != null ||
          it.sCurveContrast != null ||
          it.glitchIntensity != null ||
          it.temperature != null ||
          it.tint != null
      }

    val inside =
      sorted
        .filter { it.offsetMs in rangeOffsetStartMs..rangeOffsetEndMs }
        .map { it.copy(offsetMs = it.offsetMs - rangeOffsetStartMs) }
        .toMutableList()

    if (inside.none { it.offsetMs == 0L }) {
      val needsStartAnchor = sorted.any { it.offsetMs < rangeOffsetStartMs } && sorted.any { it.offsetMs > rangeOffsetStartMs }
      if (needsStartAnchor) {
        val startEval =
          evaluateAt(
            offsetMs = rangeOffsetStartMs,
            keyframes = sorted,
            baseScale = baseScale,
            baseOpacity = baseOpacity,
            baseOffsetX = baseOffsetX,
            baseOffsetY = baseOffsetY,
            baseRotationDegrees = baseRotationDegrees,
            baseVolume = baseVolume,
            baseDepthBlur = baseDepthBlur,
            baseDepthFocusX = baseDepthFocusX,
            baseDepthFocusY = baseDepthFocusY,
            baseDepthFocusRange = baseDepthFocusRange,
            baseVignette = baseVignette,
            baseVignetteRadius = baseVignetteRadius,
            baseFilmGrain = baseFilmGrain,
            baseHighlightGlow = baseHighlightGlow,
            baseChromaticAberration = baseChromaticAberration,
            baseSharpen = baseSharpen,
            baseRadialBlur = baseRadialBlur,
            baseSCurveContrast = baseSCurveContrast,
            baseGlitchIntensity = baseGlitchIntensity,
            baseTemperature = baseTemperature,
            baseTint = baseTint,
          )
        inside.add(
          0,
          startEval.copy(offsetMs = 0L).toClipKeyframe(
            keyframeId = "${idPrefix}_start",
            includeVolume = hasVolumeKeyframes,
            includeDepth = hasDepthKeyframes,
            includeShaders = hasShaderKeyframes,
          ),
        )
      }
    }

    val targetDuration = rangeOffsetEndMs - rangeOffsetStartMs
    if (inside.none { it.offsetMs == targetDuration }) {
      val needsEndAnchor = sorted.any { it.offsetMs < rangeOffsetEndMs } && sorted.any { it.offsetMs > rangeOffsetEndMs }
      if (needsEndAnchor) {
        val endEval =
          evaluateAt(
            offsetMs = rangeOffsetEndMs,
            keyframes = sorted,
            baseScale = baseScale,
            baseOpacity = baseOpacity,
            baseOffsetX = baseOffsetX,
            baseOffsetY = baseOffsetY,
            baseRotationDegrees = baseRotationDegrees,
            baseVolume = baseVolume,
            baseDepthBlur = baseDepthBlur,
            baseDepthFocusX = baseDepthFocusX,
            baseDepthFocusY = baseDepthFocusY,
            baseDepthFocusRange = baseDepthFocusRange,
            baseVignette = baseVignette,
            baseVignetteRadius = baseVignetteRadius,
            baseFilmGrain = baseFilmGrain,
            baseHighlightGlow = baseHighlightGlow,
            baseChromaticAberration = baseChromaticAberration,
            baseSharpen = baseSharpen,
            baseRadialBlur = baseRadialBlur,
            baseSCurveContrast = baseSCurveContrast,
            baseGlitchIntensity = baseGlitchIntensity,
            baseTemperature = baseTemperature,
            baseTint = baseTint,
          )
        inside.add(
          endEval.copy(offsetMs = targetDuration).toClipKeyframe(
            keyframeId = "${idPrefix}_end",
            includeVolume = hasVolumeKeyframes,
            includeDepth = hasDepthKeyframes,
            includeShaders = hasShaderKeyframes,
          ),
        )
      }
    }

    return inside.sortedBy { it.offsetMs }
  }

  /**
   * Scales all keyframe timestamps proportionally when clip playback speed changes.
   */
  fun rescaleKeyframesForDuration(
    keyframes: List<ClipKeyframe>,
    oldDurationMs: Long,
    newDurationMs: Long,
  ): List<ClipKeyframe> {
    if (keyframes.isEmpty() || oldDurationMs <= 0L || newDurationMs <= 0L) return keyframes
    val ratio = newDurationMs.toDouble() / oldDurationMs.toDouble()
    return keyframes
      .map { kf ->
        val scaledOffset = (kf.offsetMs.toDouble() * ratio).toLong().coerceIn(0L, newDurationMs)
        kf.copy(offsetMs = scaledOffset)
      }
      .sortedBy { it.offsetMs }
  }

  private fun lerpFloat(start: Float, end: Float, t: Double): Float {
    val result = start.toDouble() + (end.toDouble() - start.toDouble()) * t
    return if (abs(result) < 1e-6) 0f else result.toFloat()
  }
}
