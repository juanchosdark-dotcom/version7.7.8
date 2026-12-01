package com.example.core.ai.local

import com.example.core.ai.api.AiInstructionStance
import com.example.core.ai.api.AiPilotActionPayload
import com.example.core.ai.api.AiPilotActionType
import com.example.core.ai.api.AiPilotAutonomyLevel
import com.example.core.ai.api.AiPilotDecisionRecord
import com.example.core.ai.api.AiPilotDecisionVerdict
import com.example.core.ai.api.AiPilotFocusMode
import com.example.core.ai.api.AiPilotSessionReport
import com.example.core.ai.api.ClipLumaMetrics
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.ai.api.ProjectEditMetrics
import com.example.core.model.AiPilotMemoryEntry
import com.example.core.model.BuiltInLutPresets
import com.example.core.model.BuiltInSubtitleStyles
import com.example.core.model.ClipKeyframe
import com.example.core.model.ClipKind
import com.example.core.model.MediaAsset
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.TrackType
import java.text.Normalizer
import java.time.Instant
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Autonomous on-device AI Pilot ("piloto con libre albedrío y criterio propio").
 *
 * Inspects real clip/timeline telemetry, challenges or adapts harmful/contradictory user
 * directives with human-readable reasoning, applies learned preferences from user Allow/Deny
 * feedback, and produces fully reversible, traceable decisions for both Short (<=30s) and
 * Long-form edits.
 */
object LocalAiPilotEngine {

  private data class DirectiveEvaluation(
    val stance: AiInstructionStance,
    val headline: String,
    val critiqueNotices: List<CritiqueDecisionInput>,
    val rejectedColorExtremes: Boolean = false,
    val rejectedSpeedExtremes: Boolean = false,
    val rejectedMuteOrStripSubtitles: Boolean = false,
    val rejectedHeavyZoom: Boolean = false,
    val wantsCinematicOrLut: Boolean = false,
    val wantsDynamicRhythm: Boolean = false,
    val wantsAudioCleanup: Boolean = false,
  )

  private data class CritiqueDecisionInput(
    val title: String,
    val reasonWhy: String,
    val evidence: String,
    val rejectedDirective: String,
    val alternativeTaken: String,
    val stance: AiInstructionStance,
  )

  fun planAndCritique(
    timeline: TimelineState,
    targetClip: TimelineClip,
    asset: MediaAsset?,
    projectMetrics: ProjectEditMetrics,
    clipMetrics: ClipLumaMetrics?,
    deviceProfile: DeviceProfile,
    focusMode: AiPilotFocusMode,
    autonomyLevel: AiPilotAutonomyLevel,
    userInstruction: String,
    learnedMemory: List<AiPilotMemoryEntry>,
  ): AiPilotSessionReport {
    val nowIso = Instant.now().toString()
    val sessionId = "pilot_${UUID.randomUUID().toString().take(8)}"
    val stepsLog = mutableListOf<String>()
    val trimmedInstruction = userInstruction.trim()

    val effectiveFocus = resolveEffectiveFocus(focusMode, timeline, asset)
    val resolvedStrategy =
      when (focusMode) {
        AiPilotFocusMode.SHORT_30S -> "Short ≤ 30 s (retención, gancho y ritmo ágil)"
        AiPilotFocusMode.LONG_VIDEO -> "Video largo (continuidad narrativa, audio limpio y color estable)"
        AiPilotFocusMode.FREE ->
          if (effectiveFocus == AiPilotFocusMode.SHORT_30S) {
            "Criterio autónomo → Enfoque Short ≤ 30 s (${timeline.totalDurationMs / 1000}s detectados)"
          } else {
            "Criterio autónomo → Enfoque Video largo (${timeline.totalDurationMs / 1000}s, ${projectMetrics.videoClipCount} clips)"
          }
      }

    val lumaSummary =
      clipMetrics?.let {
        "Luma ${(it.averageLuma * 100).roundToInt()}% · Contraste ${(it.contrastSpread * 100).roundToInt()}%"
      } ?: "Sin muestreo de píxeles (métricas de timeline)"
    val materialDigest =
      "${timeline.totalDurationMs / 1000.0}s · ${projectMetrics.videoClipCount} clips vídeo · ${projectMetrics.subtitleCount} subt. · $lumaSummary"

    stepsLog += "1/4 Material analizado: $materialDigest"
    stepsLog += "2/4 Estrategia elegida: $resolvedStrategy"

    val directiveEval =
      evaluateDirectiveCritique(
        rawInstruction = trimmedInstruction,
        effectiveFocus = effectiveFocus,
        targetClip = targetClip,
        projectMetrics = projectMetrics,
        clipMetrics = clipMetrics,
      )
    stepsLog += "3/4 Criterio ante instrucción (${directiveEval.stance.label}): ${directiveEval.headline}"

    val decisions = mutableListOf<AiPilotDecisionRecord>()
    val defaultVerdict =
      if (autonomyLevel == AiPilotAutonomyLevel.AUTONOMOUS) {
        AiPilotDecisionVerdict.EXECUTED
      } else {
        AiPilotDecisionVerdict.PROPOSED
      }

    // 1. Add explicit critique / refusal records when user prompt was questioned or modified
    directiveEval.critiqueNotices.forEachIndexed { idx, critique ->
      decisions +=
        AiPilotDecisionRecord(
          decisionId = "${sessionId}_crit_$idx",
          actionType = AiPilotActionType.CHALLENGE_NOTICE,
          title = critique.title,
          reasonWhy = critique.reasonWhy,
          evidence = critique.evidence,
          stance = critique.stance,
          verdict = AiPilotDecisionVerdict.NOTED,
          targetClipId = targetClip.clipId,
          parametersSummary = critique.alternativeTaken,
          payload =
            AiPilotActionPayload.CritiqueOnlyAction(
              rejectedDirective = critique.rejectedDirective,
              alternativeTaken = critique.alternativeTaken,
            ),
          executedAtIso = nowIso,
        )
    }

    // 2. Color & LUT decision based on real luminance + focus + learned bias
    val colorBias = memoryScoreFor(AiPilotActionType.COLOR_GRADE.memoryTopic, learnedMemory)
    if (colorBias <= -2 && !directiveEval.wantsCinematicOrLut) {
      stepsLog += "Memoria aplicada: omito ajuste de color porque rechazaste cambios de color repetidamente."
    } else if (targetClip.kind == ClipKind.VIDEO || targetClip.kind == ClipKind.ADJUSTMENT) {
      val colorDecision =
        buildColorDecision(
          sessionId = sessionId,
          targetClip = targetClip,
          projectMetrics = projectMetrics,
          clipMetrics = clipMetrics,
          effectiveFocus = effectiveFocus,
          directiveEval = directiveEval,
          colorBias = colorBias,
          verdict = defaultVerdict,
          nowIso = nowIso,
        )
      if (colorDecision != null) decisions += colorDecision
    }

    // 3. Rhythm / Speed pacing decision (especially relevant in Short vs Long)
    val speedBias = memoryScoreFor(AiPilotActionType.RHYTHM_SPEED_SHORT.memoryTopic, learnedMemory)
    if (speedBias < 0) {
      stepsLog += "Memoria aplicada: conservo velocidad 1.0x según tu preferencia previa."
    } else if (targetClip.kind == ClipKind.VIDEO && !targetClip.hasVariableSpeed) {
      val speedDecision =
        buildSpeedDecision(
          sessionId = sessionId,
          timeline = timeline,
          targetClip = targetClip,
          effectiveFocus = effectiveFocus,
          directiveEval = directiveEval,
          verdict = defaultVerdict,
          nowIso = nowIso,
        )
      if (speedDecision != null) decisions += speedDecision
    }

    // 4. Audio mix, non-destructive fades & ducking
    val audioBias = memoryScoreFor(AiPilotActionType.AUDIO_MIX_AND_FADES.memoryTopic, learnedMemory)
    if (audioBias < 0) {
      stepsLog += "Memoria aplicada: omito ajustes de audio por rechazo previo."
    } else if (!projectMetrics.selectedClipHasAudio) {
      stepsLog += "Inspección: '${targetClip.label}' no tiene pista de audio; se omite mezcla y fades de audio."
    } else if (projectMetrics.selectedClipHasAudio && targetClip.durationMs >= 1_200L) {
      val hasMusicTrack =
        timeline.clips.any { it.isEnabled && it.kind == ClipKind.AUDIO } &&
          timeline.clips.any { it.isEnabled && it.kind == ClipKind.VIDEO }
      val shouldDuck = hasMusicTrack && !timeline.duckingConfig.enabled
      if (!projectMetrics.selectedClipHasFades || shouldDuck || directiveEval.wantsAudioCleanup || directiveEval.rejectedMuteOrStripSubtitles) {
        val currentVol = targetClip.videoConfig?.volume ?: targetClip.audioConfig?.volume ?: 1.0f
        val fadeIn = if (effectiveFocus == AiPilotFocusMode.SHORT_30S) 180L else 420L
        val fadeOut = if (effectiveFocus == AiPilotFocusMode.SHORT_30S) 240L else 550L
        val safeVol = currentVol.coerceIn(0.75f, 1.05f)
        val stance =
          if (directiveEval.rejectedMuteOrStripSubtitles) AiInstructionStance.MATIZED
          else if (directiveEval.wantsAudioCleanup) AiInstructionStance.ACCEPTED_WITH_CRITERION
          else AiInstructionStance.AUTONOMOUS_INITIATIVE
        val reason =
          buildString {
            if (directiveEval.rejectedMuteOrStripSubtitles) {
              append("En lugar de silenciar todo como pediste, suavizo entradas/salidas para mantener claridad sin clics. ")
            } else if (effectiveFocus == AiPilotFocusMode.LONG_VIDEO) {
              append("En Video largo, fades amplios (${fadeIn}/${fadeOut} ms) evitan saltos bruscos de ambiente entre cortes. ")
            } else {
              append("Fades cortos (${fadeIn}/${fadeOut} ms) limpian el ataque del audio manteniendo energía de Short. ")
            }
            if (shouldDuck) {
              append("Además detecté pista de música junto al vídeo: activo ducking automático para priorizar la voz.")
            }
          }
        decisions +=
          AiPilotDecisionRecord(
            decisionId = "${sessionId}_audio",
            actionType = AiPilotActionType.AUDIO_MIX_AND_FADES,
            title = if (shouldDuck) "Suavizar fades + activar ducking voz/música" else "Suavizar fades de audio (${fadeIn}/${fadeOut} ms)",
            reasonWhy = reason.trim(),
            evidence = "Duración ${targetClip.durationMs} ms · Ducking previo ${if (timeline.duckingConfig.enabled) "ON" else "OFF"}",
            stance = stance,
            verdict = defaultVerdict,
            targetClipId = targetClip.clipId,
            parametersSummary = "Fade ${fadeIn}/${fadeOut}ms · Vol ${(safeVol * 100).roundToInt()}%${if (shouldDuck) " · Ducking ON" else ""}",
            payload =
              AiPilotActionPayload.AudioMixAction(
                targetClipId = targetClip.clipId,
                fadeInMs = fadeIn,
                fadeOutMs = fadeOut,
                volume = safeVol,
                enableDucking = shouldDuck,
              ),
            executedAtIso = nowIso,
          )
      }
    }

    // 5. Cut / Chapter markers
    val markerBias = memoryScoreFor(AiPilotActionType.CUT_MARKERS.memoryTopic, learnedMemory)
    val markersInside =
      timeline.markers.count { it.positionMs in (targetClip.timelineStartMs + 250L) until (targetClip.timelineEndMs - 250L) }
    if (markerBias >= 0 && targetClip.durationMs >= 2_200L && markersInside == 0) {
      val maxMarks =
        when {
          effectiveFocus == AiPilotFocusMode.SHORT_30S -> if (targetClip.durationMs >= 6_000L) 3 else 2
          deviceProfile.tier == DeviceMemoryTier.CONSERVATIVE -> 2
          else -> if (targetClip.durationMs >= 12_000L) 3 else 2
        }
      val step = targetClip.durationMs / (maxMarks + 1)
      val positions =
        (1..maxMarks).mapNotNull { idx ->
          val pos = targetClip.timelineStartMs + step * idx
          if (timeline.markers.any { abs(it.positionMs - pos) < 400L }) null else pos
        }
      if (positions.isNotEmpty()) {
        val labelPrefix = if (effectiveFocus == AiPilotFocusMode.SHORT_30S) "Beat Short" else "Capítulo IA"
        decisions +=
          AiPilotDecisionRecord(
            decisionId = "${sessionId}_markers",
            actionType = AiPilotActionType.CUT_MARKERS,
            title = "Marcar ${positions.size} puntos de ${if (effectiveFocus == AiPilotFocusMode.SHORT_30S) "ritmo visual" else "cambio de bloque"}",
            reasonWhy =
              if (effectiveFocus == AiPilotFocusMode.SHORT_30S) {
                "En Short conviene romper la monotonía visual cada ~${(step / 1000.0 * 10).roundToInt() / 10.0}s con B-roll o cambio de plano."
              } else {
                "Organiza tramos extensos en secciones claras para facilitar revisión y exportación por capítulos."
              },
            evidence = "$markersInside marcadores actuales en ${targetClip.durationMs} ms",
            stance =
              if (directiveEval.wantsDynamicRhythm) AiInstructionStance.ACCEPTED_WITH_CRITERION
              else AiInstructionStance.AUTONOMOUS_INITIATIVE,
            verdict = defaultVerdict,
            targetClipId = targetClip.clipId,
            parametersSummary = "${positions.size} marcas ($labelPrefix)",
            payload =
              AiPilotActionPayload.CutMarkersAction(
                positionsMs = positions,
                labels = positions.indices.map { "$labelPrefix ${it + 1}" },
              ),
            executedAtIso = nowIso,
          )
      }
    }

    // 6. Dynamic Keyframe motion (respects memory, existing keyframes, and Long-Video restraint)
    val motionBias = memoryScoreFor(AiPilotActionType.KEYFRAME_MOTION.memoryTopic, learnedMemory)
    val hasExistingMotion =
      (targetClip.videoConfig?.keyframes?.isNotEmpty() == true) ||
        (targetClip.videoConfig?.hasCrop == true)
    if (motionBias < 0) {
      stepsLog += "Memoria aplicada: omito zoom por keyframes porque lo rechazaste anteriormente."
    } else if (
      targetClip.kind == ClipKind.VIDEO &&
      !hasExistingMotion &&
      !directiveEval.rejectedHeavyZoom &&
      targetClip.durationMs >= 1_500L &&
      (effectiveFocus == AiPilotFocusMode.SHORT_30S || directiveEval.wantsDynamicRhythm || motionBias > 0)
    ) {
      val endScale = if (effectiveFocus == AiPilotFocusMode.SHORT_30S) 1.09f else 1.04f
      val endOffset = (targetClip.durationMs * 0.85f).roundToInt().toLong().coerceAtLeast(600L)
      decisions +=
        AiPilotDecisionRecord(
          decisionId = "${sessionId}_motion",
          actionType = AiPilotActionType.KEYFRAME_MOTION,
          title = "Zoom progresivo sutil (1.00x → ${"%.2f".format(endScale)}x)",
          reasonWhy =
            if (effectiveFocus == AiPilotFocusMode.SHORT_30S) {
              "El plano estático pierde retención en los primeros segundos; un empuje sutil mantiene la atención sin marear."
            } else {
              "Aportó dinamismo muy contenido (4%) acorde a tu indicación sin romper la estabilidad del plano."
            },
          evidence = "0 keyframes previos · Clip ${targetClip.durationMs} ms",
          stance =
            if (directiveEval.rejectedHeavyZoom) AiInstructionStance.MATIZED
            else AiInstructionStance.AUTONOMOUS_INITIATIVE,
          verdict = defaultVerdict,
          targetClipId = targetClip.clipId,
          parametersSummary = "Escala 1.00x → ${"%.2f".format(endScale)}x",
          payload =
            AiPilotActionPayload.KeyframeMotionAction(
              targetClipId = targetClip.clipId,
              keyframes =
                listOf(
                  ClipKeyframe(
                    keyframeId = "kf_pilot_in_${targetClip.clipId}",
                    offsetMs = 0L,
                    scale = 1.0f,
                    opacity = 1.0f,
                    offsetX = 0.0f,
                    offsetY = 0.01f,
                  ),
                  ClipKeyframe(
                    keyframeId = "kf_pilot_out_${targetClip.clipId}",
                    offsetMs = endOffset,
                    scale = endScale,
                    opacity = 1.0f,
                    offsetX = 0.0f,
                    offsetY = 0.0f,
                  ),
                ),
            ),
          executedAtIso = nowIso,
        )
    }

    // 7. Opening Hook Subtitle for Short focus when no subtitles exist and not avoided in memory
    val subBias = memoryScoreFor(AiPilotActionType.HOOK_SUBTITLE.memoryTopic, learnedMemory)
    val hasSubtitleTrack = timeline.tracks.any { it.type == TrackType.SUBTITLE }
    if (subBias < 0) {
      stepsLog += "Memoria aplicada: no inserto subtítulo automático por tu rechazo previo."
    } else if (
      hasSubtitleTrack &&
      effectiveFocus == AiPilotFocusMode.SHORT_30S &&
      projectMetrics.subtitleCount == 0 &&
      !directiveEval.rejectedMuteOrStripSubtitles &&
      targetClip.durationMs >= 1_500L
    ) {
      val hookEnd = minOf(2_400L, targetClip.durationMs).coerceAtLeast(1_000L)
      val hookText =
        buildCleanHookSubtitleText(
          timeline = timeline,
          targetClip = targetClip,
          asset = asset,
          userInstruction = trimmedInstruction,
        )
      decisions +=
        AiPilotDecisionRecord(
          decisionId = "${sessionId}_sub",
          actionType = AiPilotActionType.HOOK_SUBTITLE,
          title = "Insertar gancho inicial en subtítulos",
          reasonWhy = "Un Short sin texto en los primeros 2 s retiene menos en reproducción automática sin sonido; añado un gancho editable.",
          evidence = "0 subtítulos activos · Ventana 0–${hookEnd} ms",
          stance = AiInstructionStance.AUTONOMOUS_INITIATIVE,
          verdict = defaultVerdict,
          targetClipId = null,
          parametersSummary = "\"$hookText\" (0–${hookEnd}ms)",
          payload =
            AiPilotActionPayload.HookSubtitleAction(
              text = hookText,
              startMs = 0L,
              endMs = hookEnd,
              styleId = BuiltInSubtitleStyles.ALL.firstOrNull()?.styleId ?: "style_default",
            ),
          executedAtIso = nowIso,
        )
    }

    stepsLog +=
      if (autonomyLevel == AiPilotAutonomyLevel.AUTONOMOUS) {
        "4/4 Plan ejecutado con ${decisions.count { it.verdict == AiPilotDecisionVerdict.EXECUTED }} cambios aplicados y ${decisions.count { it.verdict == AiPilotDecisionVerdict.NOTED }} objeciones explicadas."
      } else {
        "4/4 Plan listo en modo supervisado (${decisions.count { it.verdict == AiPilotDecisionVerdict.PROPOSED }} acciones esperan Permitir / Denegar)."
      }

    return AiPilotSessionReport(
      sessionId = sessionId,
      focusMode = focusMode,
      resolvedStrategy = resolvedStrategy,
      autonomyLevel = autonomyLevel,
      userInstruction = trimmedInstruction,
      pilotCritiqueHeadline = directiveEval.headline,
      instructionStance = directiveEval.stance,
      materialDigest = materialDigest,
      stepsLog = stepsLog,
      decisions = decisions,
      isRunning = false,
      rolledBack = false,
      completedAtIso = nowIso,
    )
  }

  private fun resolveEffectiveFocus(
    focusMode: AiPilotFocusMode,
    timeline: TimelineState,
    asset: MediaAsset?,
  ): AiPilotFocusMode {
    if (focusMode != AiPilotFocusMode.FREE) return focusMode
    val (w, h) = asset?.fingerprint?.orientedResolution() ?: (null to null)
    val isPortrait = w != null && h != null && h > w
    val totalMs = timeline.totalDurationMs
    return when {
      totalMs <= 34_000L -> AiPilotFocusMode.SHORT_30S
      isPortrait && totalMs <= 45_000L -> AiPilotFocusMode.SHORT_30S
      else -> AiPilotFocusMode.LONG_VIDEO
    }
  }

  private fun evaluateDirectiveCritique(
    rawInstruction: String,
    effectiveFocus: AiPilotFocusMode,
    targetClip: TimelineClip,
    projectMetrics: ProjectEditMetrics,
    clipMetrics: ClipLumaMetrics?,
  ): DirectiveEvaluation {
    if (rawInstruction.isBlank()) {
      return DirectiveEvaluation(
        stance = AiInstructionStance.AUTONOMOUS_INITIATIVE,
        headline = "Libre albedrío activo: decidí las mejoras directamente a partir del material real.",
        critiqueNotices = emptyList(),
      )
    }

    val normalized = normalizeText(rawInstruction)
    val critiques = mutableListOf<CritiqueDecisionInput>()
    var rejectedColorExtremes = false
    var rejectedSpeedExtremes = false
    var rejectedMuteOrStrip = false
    var rejectedHeavyZoom = false

    val asksExtremeLight =
      containsAny(
        normalized,
        "sobreexpon",
        "brillo al max",
        "brillo max",
        "sube el brillo al 100",
        "quemar",
        "oscurecer todo",
        "glitch extremo",
        "glitch al max",
        "saturacion al max",
        "saturar al 100",
        "distorsion extrema",
      )
    if (asksExtremeLight) {
      rejectedColorExtremes = true
      val isAlreadyBright = clipMetrics != null && (clipMetrics.averageLuma >= 0.52f || clipMetrics.highlightsClippedRatio >= 0.12f)
      val safeLabel = sanitizeHookTopic(targetClip.label) ?: "el clip activo"
      val evidence =
        clipMetrics?.let {
          "Luma ${(it.averageLuma * 100).roundToInt()}% · Luces quemadas ${(it.highlightsClippedRatio * 100).roundToInt()}%"
        } ?: "Protección de rango dinámico en $safeLabel"
      critiques +=
        CritiqueDecisionInput(
          title = "Objeción: evité exposición/glitch destructivo",
          reasonWhy =
            if (isAlreadyBright) {
              "Pediste forzar brillo o efecto al máximo, pero el clip ya tiene zonas luminosas altas; hacerlo quemaría detalles irrecuperables. Lo maticé a una corrección tonal limpia."
            } else {
              "Aplicar brillo, saturación o glitch al límite destruye la legibilidad en pantalla móvil; sustituí el exceso por contraste y color cinematográfico controlado."
            },
          evidence = evidence,
          rejectedDirective = rawInstruction,
          alternativeTaken = "Gradación limpia y controlada sin clipping",
          stance = AiInstructionStance.MATIZED,
        )
    }

    val asksAggressiveSpeed =
      containsAny(
        normalized,
        "3x",
        "4x",
        "velocidad maxima",
        "ultra rapido",
        "acelerar mucho",
        "acelerar todo",
        "cortar a 3s",
        "cortar a 5s",
      )
    if (asksAggressiveSpeed) {
      rejectedSpeedExtremes = true
      val isTooShort = targetClip.durationMs < 3_000L
      val isLong = effectiveFocus == AiPilotFocusMode.LONG_VIDEO
      critiques +=
        CritiqueDecisionInput(
          title =
            if (isLong || isTooShort) "No aplicado literalmente: velocidad agresiva"
            else "Matizado: límite seguro de velocidad",
          reasonWhy =
            when {
              isTooShort ->
                "El clip dura apenas ${targetClip.durationMs / 1000.0}s; acelerarlo a 3x-4x lo dejaría por debajo de 1 segundo e imposible de leer."
              isLong ->
                "Estamos en criterio de Video largo: una aceleración extrema rompe el ritmo narrativo y el audio; mantengo cadencia natural."
              else ->
                "En Short una aceleración de 3x-4x vuelve incomprensible el audio y los cortes; limito el empuje a 1.25x conservando el tono."
            },
          evidence = "Duración clip: ${targetClip.durationMs} ms · Modo ${effectiveFocus.label}",
          rejectedDirective = rawInstruction,
          alternativeTaken =
            if (isLong || isTooShort) "Velocidad conservada en 1.0x" else "Ritmo ajustado suavemente (≤1.25x con pitch)",
          stance =
            if (isLong || isTooShort) AiInstructionStance.REJECTED_BY_PILOT
            else AiInstructionStance.MATIZED,
        )
    }

    val asksStripAudioOrSubs =
      containsAny(
        normalized,
        "sin subtitulos",
        "quita subtitulos",
        "borra subtitulos",
        "sin audio",
        "silencia todo",
        "silenciar todo",
        "quita el audio",
        "mudo",
      )
    if (asksStripAudioOrSubs && (projectMetrics.subtitleCount > 0 || projectMetrics.selectedClipHasAudio || effectiveFocus == AiPilotFocusMode.SHORT_30S)) {
      rejectedMuteOrStrip = true
      critiques +=
        CritiqueDecisionInput(
          title = "Cuestionado: no eliminé audio ni subtítulos",
          reasonWhy =
            "Dejar el proyecto mudo o sin subtítulos reduce drásticamente la retención e inteligibilidad. Rechazo borrarlos y en su lugar suavizo los fades del audio.",
          evidence = "Subtítulos: ${projectMetrics.subtitleCount} · Audio activo: ${projectMetrics.selectedClipHasAudio}",
          rejectedDirective = rawInstruction,
          alternativeTaken = "Conservar pistas + fades limpios",
          stance = AiInstructionStance.REJECTED_BY_PILOT,
        )
    }

    val asksHeavyZoom = containsAny(normalized, "zoom fuerte", "zoom extremo", "mucho movimiento", "sacudida")
    val hasConflict = (targetClip.videoConfig?.keyframes?.isNotEmpty() == true) ||
      (targetClip.videoConfig?.hasCrop == true) ||
      projectMetrics.pipClipCount > 0
    if (asksHeavyZoom && hasConflict) {
      rejectedHeavyZoom = true
      critiques +=
        CritiqueDecisionInput(
          title = "Cuestionado: conflicto de encuadre/keyframes",
          reasonWhy =
            "El clip ya posee keyframes, recorte o PiP activos; sumar un zoom brusco generaría saltos y desalineación de encuadre.",
          evidence = "Keyframes: ${targetClip.videoConfig?.keyframes?.size ?: 0} · PiP: ${projectMetrics.pipClipCount}",
          rejectedDirective = rawInstruction,
          alternativeTaken = "Encuadre actual preservado",
          stance = AiInstructionStance.REJECTED_BY_PILOT,
        )
    }

    val wantsCinematicOrLut = containsAny(normalized, "cine", "lut", "color", "calido", "teal", "contraste")
    val wantsDynamicRhythm = containsAny(normalized, "dinamic", "ritmo", "short", "gancho", "rapido", "agil")
    val wantsAudioCleanup = containsAny(normalized, "audio", "voz", "sonido", "musica", "fade", "ducking")

    val overallStance =
      when {
        critiques.any { it.stance == AiInstructionStance.REJECTED_BY_PILOT } ->
          AiInstructionStance.REJECTED_BY_PILOT
        critiques.isNotEmpty() -> AiInstructionStance.MATIZED
        else -> AiInstructionStance.ACCEPTED_WITH_CRITERION
      }

    val headline =
      when (overallStance) {
        AiInstructionStance.REJECTED_BY_PILOT ->
          "Cuestioné parte de tu instrucción porque perjudicaba el resultado real; apliqué alternativas seguras."
        AiInstructionStance.MATIZED ->
          "Maticé tu petición para ajustarla a la luminancia, duración y legibilidad real del clip."
        AiInstructionStance.ACCEPTED_WITH_CRITERION ->
          "Tu indicación encaja bien con el material; ajusté los valores exactos con criterio propio."
        AiInstructionStance.AUTONOMOUS_INITIATIVE ->
          "Libre albedrío activo: decidí las mejoras directamente a partir del material real."
      }

    return DirectiveEvaluation(
      stance = overallStance,
      headline = headline,
      critiqueNotices = critiques,
      rejectedColorExtremes = rejectedColorExtremes,
      rejectedSpeedExtremes = rejectedSpeedExtremes,
      rejectedMuteOrStripSubtitles = rejectedMuteOrStrip,
      rejectedHeavyZoom = rejectedHeavyZoom,
      wantsCinematicOrLut = wantsCinematicOrLut,
      wantsDynamicRhythm = wantsDynamicRhythm,
      wantsAudioCleanup = wantsAudioCleanup,
    )
  }

  private fun buildColorDecision(
    sessionId: String,
    targetClip: TimelineClip,
    projectMetrics: ProjectEditMetrics,
    clipMetrics: ClipLumaMetrics?,
    effectiveFocus: AiPilotFocusMode,
    directiveEval: DirectiveEvaluation,
    colorBias: Int,
    verdict: AiPilotDecisionVerdict,
    nowIso: String,
  ): AiPilotDecisionRecord? {
    val stance =
      if (directiveEval.rejectedColorExtremes) AiInstructionStance.MATIZED
      else if (directiveEval.wantsCinematicOrLut) AiInstructionStance.ACCEPTED_WITH_CRITERION
      else AiInstructionStance.AUTONOMOUS_INITIATIVE

    val preferTealOrange =
      effectiveFocus == AiPilotFocusMode.SHORT_30S || directiveEval.wantsCinematicOrLut
    val chosenLutId =
      when {
        colorBias < 0 -> BuiltInLutPresets.REC709_CLEAN.id
        preferTealOrange -> BuiltInLutPresets.TEAL_ORANGE.id
        else -> BuiltInLutPresets.REC709_CLEAN.id
      }
    val lutStrength = if (preferTealOrange && colorBias >= 0) 0.45f else 0.30f

    return when {
      clipMetrics != null && (clipMetrics.averageLuma < 0.40f || clipMetrics.darkFrameRatio >= 0.45f) ->
        AiPilotDecisionRecord(
          decisionId = "${sessionId}_color",
          actionType = AiPilotActionType.COLOR_GRADE,
          title = "Recuperar exposición en sombra + color limpio",
          reasonWhy =
            "Las muestras reales arrojan baja luminancia (${(clipMetrics.averageLuma * 100).roundToInt()}%); levanto exposición suave y microcontraste sin lavarlo.",
          evidence = "Luma ${(clipMetrics.averageLuma * 100).roundToInt()}% · ${(clipMetrics.darkFrameRatio * 100).roundToInt()}% oscuros",
          stance = stance,
          verdict = verdict,
          targetClipId = targetClip.clipId,
          parametersSummary = "Brillo +0.11 · Contraste 1.12 · Vibrance +0.16 · LUT $chosenLutId",
          payload =
            AiPilotActionPayload.ColorGradeAction(
              targetClipId = targetClip.clipId,
              brightness = 0.11f,
              contrast = 1.12f,
              saturation = 1.05f,
              vibrance = 0.16f,
              temperature = 0.04f,
              lutPresetId = chosenLutId,
              lutStrength = lutStrength,
              spanStartMs = targetClip.timelineStartMs,
              spanEndMs = targetClip.timelineEndMs,
            ),
          executedAtIso = nowIso,
        )

      clipMetrics != null && clipMetrics.highlightsClippedRatio > 0.18f ->
        AiPilotDecisionRecord(
          decisionId = "${sessionId}_color",
          actionType = AiPilotActionType.COLOR_GRADE,
          title = "Proteger altas luces y equilibrar tono",
          reasonWhy =
            "Detecté zonas sobreexpuestas (${(clipMetrics.highlightsClippedRatio * 100).roundToInt()}%); reduzco brillo levemente para conservar detalle.",
          evidence = "Clipping ${(clipMetrics.highlightsClippedRatio * 100).roundToInt()}% · Luma ${(clipMetrics.averageLuma * 100).roundToInt()}%",
          stance = if (directiveEval.rejectedColorExtremes) AiInstructionStance.MATIZED else stance,
          verdict = verdict,
          targetClipId = targetClip.clipId,
          parametersSummary = "Brillo -0.06 · Contraste 0.96 · Vibrance +0.10",
          payload =
            AiPilotActionPayload.ColorGradeAction(
              targetClipId = targetClip.clipId,
              brightness = -0.06f,
              contrast = 0.96f,
              saturation = 1.02f,
              vibrance = 0.10f,
              temperature = -0.03f,
              lutPresetId = BuiltInLutPresets.REC709_CLEAN.id,
              lutStrength = 0.25f,
              spanStartMs = targetClip.timelineStartMs,
              spanEndMs = targetClip.timelineEndMs,
            ),
          executedAtIso = nowIso,
        )

      !projectMetrics.hasAdjustmentLayer || directiveEval.wantsCinematicOrLut || directiveEval.rejectedColorExtremes -> {
        val contrast = if (effectiveFocus == AiPilotFocusMode.SHORT_30S) 1.11f else 1.07f
        val vibrance = if (effectiveFocus == AiPilotFocusMode.SHORT_30S) 0.18f else 0.10f
        AiPilotDecisionRecord(
          decisionId = "${sessionId}_color",
          actionType = AiPilotActionType.COLOR_GRADE,
          title = if (effectiveFocus == AiPilotFocusMode.SHORT_30S) "Look contrastado de Short ($chosenLutId)" else "Balance cromático natural ($chosenLutId)",
          reasonWhy =
            if (directiveEval.rejectedColorExtremes) {
              "Sustituí los extremos pedidos por una gradación calibrada que aporta presencia sin quemar la imagen."
            } else if (effectiveFocus == AiPilotFocusMode.SHORT_30S) {
              "Sin capa de ajuste activa: aplico vibrance y contraste moderado para destacar en feed móvil."
            } else {
              "Aplico balance limpio Rec.709 para mantener consistencia visual en todo el tramo largo."
            },
          evidence = "Capa ajuste previa: ${if (projectMetrics.hasAdjustmentLayer) "Sí" else "No"} · Clip ${targetClip.durationMs} ms",
          stance = stance,
          verdict = verdict,
          targetClipId = targetClip.clipId,
          parametersSummary = "Contraste $contrast · Vibrance +$vibrance · LUT $chosenLutId (${(lutStrength * 100).roundToInt()}%)",
          payload =
            AiPilotActionPayload.ColorGradeAction(
              targetClipId = targetClip.clipId,
              brightness = 0.02f,
              contrast = contrast,
              saturation = 1.03f,
              vibrance = vibrance,
              temperature = 0.03f,
              lutPresetId = chosenLutId,
              lutStrength = lutStrength,
              spanStartMs = targetClip.timelineStartMs,
              spanEndMs = targetClip.timelineEndMs,
            ),
          executedAtIso = nowIso,
        )
      }

      else -> null
    }
  }

  private fun buildSpeedDecision(
    sessionId: String,
    timeline: TimelineState,
    targetClip: TimelineClip,
    effectiveFocus: AiPilotFocusMode,
    directiveEval: DirectiveEvaluation,
    verdict: AiPilotDecisionVerdict,
    nowIso: String,
  ): AiPilotDecisionRecord? {
    // Only adjust speed automatically when in Short focus and duration benefits from tightening (>7s or total >30s)
    val needsShortTrimPace =
      effectiveFocus == AiPilotFocusMode.SHORT_30S &&
        (timeline.totalDurationMs > 30_000L || targetClip.durationMs >= 7_000L) &&
        abs(targetClip.speed - 1.0f) < 0.02f
    if (!needsShortTrimPace) return null

    val targetSpeed =
      if (timeline.totalDurationMs > 30_000L) {
        (timeline.totalDurationMs.toFloat() / 28_000f).coerceIn(1.15f, 1.35f)
      } else {
        1.15f
      }
    val roundedSpeed = (targetSpeed * 20f).roundToInt() / 20f
    return AiPilotDecisionRecord(
      decisionId = "${sessionId}_speed",
      actionType = AiPilotActionType.RHYTHM_SPEED_SHORT,
      title = "Ajustar ritmo a ${"%.2f".format(roundedSpeed)}x para formato Short",
      reasonWhy =
        if (directiveEval.rejectedSpeedExtremes) {
          "Rechacé acelerar a 3x-4x; aplico ${"%.2f".format(roundedSpeed)}x manteniendo tono de voz (Pitch ON) para agilizar sin deformar."
        } else {
          "Para sostener el pulso de un Short ≤30s sobre un tramo de ${targetClip.durationMs / 1000.0}s, un ajuste sutil a ${"%.2f".format(roundedSpeed)}x mejora el ritmo."
        },
      evidence = "Timeline ${timeline.totalDurationMs / 1000.0}s · Clip ${targetClip.durationMs} ms",
      stance =
        if (directiveEval.rejectedSpeedExtremes) AiInstructionStance.MATIZED
        else AiInstructionStance.AUTONOMOUS_INITIATIVE,
      verdict = verdict,
      targetClipId = targetClip.clipId,
      parametersSummary = "Velocidad ${"%.2f".format(roundedSpeed)}x · Conservar tono ON",
      payload =
        AiPilotActionPayload.RhythmSpeedAction(
          targetClipId = targetClip.clipId,
          targetSpeed = roundedSpeed,
          preservePitch = true,
        ),
      executedAtIso = nowIso,
    )
  }

  fun memoryScoreFor(
    topic: String,
    memory: List<AiPilotMemoryEntry>,
  ): Int =
    memory
      .filter { it.topic == topic }
      .sumOf { if (it.outcome == OUTCOME_PREFER) it.strength else -it.strength }

  fun recordLearning(
    existing: List<AiPilotMemoryEntry>,
    actionType: AiPilotActionType,
    approved: Boolean,
    customNote: String? = null,
  ): List<AiPilotMemoryEntry> {
    if (actionType == AiPilotActionType.CHALLENGE_NOTICE) return existing
    val outcome = if (approved) OUTCOME_PREFER else OUTCOME_AVOID
    val biasLabel =
      if (approved) {
        "Mantener ${actionType.label.lowercase()}"
      } else {
        "Evitar ${actionType.label.lowercase()}"
      }
    val note =
      customNote ?: if (approved) {
        "Permitiste ${actionType.label}; el piloto priorizará este criterio en futuras pasadas."
      } else {
        "Denegaste ${actionType.label}; el piloto evitará repetirlo por defecto."
      }
    val nowIso = Instant.now().toString()
    val existingIdx =
      existing.indexOfFirst { it.topic == actionType.memoryTopic && it.outcome == outcome }
    val updatedList = existing.toMutableList()
    if (existingIdx >= 0) {
      val prev = updatedList[existingIdx]
      updatedList[existingIdx] =
        prev.copy(
          strength = (prev.strength + 1).coerceAtMost(5),
          note = note,
          recordedAtIso = nowIso,
        )
    } else {
      // Remove opposing weak bias if user changed mind cleanly
      updatedList.removeAll { it.topic == actionType.memoryTopic && it.outcome != outcome && it.strength <= 1 }
      updatedList.add(
        0,
        AiPilotMemoryEntry(
          memoryId = "mem_${UUID.randomUUID().toString().take(6)}",
          topic = actionType.memoryTopic,
          preferenceBias = biasLabel,
          outcome = outcome,
          strength = 1,
          note = note,
          recordedAtIso = nowIso,
        ),
      )
    }
    return updatedList.take(12)
  }

  internal fun buildCleanHookSubtitleText(
    timeline: TimelineState,
    targetClip: TimelineClip,
    asset: MediaAsset?,
    userInstruction: String,
  ): String {
    val isEnglish = isEnglishAudienceContext(timeline, targetClip, asset, userInstruction)
    val topic =
      extractCleanTopicForHook(targetClip.label)
        ?: extractCleanTopicForHook(asset?.displayName)

    if (isEnglish) {
      return when {
        topic != null && topic.length <= 18 -> "Watch this: $topic"
        targetClip.durationMs >= 10_000L -> "Wait until you see the end"
        else -> "Wait until you see this"
      }
    }

    return when {
      topic != null && topic.length <= 18 -> "Mira esto: $topic"
      targetClip.durationMs >= 10_000L -> "No te pierdas el final"
      else -> "Espera a ver esto"
    }
  }

  private fun isEnglishAudienceContext(
    timeline: TimelineState,
    targetClip: TimelineClip,
    asset: MediaAsset?,
    userInstruction: String,
  ): Boolean {
    val normInstr = normalizeText(userInstruction)
    if (
      containsAny(
        normInstr,
        "english",
        "ingles",
        "en ingles",
        "audience usa",
        "us audience",
        "uk audience",
        "angloparlante",
        "watch this",
        "wait until",
        "stop scrolling",
      )
    ) {
      return true
    }
    if (containsAny(normInstr, "espanol", "castellano", "latino")) {
      return false
    }

    val existingSubText =
      timeline.clips
        .filter { it.isEnabled && it.kind == ClipKind.SUBTITLE }
        .joinToString(" ") { it.subtitleConfig?.text ?: it.label }
        .lowercase()
    val englishStopwords =
      setOf(
        "the", "this", "that", "you", "your", "wait", "watch", "why", "how",
        "what", "here", "for", "with", "dont", "don't", "never", "stop", "see",
      )
    val subHits =
      existingSubText
        .split(Regex("[^a-z']+"))
        .count { it in englishStopwords }
    if (subHits >= 2) return true

    val labelWords =
      listOfNotNull(
        extractCleanTopicForHook(targetClip.label),
        extractCleanTopicForHook(asset?.displayName),
      ).joinToString(" ")
        .lowercase()
        .split(Regex("[^a-z]+"))
    val englishLabelWords =
      setOf("trick", "hack", "wait", "watch", "review", "tutorial", "unboxing", "vlog", "morning", "night", "routine", "tips", "secret", "demo")
    return labelWords.any { it in englishLabelWords }
  }

  private fun extractCleanTopicForHook(rawLabel: String?): String? {
    if (rawLabel.isNullOrBlank()) return null
    val base =
      rawLabel
        .substringBeforeLast(".")
        .replace('_', ' ')
        .replace('-', ' ')
        .trim()
    if (base.isBlank()) return null

    val genericOrInternalTokens =
      setOf(
        "vid", "pxl", "img", "mov", "dcim", "mvimg", "rec", "screen", "recording",
        "video", "camera", "clip", "track", "t", "v1", "v2", "a1", "a2",
        "asset", "sub", "adj", "ov", "untitled", "draft", "pista", "del",
      )

    val cleanedTokens =
      base.split(Regex("\\s+")).filter { token ->
        val clean = token.trim()
        val lower = normalizeText(clean)
        if (clean.length < 3) return@filter false
        if (Regex(".*\\d+.*").matches(lower)) return@filter false
        if (Regex("^[0-9a-f]{6,}$").matches(lower)) return@filter false
        if (lower in genericOrInternalTokens) return@filter false
        if (Regex("^(clip|track|asset|sub|adj|ov|vid|pxl|img|mov).*").matches(lower) && clean.any { it.isDigit() }) {
          return@filter false
        }
        clean.any { it.isLetter() }
      }

    if (cleanedTokens.isEmpty()) return null
    val candidate = cleanedTokens.take(3).joinToString(" ").trim()
    val normCandidate = normalizeText(candidate)
    if (normCandidate in setOf("punto clave", "sin titulo", "video clip")) return null
    return candidate.replaceFirstChar { ch ->
      if (ch.isLowerCase()) ch.titlecase() else ch.toString()
    }
  }

  private fun sanitizeHookTopic(rawLabel: String?): String? =
    extractCleanTopicForHook(rawLabel)

  private fun normalizeText(raw: String): String =
    Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
      .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")

  private fun containsAny(text: String, vararg tokens: String): Boolean =
    tokens.any { text.contains(it) }

  const val OUTCOME_PREFER = "LEARNED_PREFER"
  const val OUTCOME_AVOID = "LEARNED_AVOID"
}
