package com.example.core.model

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

enum class GraphicOverlayCategory(val label: String) {
  CINEMA_FRAME("Marcos Cine"),
  CALLOUT("Énfasis"),
  SOCIAL_BADGE("Badges EN"),
  DIVIDER("Separadores"),
}

/**
 * 100% offline procedural Canvas/Bitmap overlay preset integrated across both Compose live preview
 * and Media3 [CompositionCompiler.TimelineGraphicOverlayBitmapOverlay].
 */
data class GraphicOverlayPreset(
  val id: String,
  val title: String,
  val shortTag: String,
  val category: GraphicOverlayCategory,
  val description: String,
  val isLogo: Boolean = false,
  val isFullFrame: Boolean = false,
  val isAnimated: Boolean = false,
  val defaultScale: Float = 0.55f,
  val defaultDurationMs: Long = 3_500L,
  val bitmapWidthPx: Int = 360,
  val bitmapHeightPx: Int = 140,
) {
  val aspect: Float
    get() = bitmapWidthPx.toFloat() / bitmapHeightPx.coerceAtLeast(1).toFloat()
}

object GraphicOverlayLibrary {
  const val ID_CINEMA_LETTERBOX_239 = "cinema_letterbox_239"
  const val ID_CAMERA_VIEWFINDER_HUD = "camera_viewfinder_hud"
  const val ID_ANIMATED_ARROW_EMPHASIS = "animated_arrow_emphasis"
  const val ID_ANIMATED_CIRCLE_EMPHASIS = "animated_circle_emphasis"
  const val ID_BADGE_SUBSCRIBE_EN = "badge_subscribe_en"
  const val ID_BADGE_FOLLOW_EN = "badge_follow_en"
  const val ID_DIVIDER_CINEMA_LINE = "divider_cinema_line"
  const val ID_DIVIDER_TECH_TICKS = "divider_tech_ticks"

  val ALL: List<GraphicOverlayPreset> =
    listOf(
      GraphicOverlayPreset(
        id = ID_CINEMA_LETTERBOX_239,
        title = "Letterbox 2.39:1 Cine",
        shortTag = "2.39:1",
        category = GraphicOverlayCategory.CINEMA_FRAME,
        description = "Barras anamórficas mate 2.39:1 con borde especular sutil.",
        isLogo = true,
        isFullFrame = true,
        isAnimated = false,
        defaultScale = 1.0f,
        defaultDurationMs = 5_000L,
        bitmapWidthPx = 960,
        bitmapHeightPx = 540,
      ),
      GraphicOverlayPreset(
        id = ID_CAMERA_VIEWFINDER_HUD,
        title = "Visor Cámara Pro (REC)",
        shortTag = "HUD",
        category = GraphicOverlayCategory.CINEMA_FRAME,
        description = "Visor óptico con REC parpadeante, timecode vivo, batería y retícula.",
        isLogo = true,
        isFullFrame = true,
        isAnimated = true,
        defaultScale = 1.0f,
        defaultDurationMs = 5_000L,
        bitmapWidthPx = 960,
        bitmapHeightPx = 540,
      ),
      GraphicOverlayPreset(
        id = ID_ANIMATED_ARROW_EMPHASIS,
        title = "Flecha Énfasis Animada",
        shortTag = "ARROW",
        category = GraphicOverlayCategory.CALLOUT,
        description = "Flecha vectorial cian/ámbar con pulso animado de foco.",
        isLogo = false,
        isFullFrame = false,
        isAnimated = true,
        defaultScale = 0.48f,
        defaultDurationMs = 3_000L,
        bitmapWidthPx = 360,
        bitmapHeightPx = 160,
      ),
      GraphicOverlayPreset(
        id = ID_ANIMATED_CIRCLE_EMPHASIS,
        title = "Círculo Énfasis Animado",
        shortTag = "RING",
        category = GraphicOverlayCategory.CALLOUT,
        description = "Anillo de trazado progresivo cian para destacar detalles.",
        isLogo = false,
        isFullFrame = false,
        isAnimated = true,
        defaultScale = 0.45f,
        defaultDurationMs = 3_000L,
        bitmapWidthPx = 280,
        bitmapHeightPx = 280,
      ),
      GraphicOverlayPreset(
        id = ID_BADGE_SUBSCRIBE_EN,
        title = "Badge SUBSCRIBE",
        shortTag = "SUB EN",
        category = GraphicOverlayCategory.SOCIAL_BADGE,
        description = "Botón glass oscuro con acento ámbar/rojo en inglés.",
        isLogo = false,
        isFullFrame = false,
        isAnimated = true,
        defaultScale = 0.56f,
        defaultDurationMs = 3_500L,
        bitmapWidthPx = 420,
        bitmapHeightPx = 132,
      ),
      GraphicOverlayPreset(
        id = ID_BADGE_FOLLOW_EN,
        title = "Badge FOLLOW",
        shortTag = "FOLLOW",
        category = GraphicOverlayCategory.SOCIAL_BADGE,
        description = "Pill metálico Cian Eléctrico + FOLLOW en inglés.",
        isLogo = false,
        isFullFrame = false,
        isAnimated = true,
        defaultScale = 0.52f,
        defaultDurationMs = 3_500L,
        bitmapWidthPx = 380,
        bitmapHeightPx = 132,
      ),
      GraphicOverlayPreset(
        id = ID_DIVIDER_CINEMA_LINE,
        title = "Separador Cine Metálico",
        shortTag = "LINE",
        category = GraphicOverlayCategory.DIVIDER,
        description = "Línea divisoria metálica con rombo central de precisión.",
        isLogo = false,
        isFullFrame = false,
        isAnimated = false,
        defaultScale = 0.72f,
        defaultDurationMs = 3_000L,
        bitmapWidthPx = 560,
        bitmapHeightPx = 84,
      ),
      GraphicOverlayPreset(
        id = ID_DIVIDER_TECH_TICKS,
        title = "Separador Regla Técnica",
        shortTag = "TICKS",
        category = GraphicOverlayCategory.DIVIDER,
        description = "Regla graduada estilo monitor DaVinci con marcas tabulares.",
        isLogo = false,
        isFullFrame = false,
        isAnimated = false,
        defaultScale = 0.76f,
        defaultDurationMs = 3_000L,
        bitmapWidthPx = 560,
        bitmapHeightPx = 96,
      ),
    )

  fun findById(id: String?): GraphicOverlayPreset? =
    id?.let { key -> ALL.firstOrNull { it.id == key } }

  fun isFullFrameOverlay(stickerId: String?): Boolean =
    findById(stickerId)?.isFullFrame == true

  fun isAnimatedOverlay(stickerId: String?): Boolean =
    findById(stickerId)?.isAnimated == true

  fun preferredBitmapDimensions(stickerId: String?): Pair<Int, Int> {
    val preset = findById(stickerId) ?: return 360 to 140
    return preset.bitmapWidthPx to preset.bitmapHeightPx
  }

  fun preferredAspect(stickerId: String?): Float {
    val (w, h) = preferredBitmapDimensions(stickerId)
    return w.toFloat() / h.coerceAtLeast(1).toFloat()
  }

  /**
   * Renders a crisp procedural ARGB_8888 overlay bitmap cleanly offline.
   * For animated overlays, [elapsedMs] drives deterministic animation phase across Preview & Export.
   */
  fun renderProceduralOverlayBitmap(
    preset: GraphicOverlayPreset,
    widthPx: Int = preset.bitmapWidthPx,
    heightPx: Int = preset.bitmapHeightPx,
    elapsedMs: Long = 0L,
    durationMs: Long = preset.defaultDurationMs,
  ): Bitmap {
    val w = widthPx.coerceAtLeast(64)
    val h = heightPx.coerceAtLeast(48)
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val safeElapsed = elapsedMs.coerceAtLeast(0L)
    val safeDuration = durationMs.coerceAtLeast(400L)
    val phase = ((safeElapsed % 1_200L).toFloat() / 1_200f).coerceIn(0f, 1f)
    val pulse = 0.5f + 0.5f * sin(phase * 2.0 * PI).toFloat()

    when (preset.id) {
      ID_CINEMA_LETTERBOX_239 -> drawLetterbox239(canvas, w, h)
      ID_CAMERA_VIEWFINDER_HUD -> drawCameraViewfinderHud(canvas, w, h, safeElapsed, pulse)
      ID_ANIMATED_ARROW_EMPHASIS -> drawAnimatedArrow(canvas, w, h, pulse)
      ID_ANIMATED_CIRCLE_EMPHASIS -> drawAnimatedCircle(canvas, w, h, safeElapsed, safeDuration, pulse)
      ID_BADGE_SUBSCRIBE_EN -> drawSubscribeBadge(canvas, w, h, pulse)
      ID_BADGE_FOLLOW_EN -> drawFollowBadge(canvas, w, h, pulse)
      ID_DIVIDER_CINEMA_LINE -> drawCinemaDivider(canvas, w, h)
      ID_DIVIDER_TECH_TICKS -> drawTechTicksDivider(canvas, w, h)
    }

    return bitmap
  }

  private fun drawLetterbox239(canvas: Canvas, w: Int, h: Int) {
    val wf = w.toFloat()
    val hf = h.toFloat()
    // Target inner aperture aspect 2.39:1 centered inside the frame
    val targetOpenH = (wf / 2.39f).coerceIn(hf * 0.48f, hf * 0.84f)
    val barH = ((hf - targetOpenH) * 0.5f).coerceAtLeast(hf * 0.08f)

    val mattePaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(246, 6, 8, 12)
      }
    canvas.drawRect(0f, 0f, wf, barH, mattePaint)
    canvas.drawRect(0f, hf - barH, wf, hf, mattePaint)

    val hairlinePaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (hf * 0.004f).coerceAtLeast(1.5f)
        shader =
          LinearGradient(
            0f,
            0f,
            wf,
            0f,
            intArrayOf(
              Color.argb(30, 255, 255, 255),
              Color.argb(120, 0, 229, 255),
              Color.argb(120, 255, 179, 0),
              Color.argb(30, 255, 255, 255),
            ),
            null,
            Shader.TileMode.CLAMP,
          )
      }
    canvas.drawLine(0f, barH, wf, barH, hairlinePaint)
    canvas.drawLine(0f, hf - barH, wf, hf - barH, hairlinePaint)

    val stampPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 200, 214, 232)
        textSize = (barH * 0.34f).coerceAtLeast(10f)
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        letterSpacing = 0.14f
        textAlign = Paint.Align.RIGHT
      }
    canvas.drawText("ANAMORPHIC · 2.39:1", wf * 0.96f, hf - barH * 0.36f, stampPaint)
  }

  private fun drawCameraViewfinderHud(
    canvas: Canvas,
    w: Int,
    h: Int,
    elapsedMs: Long,
    pulse: Float,
  ) {
    val wf = w.toFloat()
    val hf = h.toFloat()
    val margin = minOf(wf, hf) * 0.055f
    val cornerLen = minOf(wf, hf) * 0.095f

    val bracketPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (minOf(wf, hf) * 0.006f).coerceAtLeast(2.2f)
        strokeCap = Paint.Cap.SQUARE
        color = Color.argb(218, 235, 244, 255)
      }

    // Top-left, Top-right, Bottom-left, Bottom-right viewfinder brackets
    canvas.drawLine(margin, margin, margin + cornerLen, margin, bracketPaint)
    canvas.drawLine(margin, margin, margin, margin + cornerLen, bracketPaint)

    canvas.drawLine(wf - margin - cornerLen, margin, wf - margin, margin, bracketPaint)
    canvas.drawLine(wf - margin, margin, wf - margin, margin + cornerLen, bracketPaint)

    canvas.drawLine(margin, hf - margin - cornerLen, margin, hf - margin, bracketPaint)
    canvas.drawLine(margin, hf - margin, margin + cornerLen, hf - margin, bracketPaint)

    canvas.drawLine(wf - margin - cornerLen, hf - margin, wf - margin, hf - margin, bracketPaint)
    canvas.drawLine(wf - margin, hf - margin - cornerLen, wf - margin, hf - margin, bracketPaint)

    // Center focus reticle
    val cx = wf * 0.5f
    val cy = hf * 0.5f
    val retR = minOf(wf, hf) * 0.055f
    val reticlePaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (minOf(wf, hf) * 0.0038f).coerceAtLeast(1.5f)
        color = Color.argb(180, 0, 229, 255)
      }
    canvas.drawCircle(cx, cy, retR, reticlePaint)
    canvas.drawLine(cx - retR * 1.45f, cy, cx - retR * 0.65f, cy, reticlePaint)
    canvas.drawLine(cx + retR * 0.65f, cy, cx + retR * 1.45f, cy, reticlePaint)
    canvas.drawLine(cx, cy - retR * 1.45f, cx, cy - retR * 0.65f, reticlePaint)
    canvas.drawLine(cx, cy + retR * 0.65f, cx, cy + retR * 1.45f, reticlePaint)

    // Top-left REC pill (synchronized blink with elapsedMs)
    val recBlinkOn = (elapsedMs / 500L) % 2L == 0L
    val recAlpha = if (recBlinkOn) 245 else 95
    val pillH = hf * 0.072f
    val pillW = wf * 0.135f
    val pillLeft = margin + cornerLen * 0.25f
    val pillTop = margin + cornerLen * 0.22f
    val pillBg =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(175, 9, 11, 15)
      }
    canvas.drawRoundRect(
      RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH),
      pillH * 0.32f,
      pillH * 0.32f,
      pillBg,
    )
    val recDotPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(recAlpha, 239, 68, 68)
      }
    canvas.drawCircle(pillLeft + pillH * 0.45f, pillTop + pillH * 0.5f, pillH * 0.20f, recDotPaint)

    val labelTextSize = (hf * 0.040f).coerceAtLeast(12f)
    val hudTextPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(242, 243, 247, 253)
        textSize = labelTextSize
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.LEFT
      }
    canvas.drawText("REC", pillLeft + pillH * 0.80f, pillTop + pillH * 0.67f, hudTextPaint)

    // Top-right Battery Gauge
    val batW = wf * 0.068f
    val batH = hf * 0.044f
    val batLeft = wf - margin - cornerLen * 0.25f - batW
    val batTop = pillTop + (pillH - batH) * 0.5f
    val batStroke =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.argb(220, 243, 247, 253)
      }
    canvas.drawRoundRect(RectF(batLeft, batTop, batLeft + batW, batTop + batH), 4f, 4f, batStroke)
    canvas.drawRect(batLeft + batW, batTop + batH * 0.28f, batLeft + batW + 4f, batTop + batH * 0.72f, bracketPaint)
    val batFill =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb((195 + (pulse * 50f).roundToInt()).coerceIn(0, 255), 0, 229, 255)
      }
    canvas.drawRoundRect(
      RectF(batLeft + 4f, batTop + 4f, batLeft + batW * 0.78f, batTop + batH - 4f),
      2f,
      2f,
      batFill,
    )

    // Bottom-left Live Timecode synced to elapsedMs
    val totalSec = elapsedMs / 1_000L
    val mins = (totalSec / 60L) % 60L
    val secs = totalSec % 60L
    val frames = ((elapsedMs % 1_000L) * 24L / 1_000L).coerceIn(0L, 23L)
    val tcText = "%02d:%02d:%02d:%02d".format(0, mins, secs, frames)
    val tcPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(240, 255, 179, 0)
        textSize = (hf * 0.040f).coerceAtLeast(12f)
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.LEFT
        setShadowLayer(4f, 0f, 1f, Color.BLACK)
      }
    canvas.drawText("TC $tcText", pillLeft, hf - margin - cornerLen * 0.25f, tcPaint)

    // Bottom-right Optics Specs
    val specPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(225, 226, 234, 246)
        textSize = (hf * 0.036f).coerceAtLeast(11f)
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
        setShadowLayer(4f, 0f, 1f, Color.BLACK)
      }
    canvas.drawText("24FPS · 180° · LOG-C", wf - margin - cornerLen * 0.25f, hf - margin - cornerLen * 0.25f, specPaint)
  }

  private fun drawAnimatedArrow(canvas: Canvas, w: Int, h: Int, pulse: Float) {
    val wf = w.toFloat()
    val hf = h.toFloat()
    val shiftX = (pulse - 0.5f) * (wf * 0.06f)

    val path =
      Path().apply {
        moveTo(wf * 0.08f + shiftX, hf * 0.34f)
        lineTo(wf * 0.56f + shiftX, hf * 0.34f)
        lineTo(wf * 0.56f + shiftX, hf * 0.14f)
        lineTo(wf * 0.88f + shiftX, hf * 0.50f)
        lineTo(wf * 0.56f + shiftX, hf * 0.86f)
        lineTo(wf * 0.56f + shiftX, hf * 0.66f)
        lineTo(wf * 0.08f + shiftX, hf * 0.66f)
        close()
      }
    val glowPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10f
        color = Color.argb((80 + 100 * pulse).roundToInt().coerceIn(0, 255), 0, 229, 255)
      }
    canvas.drawPath(path, glowPaint)

    val fillPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader =
          LinearGradient(
            wf * 0.08f,
            0f,
            wf * 0.88f,
            hf,
            Color.rgb(0, 229, 255),
            Color.rgb(255, 179, 0),
            Shader.TileMode.CLAMP,
          )
      }
    canvas.drawPath(path, fillPaint)

    val rimPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.WHITE
      }
    canvas.drawPath(path, rimPaint)
  }

  private fun drawAnimatedCircle(
    canvas: Canvas,
    w: Int,
    h: Int,
    elapsedMs: Long,
    durationMs: Long,
    pulse: Float,
  ) {
    val wf = w.toFloat()
    val hf = h.toFloat()
    val pad = minOf(wf, hf) * 0.12f
    val oval = RectF(pad, pad, wf - pad, hf - pad)

    val drawProgress =
      ((elapsedMs.toFloat() / (durationMs * 0.45f).coerceAtLeast(350f))).coerceIn(0.25f, 1.0f)
    val sweep = 360f * drawProgress

    val haloPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = minOf(wf, hf) * 0.085f
        strokeCap = Paint.Cap.ROUND
        color = Color.argb((65 + 75 * pulse).roundToInt().coerceIn(0, 255), 0, 229, 255)
      }
    canvas.drawArc(oval, -90f, sweep, false, haloPaint)

    val ringPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = minOf(wf, hf) * 0.042f
        strokeCap = Paint.Cap.ROUND
        shader =
          LinearGradient(
            0f,
            0f,
            wf,
            hf,
            Color.rgb(0, 229, 255),
            Color.rgb(255, 179, 0),
            Shader.TileMode.CLAMP,
          )
      }
    canvas.drawArc(oval, -90f, sweep, false, ringPaint)

    // Subtle inner dashed emphasis ring
    val dashPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.argb(175, 255, 255, 255)
        pathEffect = DashPathEffect(floatArrayOf(12f, 10f), pulse * 22f)
      }
    val innerPad = minOf(wf, hf) * 0.21f
    canvas.drawOval(RectF(innerPad, innerPad, wf - innerPad, hf - innerPad), dashPaint)
  }

  private fun drawSubscribeBadge(canvas: Canvas, w: Int, h: Int, pulse: Float) {
    val wf = w.toFloat()
    val hf = h.toFloat()
    val rect = RectF(6f, 6f, wf - 6f, hf - 6f)
    val radius = hf * 0.34f

    val bgPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader =
          LinearGradient(
            0f,
            0f,
            wf,
            hf,
            Color.argb(238, 18, 22, 31),
            Color.argb(238, 28, 17, 24),
            Shader.TileMode.CLAMP,
          )
      }
    canvas.drawRoundRect(rect, radius, radius, bgPaint)

    val borderPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        shader =
          LinearGradient(
            0f,
            0f,
            wf,
            hf,
            Color.argb(220, 255, 179, 0),
            Color.argb(200, 239, 68, 68),
            Shader.TileMode.CLAMP,
          )
      }
    canvas.drawRoundRect(rect, radius, radius, borderPaint)

    // Crimson/amber play icon circle on the left
    val cx = hf * 0.56f
    val cy = hf * 0.50f
    val circleR = hf * (0.25f + 0.025f * pulse)
    val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(239, 68, 68) }
    canvas.drawCircle(cx, cy, circleR, circlePaint)

    val playTri =
      Path().apply {
        val triR = circleR * 0.52f
        moveTo(cx - triR * 0.55f, cy - triR * 0.78f)
        lineTo(cx + triR * 0.95f, cy)
        lineTo(cx - triR * 0.55f, cy + triR * 0.78f)
        close()
      }
    val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    canvas.drawPath(playTri, whitePaint)

    val textPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(243, 247, 253)
        textSize = hf * 0.34f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
        textAlign = Paint.Align.LEFT
      }
    canvas.drawText("SUBSCRIBE", hf * 1.02f, hf * 0.62f, textPaint)
  }

  private fun drawFollowBadge(canvas: Canvas, w: Int, h: Int, pulse: Float) {
    val wf = w.toFloat()
    val hf = h.toFloat()
    val rect = RectF(6f, 6f, wf - 6f, hf - 6f)
    val radius = hf * 0.45f

    val bgPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader =
          LinearGradient(
            0f,
            0f,
            wf,
            hf,
            Color.argb(232, 12, 22, 34),
            Color.argb(232, 18, 32, 46),
            Shader.TileMode.CLAMP,
          )
      }
    canvas.drawRoundRect(rect, radius, radius, bgPaint)

    val borderPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.argb((185 + 65 * pulse).roundToInt().coerceIn(0, 255), 0, 229, 255)
      }
    canvas.drawRoundRect(rect, radius, radius, borderPaint)

    val accentDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 229, 255) }
    canvas.drawCircle(hf * 0.50f, hf * 0.50f, hf * 0.14f, accentDotPaint)

    val textPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(243, 247, 253)
        textSize = hf * 0.35f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.10f
        textAlign = Paint.Align.LEFT
      }
    canvas.drawText("+ FOLLOW", hf * 0.80f, hf * 0.62f, textPaint)
  }

  private fun drawCinemaDivider(canvas: Canvas, w: Int, h: Int) {
    val wf = w.toFloat()
    val hf = h.toFloat()
    val cy = hf * 0.5f

    val linePaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (hf * 0.06f).coerceAtLeast(3f)
        strokeCap = Paint.Cap.ROUND
        shader =
          LinearGradient(
            0f,
            cy,
            wf,
            cy,
            intArrayOf(
              Color.argb(0, 0, 229, 255),
              Color.argb(220, 0, 229, 255),
              Color.argb(255, 255, 255, 255),
              Color.argb(220, 255, 179, 0),
              Color.argb(0, 255, 179, 0),
            ),
            null,
            Shader.TileMode.CLAMP,
          )
      }
    canvas.drawLine(wf * 0.04f, cy, wf * 0.44f, cy, linePaint)
    canvas.drawLine(wf * 0.56f, cy, wf * 0.96f, cy, linePaint)

    val cx = wf * 0.5f
    val d = hf * 0.24f
    val diamond =
      Path().apply {
        moveTo(cx, cy - d)
        lineTo(cx + d, cy)
        lineTo(cx, cy + d)
        lineTo(cx - d, cy)
        close()
      }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 229, 255) }
    val strokePaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.WHITE
      }
    canvas.drawPath(diamond, fillPaint)
    canvas.drawPath(diamond, strokePaint)
  }

  private fun drawTechTicksDivider(canvas: Canvas, w: Int, h: Int) {
    val wf = w.toFloat()
    val hf = h.toFloat()
    val baseY = hf * 0.64f

    val railPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.argb(210, 179, 192, 212)
      }
    canvas.drawLine(wf * 0.05f, baseY, wf * 0.95f, baseY, railPaint)

    val tickCount = 24
    val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2f }
    for (i in 0..tickCount) {
      val x = wf * 0.06f + (wf * 0.88f) * (i.toFloat() / tickCount.toFloat())
      val isMajor = i % 4 == 0
      val isCenter = i == tickCount / 2
      val topY =
        when {
          isCenter -> hf * 0.16f
          isMajor -> hf * 0.28f
          else -> hf * 0.44f
        }
      tickPaint.color =
        when {
          isCenter -> Color.rgb(0, 229, 255)
          isMajor -> Color.rgb(255, 179, 0)
          else -> Color.argb(170, 179, 192, 212)
        }
      tickPaint.strokeWidth = if (isCenter) 4f else if (isMajor) 2.5f else 1.8f
      canvas.drawLine(x, topY, x, baseY, tickPaint)
    }
  }
}
