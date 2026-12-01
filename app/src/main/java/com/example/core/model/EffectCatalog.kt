package com.example.core.model

import com.squareup.moshi.JsonClass

/**
 * Identifiers for the 8 built-in parameterizable OpenGL ES shaders supported across
 * preview and Media3 Transformer export.
 */
enum class ShaderEffectType(
  val id: String,
  val displayName: String,
  val category: String,
  val description: String,
) {
  CINEMATIC_VIGNETTE(
    id = "shader_vignette",
    displayName = "Viñeta cinematográfica",
    category = "Óptica",
    description = "Oscurecimiento radial suave con radio e intensidad ajustables.",
  ),
  FILM_GRAIN(
    id = "shader_film_grain",
    displayName = "Grano orgánico",
    category = "Textura",
    description = "Grano de película analógica animado cuadro por cuadro.",
  ),
  HIGHLIGHT_GLOW(
    id = "shader_highlight_glow",
    displayName = "Glow / Halation",
    category = "Iluminación",
    description = "Halo cálido y luminoso alrededor de altas luces.",
  ),
  CHROMATIC_ABERRATION(
    id = "shader_chromatic_aberration",
    displayName = "Aberración cromática",
    category = "Impacto",
    description = "Separación óptica RGB radial ideal para impactos y ganchos.",
  ),
  ADAPTIVE_SHARPEN(
    id = "shader_adaptive_sharpen",
    displayName = "Nitidez adaptativa",
    category = "Detalle",
    description = "Realce Unsharp Mask preservando tonos medios y piel.",
  ),
  RADIAL_ZOOM_BLUR(
    id = "shader_radial_blur",
    displayName = "Desenfoque radial",
    category = "Movimiento",
    description = "Motion / Zoom blur direccional desde el centro óptico.",
  ),
  TONAL_SCURVE_WB(
    id = "shader_scurve_wb",
    displayName = "Curva S + Balance térmico",
    category = "Color",
    description = "Curva de contraste cinematográfica con ajuste fino de temperatura y tinte.",
  ),
  DIGITAL_GLITCH_RGB(
    id = "shader_glitch_rgb",
    displayName = "Glitch / RGB Split",
    category = "Estilizado",
    description = "Desplazamiento horizontal RGB y líneas digitales parametrizables.",
  ),
}

@JsonClass(generateAdapter = true)
data class ShaderParameterSpec(
  val key: String,
  val displayName: String,
  val minValue: Float,
  val maxValue: Float,
  val defaultValue: Float,
)

@JsonClass(generateAdapter = true)
data class ShaderEffectSpec(
  val effectId: String,
  val type: ShaderEffectType,
  val displayName: String,
  val category: String,
  val description: String,
  val parameters: List<ShaderParameterSpec>,
  val keyframeable: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class LutCatalogEntry(
  val entryId: String,
  val preset: LutPreset,
  val tags: List<String> = emptyList(),
)

/**
 * Declarative, data-driven preset combining a 3D LUT + chainable shader uniforms.
 * Designed so new packs of effects can be registered without touching the GL engine core.
 */
@JsonClass(generateAdapter = true)
data class EffectChainPreset(
  val chainId: String,
  val name: String,
  val category: String,
  val description: String,
  val lutPresetId: String? = null,
  val lutStrength: Float = 0.0f,
  val contrast: Float = 1.0f,
  val saturation: Float = 1.0f,
  val temperature: Float = 0.0f,
  val tint: Float = 0.0f,
  val sCurveContrast: Float = 0.0f,
  val vignette: Float = 0.0f,
  val vignetteRadius: Float = ColorGradeBounds.DEFAULT_VIGNETTE_RADIUS,
  val filmGrain: Float = 0.0f,
  val highlightGlow: Float = 0.0f,
  val chromaticAberration: Float = 0.0f,
  val sharpen: Float = 0.0f,
  val radialBlur: Float = 0.0f,
  val glitchIntensity: Float = 0.0f,
) {
  fun applyToVideoConfig(base: VideoClipConfig): VideoClipConfig =
    ColorGradeBounds.clampVideoColor(
      base.copy(
        lutPresetId = lutPresetId,
        lutStrength = if (lutPresetId == null) 1.0f else lutStrength,
        contrast = contrast,
        saturation = saturation,
        temperature = temperature,
        tint = tint,
        sCurveContrast = sCurveContrast,
        vignette = vignette,
        vignetteRadius = vignetteRadius,
        filmGrain = filmGrain,
        highlightGlow = highlightGlow,
        chromaticAberration = chromaticAberration,
        sharpen = sharpen,
        radialBlur = radialBlur,
        glitchIntensity = glitchIntensity,
      ),
    )

  fun applyToAdjustmentConfig(base: AdjustmentClipConfig): AdjustmentClipConfig =
    ColorGradeBounds.clampAdjustmentColor(
      base.copy(
        lutPresetId = lutPresetId,
        lutStrength = if (lutPresetId == null) 1.0f else lutStrength,
        contrast = contrast,
        saturation = saturation,
        temperature = temperature,
        tint = tint,
        sCurveContrast = sCurveContrast,
        vignette = vignette,
        vignetteRadius = vignetteRadius,
        filmGrain = filmGrain,
        highlightGlow = highlightGlow,
        chromaticAberration = chromaticAberration,
        sharpen = sharpen,
        radialBlur = radialBlur,
        glitchIntensity = glitchIntensity,
      ),
    )
}

/**
 * Central extensible registry of shader specs, LUT catalog entries, and multi-pass effect chains.
 */
object BuiltInEffectCatalog {
  val SHADER_SPECS: List<ShaderEffectSpec> =
    listOf(
      ShaderEffectSpec(
        effectId = ShaderEffectType.CINEMATIC_VIGNETTE.id,
        type = ShaderEffectType.CINEMATIC_VIGNETTE,
        displayName = ShaderEffectType.CINEMATIC_VIGNETTE.displayName,
        category = ShaderEffectType.CINEMATIC_VIGNETTE.category,
        description = ShaderEffectType.CINEMATIC_VIGNETTE.description,
        parameters =
          listOf(
            ShaderParameterSpec("vignette", "Intensidad", 0f, 1f, 0f),
            ShaderParameterSpec("vignetteRadius", "Radio", 0.2f, 0.95f, ColorGradeBounds.DEFAULT_VIGNETTE_RADIUS),
          ),
      ),
      ShaderEffectSpec(
        effectId = ShaderEffectType.FILM_GRAIN.id,
        type = ShaderEffectType.FILM_GRAIN,
        displayName = ShaderEffectType.FILM_GRAIN.displayName,
        category = ShaderEffectType.FILM_GRAIN.category,
        description = ShaderEffectType.FILM_GRAIN.description,
        parameters = listOf(ShaderParameterSpec("filmGrain", "Grano", 0f, 1f, 0f)),
      ),
      ShaderEffectSpec(
        effectId = ShaderEffectType.HIGHLIGHT_GLOW.id,
        type = ShaderEffectType.HIGHLIGHT_GLOW,
        displayName = ShaderEffectType.HIGHLIGHT_GLOW.displayName,
        category = ShaderEffectType.HIGHLIGHT_GLOW.category,
        description = ShaderEffectType.HIGHLIGHT_GLOW.description,
        parameters = listOf(ShaderParameterSpec("highlightGlow", "Halation", 0f, 1f, 0f)),
      ),
      ShaderEffectSpec(
        effectId = ShaderEffectType.CHROMATIC_ABERRATION.id,
        type = ShaderEffectType.CHROMATIC_ABERRATION,
        displayName = ShaderEffectType.CHROMATIC_ABERRATION.displayName,
        category = ShaderEffectType.CHROMATIC_ABERRATION.category,
        description = ShaderEffectType.CHROMATIC_ABERRATION.description,
        parameters = listOf(ShaderParameterSpec("chromaticAberration", "Aberración", 0f, 1f, 0f)),
      ),
      ShaderEffectSpec(
        effectId = ShaderEffectType.ADAPTIVE_SHARPEN.id,
        type = ShaderEffectType.ADAPTIVE_SHARPEN,
        displayName = ShaderEffectType.ADAPTIVE_SHARPEN.displayName,
        category = ShaderEffectType.ADAPTIVE_SHARPEN.category,
        description = ShaderEffectType.ADAPTIVE_SHARPEN.description,
        parameters = listOf(ShaderParameterSpec("sharpen", "Nitidez", 0f, 1f, 0f)),
      ),
      ShaderEffectSpec(
        effectId = ShaderEffectType.RADIAL_ZOOM_BLUR.id,
        type = ShaderEffectType.RADIAL_ZOOM_BLUR,
        displayName = ShaderEffectType.RADIAL_ZOOM_BLUR.displayName,
        category = ShaderEffectType.RADIAL_ZOOM_BLUR.category,
        description = ShaderEffectType.RADIAL_ZOOM_BLUR.description,
        parameters = listOf(ShaderParameterSpec("radialBlur", "Zoom Blur", 0f, 1f, 0f)),
      ),
      ShaderEffectSpec(
        effectId = ShaderEffectType.TONAL_SCURVE_WB.id,
        type = ShaderEffectType.TONAL_SCURVE_WB,
        displayName = ShaderEffectType.TONAL_SCURVE_WB.displayName,
        category = ShaderEffectType.TONAL_SCURVE_WB.category,
        description = ShaderEffectType.TONAL_SCURVE_WB.description,
        parameters =
          listOf(
            ShaderParameterSpec("sCurveContrast", "Curva S", -1f, 1f, 0f),
            ShaderParameterSpec("temperature", "Temperatura", -1f, 1f, 0f),
            ShaderParameterSpec("tint", "Tinte", -1f, 1f, 0f),
          ),
      ),
      ShaderEffectSpec(
        effectId = ShaderEffectType.DIGITAL_GLITCH_RGB.id,
        type = ShaderEffectType.DIGITAL_GLITCH_RGB,
        displayName = ShaderEffectType.DIGITAL_GLITCH_RGB.displayName,
        category = ShaderEffectType.DIGITAL_GLITCH_RGB.category,
        description = ShaderEffectType.DIGITAL_GLITCH_RGB.description,
        parameters = listOf(ShaderParameterSpec("glitchIntensity", "Glitch RGB", 0f, 1f, 0f)),
      ),
    )

  val BUILT_IN_CHAINS: List<EffectChainPreset> =
    listOf(
      EffectChainPreset(
        chainId = "chain_clean_reset",
        name = "Original",
        category = "Neutro",
        description = "Restablece todos los shaders encadenados.",
      ),
      EffectChainPreset(
        chainId = "chain_cine_kodak",
        name = "Cine Kodak",
        category = "Cine",
        description = "LUT 2383 + Curva S + Grano orgánico + Halation + Viñeta suave.",
        lutPresetId = "kodak_2383",
        lutStrength = 0.78f,
        sCurveContrast = 0.32f,
        vignette = 0.28f,
        vignetteRadius = 0.62f,
        filmGrain = 0.24f,
        highlightGlow = 0.30f,
        sharpen = 0.14f,
      ),
      EffectChainPreset(
        chainId = "chain_hook_impact",
        name = "Impacto Gancho",
        category = "Dinámico",
        description = "Zoom blur radial + aberración cromática + nitidez para primeros segundos.",
        contrast = 1.08f,
        sCurveContrast = 0.22f,
        vignette = 0.22f,
        vignetteRadius = 0.56f,
        chromaticAberration = 0.42f,
        sharpen = 0.28f,
        radialBlur = 0.36f,
      ),
      EffectChainPreset(
        chainId = "chain_night_halation",
        name = "Nocturno Glow",
        category = "Atmósfera",
        description = "Teal & Orange + glow cálido en altas luces + grano fino.",
        lutPresetId = "teal_orange",
        lutStrength = 0.82f,
        temperature = -0.06f,
        sCurveContrast = 0.25f,
        vignette = 0.34f,
        vignetteRadius = 0.58f,
        filmGrain = 0.18f,
        highlightGlow = 0.52f,
      ),
      EffectChainPreset(
        chainId = "chain_crisp_studio",
        name = "Estudio Nítido",
        category = "Editorial",
        description = "Rec.709 limpio con Unsharp Mask adaptativo y curva S sutil.",
        lutPresetId = "resolve_rec709",
        lutStrength = 0.65f,
        sCurveContrast = 0.18f,
        sharpen = 0.44f,
        vignette = 0.12f,
        vignetteRadius = 0.74f,
      ),
      EffectChainPreset(
        chainId = "chain_cyber_glitch",
        name = "Cyber Glitch",
        category = "Estilizado",
        description = "RGB Split + aberración cromática + desenfoque de energía.",
        contrast = 1.12f,
        saturation = 1.14f,
        tint = 0.12f,
        chromaticAberration = 0.55f,
        glitchIntensity = 0.38f,
        radialBlur = 0.18f,
      ),
    )

  private val customChainRegistry = java.util.concurrent.ConcurrentHashMap<String, EffectChainPreset>()

  fun registerCustomChain(chain: EffectChainPreset) {
    customChainRegistry[chain.chainId] = chain
  }

  fun allEffectChains(): List<EffectChainPreset> =
    BUILT_IN_CHAINS + customChainRegistry.values.filter { custom ->
      BUILT_IN_CHAINS.none { it.chainId == custom.chainId }
    }

  fun findChainById(chainId: String?): EffectChainPreset? {
    if (chainId.isNullOrBlank()) return null
    return customChainRegistry[chainId] ?: BUILT_IN_CHAINS.find { it.chainId == chainId }
  }

  fun buildLutCatalog(customPresets: List<LutPreset> = BuiltInLutPresets.registeredCustomPresets()): List<LutCatalogEntry> =
    BuiltInLutPresets.allWithCustom(customPresets).map { preset ->
      LutCatalogEntry(
        entryId = "lut_${preset.id}",
        preset = preset,
        tags = listOf(preset.category, preset.shortCode),
      )
    }
}
