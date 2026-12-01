package com.example.core.ai.agent

import com.example.core.model.CinemaLookLibrary
import com.example.core.model.GraphicOverlayLibrary
import com.example.core.model.MotionPresetLibrary
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

enum class AgentToolName(
  val toolId: String,
  val displayName: String,
  val description: String,
) {
  RHYTHM_AND_CUTS(
    toolId = "ritmo_y_cortes",
    displayName = "Ritmo y Cortes",
    description = "Detecta y recorta pausas/silencios, divide clips, ajusta velocidad (0.25x-4.0x) y añade marcadores de ritmo.",
  ),
  FRAMING_AND_MOTION(
    toolId = "encuadre_y_movimiento",
    displayName = "Encuadre y Movimiento",
    description = "Aplica zoom dinámico, curvas CubicBezier de cámara (MotionPresetLibrary), reencuadre vertical/aspecto y transiciones.",
  ),
  VISUAL_FX_AND_COLOR(
    toolId = "efectos_visuales_y_color",
    displayName = "Efectos Visuales y Color",
    description = "Aplica archivos .cube LUT, looks cinematográficos, shaders OpenGL ES y overlays vectoriales offline.",
  ),
  SUBTITLES_AND_AUDIO(
    toolId = "subtitulos_y_audio",
    displayName = "Subtítulos y Audio",
    description = "Traduce/estiliza subtítulos para Shorts, nivela y mezcla audio con fades/auto-ducking y prepara exportación + SEO.",
  );

  companion object {
    fun fromToolId(id: String?): AgentToolName? =
      entries.firstOrNull { it.toolId.equals(id?.trim(), ignoreCase = true) }
  }
}

enum class LocalLlmBackendKind(val label: String) {
  EMBEDDED_HEURISTIC("Motor Agéntico Local (On-Device)"),
  OLLAMA_HTTP("Servidor Ollama (LAN / Local)"),
  LLAMA_CPP_HTTP("Servidor llama.cpp (OpenAI JSON)"),
}

data class LocalLlmEndpointConfig(
  val backendKind: LocalLlmBackendKind = LocalLlmBackendKind.EMBEDDED_HEURISTIC,
  val baseUrl: String = "http://127.0.0.1:11434",
  val modelName: String = "qwen2.5:7b-instruct",
  val timeoutMs: Int = 8_000,
  val fallbackToEmbeddedOnError: Boolean = true,
)

enum class AgentMacroPreset(
  val macroId: String,
  val title: String,
  val subtitle: String,
  val naturalPrompt: String,
) {
  AUTO_SHORT_VIRAL_ES_EN(
    macroId = "macro_auto_short_viral_es_en",
    title = "Auto-Short Viral es→en",
    subtitle = "Corta pausas · Reencuadre 9:16 + Zoom CubicBezier · Subtítulos EN Pop · Social 60fps",
    naturalPrompt =
      "Corta las pausas largas, reencuadra 9:16 con zoom dinámico al inicio y transición zoom entre clips, " +
        "traduce mis subtítulos al inglés con estilo llamativo para Shorts, mezcla audio con ducking " +
        "y déjalo listo para Social Optimizado 60fps",
  ),
  CLEAN_SILENCES_CINEMA_LOOK(
    macroId = "macro_clean_silences_cinema_look",
    title = "Limpiar silencios + Look Cine",
    subtitle = "Elimina pausas · Kodak Portra / 2383 + Grano + Halation · Audio masterizado",
    naturalPrompt =
      "Limpia los silencios muertos, aplica Look Cine Kodak 2383 con grano fino y halation, " +
        "agrega crossfade entre clips y masteriza el audio con fade-in/out",
  ),
  PREPARE_MASTER_4K_60FPS(
    macroId = "macro_prepare_master_4k_60fps",
    title = "Preparar Master 4K 60fps",
    subtitle = "Clean Rec.709 + Nitidez adaptativa · Audio nivelado · YouTube 4K 60fps HEVC + SEO",
    naturalPrompt =
      "Aplica estudio nítido Clean Rec.709 con sharpen, balancea audio y prepara exportación YouTube Master 4K 60fps HEVC con metadatos SEO en inglés",
  ),
}

data class ToolParameterSchema(
  val name: String,
  val type: String,
  val description: String,
  val required: Boolean = false,
  val enumValues: List<String> = emptyList(),
)

data class AgentToolDefinition(
  val tool: AgentToolName,
  val parameters: List<ToolParameterSchema>,
)

data class ToolCallInvocation(
  val callId: String = "call_${UUID.randomUUID().toString().take(8)}",
  val toolName: AgentToolName,
  val arguments: Map<String, Any?> = emptyMap(),
)

data class AgentPlanningRequest(
  val userPrompt: String,
  val projectName: String,
  val totalDurationMs: Long,
  val videoClipCount: Int,
  val audioClipCount: Int,
  val subtitleClipCount: Int,
  val hasExistingSubtitles: Boolean,
  val hardwareTierLabel: String,
  val triggerExportOnFinish: Boolean = true,
  val hasAudioTrack: Boolean = true,
)

data class AgentPlanResponse(
  val planId: String,
  val reasoningSummary: String,
  val toolCalls: List<ToolCallInvocation>,
  val backendUsed: LocalLlmBackendKind,
  val usedFallback: Boolean = false,
  val providerNote: String? = null,
)

/**
 * Bridge connecting the agentic orchestrator to either an embedded on-device semantic planner
 * or a local HTTP LLM server (Ollama / llama.cpp) using strict JSON tool calling schemas.
 */
interface AiModelBridge {
  suspend fun planToolCalls(
    request: AgentPlanningRequest,
    config: LocalLlmEndpointConfig = LocalLlmEndpointConfig(),
  ): Result<AgentPlanResponse>

  companion object {
    val TOOL_DEFINITIONS: List<AgentToolDefinition> =
      listOf(
        AgentToolDefinition(
          tool = AgentToolName.RHYTHM_AND_CUTS,
          parameters =
            listOf(
              ToolParameterSchema("removeSilences", "boolean", "Detect and cut silent pauses"),
              ToolParameterSchema("splitClip", "boolean", "Split active video clip for pacing"),
              ToolParameterSchema("maxClipDurationMs", "integer", "Trim/cap excessive tail duration"),
              ToolParameterSchema("speedMultiplier", "number", "Playback speed 0.25 to 4.0"),
              ToolParameterSchema("reorderHookFirst", "boolean", "Move punchiest segment first"),
            ),
        ),
        AgentToolDefinition(
          tool = AgentToolName.FRAMING_AND_MOTION,
          parameters =
            listOf(
              ToolParameterSchema(
                "motionPresetId",
                "string",
                "CubicBezier motion preset ID",
                enumValues = MotionPresetLibrary.ALL.map { it.id },
              ),
              ToolParameterSchema("addIntroZoom", "boolean", "Add smooth CubicBezier intro zoom"),
              ToolParameterSchema("addPanMotion", "boolean", "Add smooth pan keyframe"),
              ToolParameterSchema("rotationDegrees", "number", "Keyframe rotation delta"),
              ToolParameterSchema("cropLeft", "number", "Normalized crop left 0.0-0.9"),
              ToolParameterSchema("cropTop", "number", "Normalized crop top 0.0-0.9"),
              ToolParameterSchema("cropRight", "number", "Normalized crop right 0.1-1.0"),
              ToolParameterSchema("cropBottom", "number", "Normalized crop bottom 0.1-1.0"),
              ToolParameterSchema("targetWidth", "integer", "Target canvas width px"),
              ToolParameterSchema("targetHeight", "integer", "Target canvas height px"),
              ToolParameterSchema("reframeAspectLabel", "string", "Target aspect label e.g. 9:16 or 1100x1200"),
              ToolParameterSchema(
                "transitionType",
                "string",
                "Optional transition style between cuts",
                enumValues = listOf("CROSS_DISSOLVE", "SLIDE_LEFT", "SLIDE_RIGHT", "ZOOM_IN", "FADE_WHITE", "FADE_BLACK"),
              ),
              ToolParameterSchema("transitionDurationMs", "integer", "Transition duration in ms (150..1500)"),
              ToolParameterSchema("splitIfSingleClip", "boolean", "Split single clip to enable transition"),
            ),
        ),
        AgentToolDefinition(
          tool = AgentToolName.VISUAL_FX_AND_COLOR,
          parameters =
            listOf(
              ToolParameterSchema(
                "cinemaLookId",
                "string",
                "Offline CinemaLookLibrary preset ID",
                enumValues = CinemaLookLibrary.ALL.map { it.id },
              ),
              ToolParameterSchema("lutPresetId", "string", "Built-in LUT ID or custom .cube LUT name/ID"),
              ToolParameterSchema("lutStrength", "number", "0.0-1.0 LUT intensity"),
              ToolParameterSchema("enableVignette", "number", "0.0-1.0"),
              ToolParameterSchema("enableFilmGrain", "number", "0.0-1.0"),
              ToolParameterSchema("enableHighlightGlow", "number", "0.0-1.0"),
              ToolParameterSchema("enableSharpen", "number", "0.0-1.0"),
              ToolParameterSchema("enableChromatic", "number", "0.0-1.0"),
              ToolParameterSchema("enableRadialBlur", "number", "0.0-1.0"),
              ToolParameterSchema("enableGlitch", "number", "0.0-1.0"),
              ToolParameterSchema(
                "overlayPresetId",
                "string",
                "Offline GraphicOverlayLibrary vector overlay ID",
                enumValues = GraphicOverlayLibrary.ALL.map { it.id },
              ),
            ),
        ),
        AgentToolDefinition(
          tool = AgentToolName.SUBTITLES_AND_AUDIO,
          parameters =
            listOf(
              ToolParameterSchema("translateSubtitles", "boolean", "Translate & style ES->EN Shorts subtitles"),
              ToolParameterSchema("splitForShorts", "boolean", "Split subtitles into rhythmic blocks"),
              ToolParameterSchema("boldViralStyle", "boolean", "Apply vibrant animated Pop subtitle style"),
              ToolParameterSchema("mixAudio", "boolean", "Level tracks, apply fades and auto-ducking"),
              ToolParameterSchema("voiceVolume", "number", "Voice track gain 0.0-2.0"),
              ToolParameterSchema("musicVolume", "number", "Music track gain 0.0-1.5"),
              ToolParameterSchema("fadeInMs", "integer", "Audio fade-in ms"),
              ToolParameterSchema("fadeOutMs", "integer", "Audio fade-out ms"),
              ToolParameterSchema("enableAutoDucking", "boolean", "Duck music under voice"),
              ToolParameterSchema(
                "exportPreset",
                "string",
                "Optional export preset",
                enumValues = listOf("SOCIAL_OPTIMIZED_60FPS", "YOUTUBE_MASTER_1080P_HEVC", "YOUTUBE_MASTER_4K_HEVC"),
              ),
              ToolParameterSchema("fps", "integer", "24, 30, or 60"),
              ToolParameterSchema("generateSeoJson", "boolean", "Generate English SEO JSON metadata"),
              ToolParameterSchema("triggerExport", "boolean", "Enqueue render job immediately"),
              ToolParameterSchema("targetPlatform", "string", "Shorts / Reels / TikTok / YouTube"),
            ),
        ),
      )

    fun toolSchemasJson(): String {
      val toolsArr = JSONArray()
      for (def in TOOL_DEFINITIONS) {
        val propsObj = JSONObject()
        val reqArr = JSONArray()
        for (param in def.parameters) {
          val paramObj =
            JSONObject().apply {
              put("type", param.type)
              put("description", param.description)
              if (param.enumValues.isNotEmpty()) {
                put("enum", JSONArray(param.enumValues))
              }
            }
          propsObj.put(param.name, paramObj)
          if (param.required) reqArr.put(param.name)
        }
        val fnObj =
          JSONObject().apply {
            put("name", def.tool.toolId)
            put("description", def.tool.description)
            put(
              "parameters",
              JSONObject().apply {
                put("type", "object")
                put("properties", propsObj)
                put("required", reqArr)
              },
            )
          }
        toolsArr.put(
          JSONObject().apply {
            put("type", "function")
            put("function", fnObj)
          },
        )
      }
      return toolsArr.toString(2)
    }

    /**
     * Parses strict JSON tool calling payloads emitted by Ollama (`/api/chat`), llama.cpp
     * (`/v1/chat/completions`), or direct `{"reasoning":..., "tool_calls":[...]}` JSON blocks.
     */
    fun parseStrictToolCallsJson(
      rawJson: String,
      backendUsed: LocalLlmBackendKind,
    ): Result<AgentPlanResponse> =
      runCatching {
        val cleaned = extractJsonObjectOrArray(rawJson)
        val calls = mutableListOf<ToolCallInvocation>()
        var reasoning = "Plan JSON estructurado recibido"

        if (cleaned.startsWith("[")) {
          val arr = JSONArray(cleaned)
          for (i in 0 until arr.length()) {
            parseSingleCallObject(arr.getJSONObject(i))?.let { calls += it }
          }
        } else {
          val root = JSONObject(cleaned)
          reasoning =
            root.optString("reasoning")
              .ifBlank { root.optString("summary") }
              .ifBlank { reasoning }

          if (root.has("tool_calls")) {
            val arr = root.getJSONArray("tool_calls")
            for (i in 0 until arr.length()) {
              parseSingleCallObject(arr.getJSONObject(i))?.let { calls += it }
            }
          } else if (root.has("message")) {
            val msg = root.getJSONObject("message")
            val msgCalls = msg.optJSONArray("tool_calls")
            if (msgCalls != null) {
              for (i in 0 until msgCalls.length()) {
                parseSingleCallObject(msgCalls.getJSONObject(i))?.let { calls += it }
              }
            } else if (msg.optString("content").isNotBlank()) {
              return parseStrictToolCallsJson(msg.getString("content"), backendUsed)
            }
          } else if (root.has("choices")) {
            val choices = root.getJSONArray("choices")
            if (choices.length() > 0) {
              val msg = choices.getJSONObject(0).getJSONObject("message")
              val msgCalls = msg.optJSONArray("tool_calls")
              if (msgCalls != null) {
                for (i in 0 until msgCalls.length()) {
                  parseSingleCallObject(msgCalls.getJSONObject(i))?.let { calls += it }
                }
              } else if (msg.optString("content").isNotBlank()) {
                return parseStrictToolCallsJson(msg.getString("content"), backendUsed)
              }
            }
          } else if (root.has("name") || root.has("tool")) {
            parseSingleCallObject(root)?.let { calls += it }
          }
        }

        require(calls.isNotEmpty()) {
          "La respuesta JSON del modelo no contiene tool_calls válidos"
        }

        AgentPlanResponse(
          planId = "plan_${UUID.randomUUID().toString().take(8)}",
          reasoningSummary = reasoning,
          toolCalls = calls,
          backendUsed = backendUsed,
        )
      }

    private fun parseSingleCallObject(obj: JSONObject): ToolCallInvocation? {
      val fnObj = obj.optJSONObject("function") ?: obj
      val rawName =
        fnObj.optString("name")
          .ifBlank { obj.optString("tool") }
          .ifBlank { obj.optString("tool_name") }
      val toolName = AgentToolName.fromToolId(rawName)
        ?: error("Herramienta no registrada en EditorToolRegistry: $rawName")

      val rawArgs = fnObj.opt("arguments") ?: obj.opt("args")
      val argsObj =
        when (rawArgs) {
          is JSONObject -> rawArgs
          is String -> if (rawArgs.isBlank()) JSONObject() else JSONObject(rawArgs)
          else -> JSONObject()
        }
      return ToolCallInvocation(
        callId = obj.optString("id").ifBlank { "call_${UUID.randomUUID().toString().take(8)}" },
        toolName = toolName,
        arguments = jsonObjectToMap(argsObj),
      )
    }

    private fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
      val map = linkedMapOf<String, Any?>()
      val keys = obj.keys()
      while (keys.hasNext()) {
        val k = keys.next()
        val v: Any? = obj.opt(k)
        map[k] =
          when {
            v == null || v == JSONObject.NULL -> null
            v is JSONObject -> jsonObjectToMap(v)
            v is JSONArray -> (0 until v.length()).map { idx -> v.opt(idx) }
            else -> v
          }
      }
      return map
    }

    private fun extractJsonObjectOrArray(raw: String): String {
      val trimmed = raw.trim()
      val fencedMatch = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE).find(trimmed)
      val candidate = fencedMatch?.groupValues?.getOrNull(1)?.trim() ?: trimmed
      val objStart = candidate.indexOf('{')
      val arrStart = candidate.indexOf('[')
      return when {
        arrStart in 0 until (if (objStart >= 0) objStart else Int.MAX_VALUE) -> {
          val end = candidate.lastIndexOf(']')
          if (end >= arrStart) candidate.substring(arrStart, end + 1) else candidate
        }
        objStart >= 0 -> {
          val end = candidate.lastIndexOf('}')
          if (end >= objStart) candidate.substring(objStart, end + 1) else candidate
        }
        else -> candidate
      }
    }
  }
}

/**
 * Deterministic on-device semantic planner running strictly off-main on [workDispatcher],
 * translating natural language directives into the 4 bounded [AgentToolName] pipelines.
 */
class EmbeddedLocalAgentBridge(
  private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AiModelBridge {
  override suspend fun planToolCalls(
    request: AgentPlanningRequest,
    config: LocalLlmEndpointConfig,
  ): Result<AgentPlanResponse> =
    withContext(workDispatcher) {
      runCatching {
        val prompt = request.userPrompt.trim()
        val lower = prompt.lowercase(Locale.ROOT)
        val calls = mutableListOf<ToolCallInvocation>()

        // 1. Rhythm & Cuts
        val wantsSilenceRemoval =
          lower.containsAny("pausa", "silenc", "limpia", "corta", "cut", "pause", "dead air", "short")
        val explicitSpeedMatch = Regex("""(\d+(?:\.\d+)?)\s*x""").find(lower)?.groupValues?.getOrNull(1)?.toFloatOrNull()
        val wantsSpeedUp = explicitSpeedMatch != null || lower.containsAny("dinámic", "dinamic", "rápid", "rapid", "fast")
        val wantsTrimForShort = lower.containsAny("short", "reel", "tiktok", "vertical")
        val wantsSplit = lower.containsAny("divide", "split", "partir", "corte")
        if (wantsSilenceRemoval || wantsSpeedUp || wantsSplit || lower.containsAny("reordena", "reorder", "trim", "recorta", "ritmo")) {
          val args = linkedMapOf<String, Any?>(
            "removeSilences" to wantsSilenceRemoval,
            "splitClip" to wantsSplit,
            "reorderHookFirst" to lower.containsAny("reordena", "reorder", "hook", "gancho"),
            "emitBeatMarkers" to true,
          )
          if (explicitSpeedMatch != null) {
            args["speedMultiplier"] = explicitSpeedMatch.coerceIn(0.25f, 4.0f)
          } else if (lower.containsAny("cámara lenta", "slow motion", "lento")) {
            args["speedMultiplier"] = 0.65f
          }
          if (wantsTrimForShort && request.totalDurationMs > 58_000L) {
            args["maxClipDurationMs"] = 58_000L
          }
          calls += ToolCallInvocation(toolName = AgentToolName.RHYTHM_AND_CUTS, arguments = args)
        }

        // 2. Framing & Motion (CubicBezier presets, dynamic zoom, vertical/custom reframe, transitions)
        val wantsZoom = lower.containsAny("zoom", "acerca", "enfoque", "dinámic", "dinamic", "movimiento", "ken burns", "pulso", "pulse")
        val wantsPan = lower.containsAny("pan", "paneo", "desplaza")
        val wantsRotate = lower.containsAny("rota", "giro", "tilt")
        val explicitResMatch = Regex("""(\d{3,4})\s*[x×]\s*(\d{3,4})""").findAll(lower).lastOrNull()
        val targetResW = explicitResMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
        val targetResH = explicitResMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
        val wantsReframe =
          lower.containsAny("reencuadr", "reframe", "encuadr", "crop", "vertical", "9:16") ||
            (targetResW != null && targetResH != null)
        val wantsTransition =
          lower.containsAny("transic", "crossfade", "slide", "desliza", "flash", "dip") ||
            (wantsTrimForShort && request.videoClipCount >= 1)

        if (wantsZoom || wantsPan || wantsRotate || wantsReframe || wantsTransition || lower.containsAny("keyframe", "curva", "bezier")) {
          val motionPresetId =
            when {
              lower.containsAny("ken burns") -> "motion_ken_burns_soft"
              lower.containsAny("pulso", "pulse", "impact") -> "motion_impact_pulse"
              lower.containsAny("zoom out", "revela", "aleja") -> "motion_zoom_out_reveal"
              wantsRotate -> "motion_subtle_cine_tilt"
              wantsPan -> "motion_pan_left_to_right"
              wantsZoom -> "motion_zoom_in_dramatic"
              else -> null
            }
          val args = linkedMapOf<String, Any?>(
            "addIntroZoom" to wantsZoom,
            "addPanMotion" to wantsPan,
            "rotationDegrees" to if (wantsRotate) 2.5f else 0.0f,
          )
          if (motionPresetId != null) {
            args["motionPresetId"] = motionPresetId
          }
          if (targetResW != null && targetResH != null) {
            args["targetWidth"] = targetResW
            args["targetHeight"] = targetResH
            args["reframeAspectLabel"] = "${targetResW}x${targetResH}"
          } else if (wantsReframe || wantsTrimForShort) {
            args["targetWidth"] = 1080
            args["targetHeight"] = 1920
            args["reframeAspectLabel"] = "9:16"
          }
          if (wantsTransition) {
            val transitionType =
              when {
                lower.containsAny("slide", "desliza") -> "SLIDE_LEFT"
                lower.containsAny("flash", "destello", "blanco") -> "FADE_WHITE"
                lower.containsAny("dip", "negro", "black") -> "FADE_BLACK"
                lower.containsAny("zoom") -> "ZOOM_IN"
                else -> "CROSS_DISSOLVE"
              }
            args["transitionType"] = transitionType
            args["transitionDurationMs"] = 450L
            args["splitIfSingleClip"] = (request.videoClipCount == 1)
          }
          calls += ToolCallInvocation(toolName = AgentToolName.FRAMING_AND_MOTION, arguments = args)
        }

        // 3. Visual FX & Color (.cube LUTs, CinemaLookLibrary, OpenGL ES shaders, GraphicOverlayLibrary vector overlays)
        val wantsCinemaLook = lower.containsAny("cine", "kodak", "film", "película", "pelicula", "look", "portra", "vintage", "16mm")
        val wantsVibrant = lower.containsAny("vibran", "velvia", "color", "llamativ", "short", "viral", "teal", "golden", "dorado")
        val wantsStudio = lower.containsAny("estudio", "nítid", "nitid", "sharpen", "master", "4k", "rec709", "rec.709")
        val wantsGlitch = lower.containsAny("glitch", "cyber", "rgb")
        val wantsNoir = lower.containsAny("noir", "blanco y negro", "b&w")
        val wantsGrain = lower.containsAny("grano", "grain", "film", "16mm")
        val wantsGlow = lower.containsAny("glow", "halation", "brillo")
        val wantsVignette = lower.containsAny("viñeta", "vineta", "vignette", "cine", "nocturn", "documental")
        val wantsChromatic = lower.containsAny("cromátic", "cromatic", "chromatic", "óptica", "optica")
        val wantsRadialBlur = lower.containsAny("blur", "desenfoque radial")
        val wantsCubeLut = lower.containsAny(".cube", "lut")
        val overlayPresetId =
          when {
            lower.containsAny("letterbox", "2.39", "anamórf", "anamorf") -> GraphicOverlayLibrary.ID_CINEMA_LETTERBOX_239
            lower.containsAny("visor", "hud", "rec", "viewfinder") -> GraphicOverlayLibrary.ID_CAMERA_VIEWFINDER_HUD
            lower.containsAny("flecha", "arrow") -> GraphicOverlayLibrary.ID_ANIMATED_ARROW_EMPHASIS
            lower.containsAny("círculo", "circulo", "ring", "anillo") -> GraphicOverlayLibrary.ID_ANIMATED_CIRCLE_EMPHASIS
            lower.containsAny("subscribe", "suscr") -> GraphicOverlayLibrary.ID_BADGE_SUBSCRIBE_EN
            lower.containsAny("follow", "seguir") -> GraphicOverlayLibrary.ID_BADGE_FOLLOW_EN
            lower.containsAny("regla", "ticks", "monitor") -> GraphicOverlayLibrary.ID_DIVIDER_TECH_TICKS
            lower.containsAny("separador", "divider", "overlay", "vector", "gráfic", "grafic", "badge") ->
              GraphicOverlayLibrary.ID_DIVIDER_CINEMA_LINE
            else -> null
          }

        if (wantsCinemaLook || wantsVibrant || wantsStudio || wantsGlitch || wantsNoir ||
          wantsGrain || wantsGlow || wantsVignette || wantsChromatic || wantsRadialBlur ||
          wantsCubeLut || overlayPresetId != null || lower.containsAny("shader", "efecto", "opengl")
        ) {
          val cinemaLookId =
            when {
              wantsGlitch -> "look_cyberpunk_neon"
              wantsNoir -> "look_noir_high_contrast"
              lower.containsAny("portra") -> "look_kodak_portra_warm"
              lower.containsAny("16mm", "vintage") -> "look_vintage_16mm"
              lower.containsAny("velvia", "vibran") -> "look_fuji_velvia_vivid"
              lower.containsAny("golden", "dorado") -> "look_golden_hour"
              lower.containsAny("nordic", "frío", "frio", "arctic") -> "look_cold_nordic"
              lower.containsAny("documental", "moody") -> "look_moody_documentary"
              wantsCinemaLook -> "look_teal_orange_cine"
              wantsStudio -> "look_clean_rec709"
              else -> "look_teal_orange_cine"
            }
          val explicitLutToken =
            Regex("""([a-zA-Z0-9_\-]+\.cube)""", RegexOption.IGNORE_CASE)
              .find(prompt)?.groupValues?.getOrNull(1)
          val args = linkedMapOf<String, Any?>(
            "cinemaLookId" to cinemaLookId,
            "lutStrength" to 0.85f,
            "enableVignette" to if (wantsVignette || wantsCinemaLook) 0.28f else 0.14f,
            "enableFilmGrain" to if (wantsGrain || wantsCinemaLook) 0.22f else 0f,
            "enableHighlightGlow" to if (wantsGlow || wantsCinemaLook) 0.30f else 0f,
            "enableSharpen" to if (wantsStudio || wantsZoom) 0.35f else 0.18f,
            "enableChromatic" to if (wantsChromatic || wantsGlitch) 0.26f else 0f,
            "enableRadialBlur" to if (wantsRadialBlur) 0.24f else 0f,
            "enableGlitch" to if (wantsGlitch) 0.38f else 0f,
          )
          if (explicitLutToken != null) {
            args["lutPresetId"] = explicitLutToken
          } else if (wantsCinemaLook && lower.containsAny("2383", "kodak")) {
            args["lutPresetId"] = "kodak_2383"
          }
          if (overlayPresetId != null) {
            args["overlayPresetId"] = overlayPresetId
          }
          calls += ToolCallInvocation(toolName = AgentToolName.VISUAL_FX_AND_COLOR, arguments = args)
        }

        // 4. Subtitles, Audio Mixing & Export/SEO Prep
        val wantsSubtitles =
          lower.containsAny("subtít", "subtit", "traduc", "inglés", "ingles", "english", "caption", "viral")
        val wantsAudioMix =
          lower.containsAny("audio", "voz", "duck", "música", "musica", "volumen", "fade", "master", "short", "youtube", "nivela", "mezcla")
        val wantsYouTubeMaster4K =
          lower.containsAny("youtube master", "master 4k", "4k", "2160", "hevc", "h.265")
        val wantsYouTubeMaster1080 =
          lower.containsAny("youtube master 1080", "master 1080")
        val wantsExport =
          wantsYouTubeMaster4K ||
            wantsYouTubeMaster1080 ||
            lower.containsAny("export", "listo para", "short", "reel", "tiktok", "render", "seo", "youtube", "publica")

        if (wantsSubtitles || wantsAudioMix || wantsExport) {
          val boldStyle = lower.containsAny("llamativ", "pop", "viral", "short", "reel", "bold", "animad")
          val args = linkedMapOf<String, Any?>(
            "translateSubtitles" to wantsSubtitles,
            "splitForShorts" to (wantsTrimForShort || boldStyle || lower.containsAny("rítm", "ritm", "corto")),
            "boldViralStyle" to boldStyle,
            "mixAudio" to wantsAudioMix,
            "voiceVolume" to 1.08f,
            "musicVolume" to 0.58f,
            "fadeInMs" to 250L,
            "fadeOutMs" to 500L,
            "enableAutoDucking" to true,
          )
          if (wantsExport) {
            val presetName =
              when {
                wantsYouTubeMaster4K -> "YOUTUBE_MASTER_4K_HEVC"
                wantsYouTubeMaster1080 -> "YOUTUBE_MASTER_1080P_HEVC"
                else -> "SOCIAL_OPTIMIZED_60FPS"
              }
            val platform =
              when {
                lower.contains("tiktok") -> "TikTok"
                lower.contains("reel") -> "Instagram Reels"
                wantsYouTubeMaster4K || wantsYouTubeMaster1080 || lower.contains("youtube") ->
                  if (lower.contains("short")) "YouTube Shorts" else "YouTube"
                else -> "YouTube Shorts / Reels / TikTok"
              }
            args["exportPreset"] = presetName
            args["fps"] = 60
            args["generateSeoJson"] = true
            args["triggerExport"] = request.triggerExportOnFinish
            args["targetPlatform"] = platform
          }
          calls += ToolCallInvocation(toolName = AgentToolName.SUBTITLES_AND_AUDIO, arguments = args)
        }

        // If prompt was generic and produced zero calls, apply balanced studio FX + audio check
        if (calls.isEmpty()) {
          calls +=
            ToolCallInvocation(
              toolName = AgentToolName.VISUAL_FX_AND_COLOR,
              arguments =
                mapOf(
                  "cinemaLookId" to "look_clean_rec709",
                  "enableSharpen" to 0.25f,
                ),
            )
          calls +=
            ToolCallInvocation(
              toolName = AgentToolName.FRAMING_AND_MOTION,
              arguments =
                mapOf(
                  "motionPresetId" to "motion_zoom_in_dramatic",
                  "addIntroZoom" to true,
                ),
            )
          if (request.hasAudioTrack) {
            calls +=
              ToolCallInvocation(
                toolName = AgentToolName.SUBTITLES_AND_AUDIO,
                arguments =
                  mapOf(
                    "translateSubtitles" to false,
                    "mixAudio" to true,
                    "voiceVolume" to 1.05f,
                    "musicVolume" to 0.62f,
                    "fadeInMs" to 200L,
                    "fadeOutMs" to 400L,
                    "enableAutoDucking" to true,
                  ),
              )
          }
        }

        AgentPlanResponse(
          planId = "plan_${UUID.randomUUID().toString().take(8)}",
          reasoningSummary =
            "Plan agéntico de ${calls.size} pasos adaptado al perfil ${request.hardwareTierLabel} para \"$prompt\".",
          toolCalls = calls,
          backendUsed = LocalLlmBackendKind.EMBEDDED_HEURISTIC,
        )
      }
    }

  private fun String.containsAny(vararg needles: String): Boolean =
    needles.any { this.contains(it) }
}

/**
 * Connects to a local HTTP LLM server (Ollama `/api/chat` or llama.cpp `/v1/chat/completions`)
 * with strict JSON Tool Calling schemas, optionally falling back to [EmbeddedLocalAgentBridge]
 * if the endpoint is offline.
 */
class LocalHttpLlmBridge(
  private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
  private val embeddedFallback: EmbeddedLocalAgentBridge = EmbeddedLocalAgentBridge(workDispatcher),
) : AiModelBridge {

  override suspend fun planToolCalls(
    request: AgentPlanningRequest,
    config: LocalLlmEndpointConfig,
  ): Result<AgentPlanResponse> {
    if (config.backendKind == LocalLlmBackendKind.EMBEDDED_HEURISTIC) {
      return embeddedFallback.planToolCalls(request, config)
    }

    val httpResult =
      withContext(Dispatchers.IO) {
        runCatching {
          val base = config.baseUrl.trim().trimEnd('/')
          val endpoint =
            when (config.backendKind) {
              LocalLlmBackendKind.OLLAMA_HTTP -> "$base/api/chat"
              LocalLlmBackendKind.LLAMA_CPP_HTTP -> "$base/v1/chat/completions"
              LocalLlmBackendKind.EMBEDDED_HEURISTIC -> base
            }
          val payloadJson = buildRequestPayload(request, config)
          val rawResponse = postJson(endpoint, payloadJson, config.timeoutMs)
          AiModelBridge.parseStrictToolCallsJson(rawResponse, config.backendKind).getOrThrow()
        }
      }

    return httpResult.recoverCatching { err ->
      if (!config.fallbackToEmbeddedOnError) {
        throw err
      }
      val fallbackPlan = embeddedFallback.planToolCalls(request, config).getOrThrow()
      fallbackPlan.copy(
        usedFallback = true,
        providerNote =
          "Servidor ${config.backendKind.label} no accesible; planificado al instante con agente on-device.",
      )
    }
  }

  private fun buildRequestPayload(
    request: AgentPlanningRequest,
    config: LocalLlmEndpointConfig,
  ): String {
    val systemPrompt =
      "You are FrameLine Studio Agent. Respond ONLY with strict JSON tool_calls using the provided functions. " +
        "Context: project='${request.projectName}', durationMs=${request.totalDurationMs}, " +
        "videoClips=${request.videoClipCount}, audioClips=${request.audioClipCount}, " +
        "hasAudioTrack=${request.hasAudioTrack}, " +
        "subtitles=${request.subtitleClipCount}, hardwareTier='${request.hardwareTierLabel}'."
    val messages =
      JSONArray()
        .put(JSONObject().put("role", "system").put("content", systemPrompt))
        .put(JSONObject().put("role", "user").put("content", request.userPrompt))
    val tools = JSONArray(AiModelBridge.toolSchemasJson())

    val root =
      JSONObject().apply {
        put("model", config.modelName)
        put("messages", messages)
        put("tools", tools)
        if (config.backendKind == LocalLlmBackendKind.OLLAMA_HTTP) {
          put("stream", false)
          put("format", "json")
        } else {
          put("temperature", 0.1)
          put("tool_choice", "auto")
        }
      }
    return root.toString()
  }

  private fun postJson(endpointUrl: String, body: String, timeoutMs: Int): String {
    val conn = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
      requestMethod = "POST"
      connectTimeout = timeoutMs.coerceIn(400, 2_000)
      readTimeout = timeoutMs.coerceIn(500, 30_000)
      doOutput = true
      setRequestProperty("Content-Type", "application/json; charset=utf-8")
      setRequestProperty("Accept", "application/json")
    }
    return try {
      OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
        writer.write(body)
        writer.flush()
      }
      val status = conn.responseCode
      val stream = if (status in 200..299) conn.inputStream else conn.errorStream
      val text = stream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText).orEmpty()
      if (status !in 200..299) {
        error("HTTP $status: ${text.take(180)}")
      }
      text
    } finally {
      conn.disconnect()
    }
  }
}
