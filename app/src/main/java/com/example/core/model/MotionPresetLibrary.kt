package com.example.core.model

/**
 * 1-tap camera motion presets built on deterministic [KeyframeInterpolation.CUBIC_BEZIER]
 * curves shared identically by preview evaluation and Media3 export.
 */
data class MotionPreset(
  val id: String,
  val title: String,
  val subtitle: String,
  val tag: String,
  val bezierPreset: BezierCurvePreset,
  val startScale: Float,
  val endScale: Float,
  val startOffsetX: Float = 0.0f,
  val endOffsetX: Float = 0.0f,
  val startOffsetY: Float = 0.0f,
  val endOffsetY: Float = 0.0f,
  val startRotationDegrees: Float = 0.0f,
  val endRotationDegrees: Float = 0.0f,
  val peakScaleAtMid: Float? = null,
) {
  fun generateKeyframes(
    clipDurationMs: Long,
    keyframePrefix: String = id,
  ): List<ClipKeyframe> {
    val safeDuration = clipDurationMs.coerceAtLeast(300L)
    val startKf =
      ClipKeyframe(
        keyframeId = "${keyframePrefix}_start",
        offsetMs = 0L,
        scale = startScale,
        opacity = 1.0f,
        offsetX = startOffsetX,
        offsetY = startOffsetY,
        rotationDegrees = startRotationDegrees,
        interpolation = KeyframeInterpolation.CUBIC_BEZIER,
        bezierX1 = bezierPreset.x1,
        bezierY1 = bezierPreset.y1,
        bezierX2 = bezierPreset.x2,
        bezierY2 = bezierPreset.y2,
      )
    val raw = mutableListOf(startKf)

    if (peakScaleAtMid != null && safeDuration >= 400L) {
      val peakOffsetMs = (safeDuration * 0.28f).toLong().coerceIn(80L, safeDuration - 80L)
      raw +=
        ClipKeyframe(
          keyframeId = "${keyframePrefix}_peak",
          offsetMs = peakOffsetMs,
          scale = peakScaleAtMid,
          opacity = 1.0f,
          offsetX = (startOffsetX + endOffsetX) * 0.5f,
          offsetY = (startOffsetY + endOffsetY) * 0.5f,
          rotationDegrees = (startRotationDegrees + endRotationDegrees) * 0.5f,
          interpolation = KeyframeInterpolation.CUBIC_BEZIER,
          bezierX1 = BezierCurvePreset.SMOOTH.x1,
          bezierY1 = BezierCurvePreset.SMOOTH.y1,
          bezierX2 = BezierCurvePreset.SMOOTH.x2,
          bezierY2 = BezierCurvePreset.SMOOTH.y2,
        )
    }

    raw +=
      ClipKeyframe(
        keyframeId = "${keyframePrefix}_end",
        offsetMs = safeDuration,
        scale = endScale,
        opacity = 1.0f,
        offsetX = endOffsetX,
        offsetY = endOffsetY,
        rotationDegrees = endRotationDegrees,
        interpolation = KeyframeInterpolation.CUBIC_BEZIER,
        bezierX1 = bezierPreset.x1,
        bezierY1 = bezierPreset.y1,
        bezierX2 = bezierPreset.x2,
        bezierY2 = bezierPreset.y2,
      )

    return KeyframeValidator.normalizeKeyframes(raw, safeDuration)
  }
}

object MotionPresetLibrary {
  val ALL: List<MotionPreset> =
    listOf(
      MotionPreset(
        id = "motion_zoom_in_dramatic",
        title = "Zoom In Dramático",
        subtitle = "Acercamiento progresivo 1.00× → 1.24× con curva Dramática",
        tag = "ZOOM+",
        bezierPreset = BezierCurvePreset.DRAMATIC,
        startScale = 1.00f,
        endScale = 1.24f,
      ),
      MotionPreset(
        id = "motion_zoom_out_reveal",
        title = "Zoom Out Revelación",
        subtitle = "Apertura rápida 1.28× → 1.00× para revelar el entorno",
        tag = "ZOOM-",
        bezierPreset = BezierCurvePreset.SNAPPY,
        startScale = 1.28f,
        endScale = 1.00f,
      ),
      MotionPreset(
        id = "motion_pan_left_to_right",
        title = "Pan Izquierda → Derecha",
        subtitle = "Barrido horizontal fluido con encuadre 1.14×",
        tag = "PAN",
        bezierPreset = BezierCurvePreset.SMOOTH,
        startScale = 1.14f,
        endScale = 1.14f,
        startOffsetX = -0.10f,
        endOffsetX = 0.10f,
      ),
      MotionPreset(
        id = "motion_impact_pulse",
        title = "Pulso de Impacto",
        subtitle = "Golpe de escala 1.00× → 1.18× → 1.00× ideal para beats",
        tag = "PULSE",
        bezierPreset = BezierCurvePreset.PUNCH,
        startScale = 1.00f,
        endScale = 1.00f,
        peakScaleAtMid = 1.18f,
      ),
      MotionPreset(
        id = "motion_subtle_cine_tilt",
        title = "Rotación Sutil Cine",
        subtitle = "Inclinación holandesa leve -1.8° → +1.8°",
        tag = "TILT",
        bezierPreset = BezierCurvePreset.SMOOTH,
        startScale = 1.08f,
        endScale = 1.12f,
        startRotationDegrees = -1.8f,
        endRotationDegrees = 1.8f,
      ),
      MotionPreset(
        id = "motion_ken_burns_soft",
        title = "Ken Burns Suave",
        subtitle = "Desplazamiento diagonal + zoom orgánico para planos fijos",
        tag = "KBURN",
        bezierPreset = BezierCurvePreset.SMOOTH,
        startScale = 1.02f,
        endScale = 1.16f,
        startOffsetX = -0.04f,
        endOffsetX = 0.04f,
        startOffsetY = 0.03f,
        endOffsetY = -0.03f,
      ),
    )

  fun findById(id: String?): MotionPreset? =
    id?.let { key -> ALL.firstOrNull { it.id == key } }
}
