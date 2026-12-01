package com.example.core.model

/**
 * Curated typographic presets for captions, titles, hooks, and lower-thirds.
 * Fully mapped onto [SubtitleStylePreset] & [SubtitleClipConfig] for live preview and export parity.
 */
data class CaptionTemplatePreset(
  val id: String,
  val name: String,
  val badge: String,
  val category: String,
  val description: String,
  val samplePreviewText: String,
  val stylePreset: SubtitleStylePreset,
)

object CaptionAndTitleLibrary {
  val ALL: List<CaptionTemplatePreset> =
    listOf(
      CaptionTemplatePreset(
        id = "cap_viral_pop",
        name = "Viral Pop Amarillo/Blanco",
        badge = "VIRAL",
        category = "Social",
        description = "Alto impacto amarillo sobre trazo grueso con animación Pop.",
        samplePreviewText = "WAIT FOR THIS CUT",
        stylePreset =
          SubtitleStylePreset(
            styleId = "cap_viral_pop",
            name = "Viral Pop Amarillo/Blanco",
            fontFamily = "sans-serif-medium",
            fontSizeSp = 28f,
            textColorHex = "#FFE600",
            backgroundColorHex = "#B3090B0F",
            alignment = SubtitleAlignment.BOTTOM_CENTER,
            outlineColorHex = "#FF000000",
            outlineWidthDp = 3.5f,
            animation = SubtitleAnimation.POP,
            isBuiltIn = true,
          ),
      ),
      CaptionTemplatePreset(
        id = "cap_cine_minimal",
        name = "Cine Minimalista",
        badge = "CINE",
        category = "Película",
        description = "Tipografía fina sin caja para narración limpia en pantalla ancha.",
        samplePreviewText = "In the silence before dawn",
        stylePreset =
          SubtitleStylePreset(
            styleId = "cap_cine_minimal",
            name = "Cine Minimalista",
            fontFamily = "sans-serif-light",
            fontSizeSp = 19f,
            textColorHex = "#F3F7FD",
            backgroundColorHex = "#00000000",
            alignment = SubtitleAlignment.BOTTOM_CENTER,
            outlineColorHex = "#CC000000",
            outlineWidthDp = 1.6f,
            animation = SubtitleAnimation.FADE,
            isBuiltIn = true,
          ),
      ),
      CaptionTemplatePreset(
        id = "cap_neon_cyan",
        name = "Neón Cian",
        badge = "NEON",
        category = "Tech",
        description = "Acento Cian Eléctrico centrado con brillo de estudio.",
        samplePreviewText = "SYSTEM ONLINE 60FPS",
        stylePreset =
          SubtitleStylePreset(
            styleId = "cap_neon_cyan",
            name = "Neón Cian",
            fontFamily = "sans-serif-medium",
            fontSizeSp = 24f,
            textColorHex = "#00E5FF",
            backgroundColorHex = "#CC09131D",
            alignment = SubtitleAlignment.MIDDLE_CENTER,
            outlineColorHex = "#FF003B4D",
            outlineWidthDp = 2.6f,
            animation = SubtitleAnimation.POP,
            isBuiltIn = true,
          ),
      ),
      CaptionTemplatePreset(
        id = "cap_editorial_box",
        name = "Caja Editorial",
        badge = "EDIT",
        category = "Editorial",
        description = "Bloque claro de revista con lectura sólida y entrada deslizante.",
        samplePreviewText = "STUDIO JOURNAL · VOL. IV",
        stylePreset =
          SubtitleStylePreset(
            styleId = "cap_editorial_box",
            name = "Caja Editorial",
            fontFamily = "sans-serif",
            fontSizeSp = 21f,
            textColorHex = "#090B0F",
            backgroundColorHex = "#F2F3F7FD",
            alignment = SubtitleAlignment.BOTTOM_CENTER,
            outlineColorHex = "#00000000",
            outlineWidthDp = 0.0f,
            animation = SubtitleAnimation.SLIDE_UP,
            isBuiltIn = true,
          ),
      ),
      CaptionTemplatePreset(
        id = "cap_doc_subtitle",
        name = "Subtítulo Documental",
        badge = "DOCU",
        category = "Documental",
        description = "Serif sobria sobre vidrio ahumado para entrevistas y crónicas.",
        samplePreviewText = "Shot on location, November",
        stylePreset =
          SubtitleStylePreset(
            styleId = "cap_doc_subtitle",
            name = "Subtítulo Documental",
            fontFamily = "serif",
            fontSizeSp = 20f,
            textColorHex = "#E6ECF5",
            backgroundColorHex = "#A6090B0F",
            alignment = SubtitleAlignment.BOTTOM_CENTER,
            outlineColorHex = "#D9000000",
            outlineWidthDp = 1.8f,
            animation = SubtitleAnimation.FADE,
            isBuiltIn = true,
          ),
      ),
      CaptionTemplatePreset(
        id = "cap_impact_hook_red",
        name = "Impacto Hook Rojo",
        badge = "HOOK",
        category = "Retención",
        description = "Cabecera superior roja de alto contraste para los primeros 3s.",
        samplePreviewText = "DO NOT SKIP THIS",
        stylePreset =
          SubtitleStylePreset(
            styleId = "cap_impact_hook_red",
            name = "Impacto Hook Rojo",
            fontFamily = "sans-serif-condensed",
            fontSizeSp = 27f,
            textColorHex = "#FFFFFF",
            backgroundColorHex = "#E6DC2626",
            alignment = SubtitleAlignment.TOP_CENTER,
            outlineColorHex = "#FF000000",
            outlineWidthDp = 2.4f,
            animation = SubtitleAnimation.POP,
            isBuiltIn = true,
          ),
      ),
      CaptionTemplatePreset(
        id = "cap_dynamic_karaoke",
        name = "Karaoke Dinámico",
        badge = "KARA",
        category = "Música / Reels",
        description = "Texto ámbar energético con contorno profundo y ritmo Pop.",
        samplePreviewText = "Feel the pulse rise",
        stylePreset =
          SubtitleStylePreset(
            styleId = "cap_dynamic_karaoke",
            name = "Karaoke Dinámico",
            fontFamily = "sans-serif-medium",
            fontSizeSp = 25f,
            textColorHex = "#FFB300",
            backgroundColorHex = "#BF12161F",
            alignment = SubtitleAlignment.BOTTOM_CENTER,
            outlineColorHex = "#FF090B0F",
            outlineWidthDp = 3.2f,
            animation = SubtitleAnimation.POP,
            isBuiltIn = true,
          ),
      ),
      CaptionTemplatePreset(
        id = "cap_lower_third_pro",
        name = "Lower-Third Profesional",
        badge = "L3RD",
        category = "Broadcast",
        description = "Tercio inferior alineado a la izquierda con borde cian de estudio.",
        samplePreviewText = "ALEX RIVERA · DIRECTOR",
        stylePreset =
          SubtitleStylePreset(
            styleId = "cap_lower_third_pro",
            name = "Lower-Third Profesional",
            fontFamily = "sans-serif-condensed",
            fontSizeSp = 20f,
            textColorHex = "#F3F7FD",
            backgroundColorHex = "#D912161F",
            alignment = SubtitleAlignment.BOTTOM_CENTER,
            outlineColorHex = "#FF00E5FF",
            outlineWidthDp = 1.2f,
            verticalOffsetNormalized = -0.04f,
            horizontalOffsetNormalized = -0.14f,
            animation = SubtitleAnimation.SLIDE_UP,
            isBuiltIn = true,
          ),
      ),
    )

  fun findById(id: String?): CaptionTemplatePreset? =
    id?.let { key -> ALL.firstOrNull { it.id == key } }
}
