# FrameLine Studio — Arquitectura y Contexto del Editor Multipista

Editor de video multipista en Android (**Kotlin + Jetpack Compose + Material 3 + Media3**) con arquitectura **MVVM**, estado inmutable (`TimelineState`) e historial completo **Undo/Redo** (`EditorHistoryManager`).

## Estructura de Módulos Principales

### 1. Modelo y Motor de Línea de Tiempo (`core/model`, `core/timeline`)
- **`TimelineModels.kt`**: Define `TimelineState`, `Track` (`VIDEO`, `AUDIO`, `SUBTITLE`, `ADJUSTMENT`), `TimelineClip`, `VideoClipConfig`, `AudioClipConfig`, `AdjustmentClipConfig`, `SubtitleClipConfig` y `AudioDuckingConfig`.
- **`ColorModels.kt`**: `ColorGradingEngine` unifica el cálculo del pipeline LUT/color (`buildPipeline`, `buildAndroidColorMatrix`, `evaluatePixelThroughPipeline`, `computeColorScopes`) para vista previa en vivo, modo offline/standby y exportación.
- **`TimelineEngine.kt`**: Operaciones puras e inmutables sobre `TimelineState`, incluyendo inserción multipista, recorte acotado (`clampTrimToSourceBounds`), eliminación segura de pistas agregadas (`canRemoveTrack`, `removeTrack` con limpieza o reasignación sin solapamientos y reajuste de `duckingConfig`), snapping magnético y transiciones.
- **`EditorHistoryManager.kt` / `TimelineSnapshotManager.kt` / `AttributeTransferEngine.kt`**: Pila de deshacer/rehacer transaccional, instantáneas/secuencias múltiples y copia selectiva de atributos entre clips compatibles.

### 2. Audio, Vista Previa y Motor de Exportación (`core/media`, `core/export`)
- **`PreviewPlayerController.kt`**: Controla la reproducción de `ExoPlayer` principal y pistas auxiliares (`AudioTrackMixer`) con sincronización de pausa/buffering, recuperación acotada ante errores (`retryLastPreview`), y separación entre firma estructural (`buildStructuralMediaSignature`) y firma de efectos en caliente (`buildLiveEffectConfigSignature`) para evitar recargas innecesarias del grafo al ajustar color, LUT o volumen.
- **`DynamicPreviewEnvelopeAudioProcessor.kt`**: Procesador PCM en tiempo real con interpolación suave (*slew*) de ganancia y `hotUpdateContext(...)` libre de clics o saltos audibles.
- **`TimelineRenderPlan.kt` & `CompositionCompiler.kt`**: Planificación determinista de video, audio mezclado (`AudioTrackMixer`), subtítulos y overlays (`PlannedOverlaySegment` con `effectiveAdjustment` sincronizado), aplicando la matriz de color compartida `ColorGradingEngine.buildAndroidColorMatrix` tanto en PiP de video como en overlays gráficos.
- **`TempCacheStorageManager.kt` / `ProjectRepository.kt`**: Persistencia interna de proyectos y presets bajo `filesDir` (`projects/`, `presets/`, más medios duraderos en `media/`), y caché temporal aislada en `cacheDir` (`proxies/`, `temp_media/`, `thumbnails/`, `waveforms/`, `export_staging/`). Las reglas `backup_rules.xml` y `data_extraction_rules.xml` respaldan los archivos persistentes de `filesDir` excluyendo cualquier directorio temporal/caché.

### 3. Interfaz de Usuario del Editor (`ui/editor`, `ui/ai`, `ui/home`)
- **`EditorScreen.kt`**:
  - **Vertical (Portrait)**: Visor centrado a ancho completo (~55% superior de la pantalla sin recortes ni solapamientos), barra de transporte compacta (`ActivePreviewSummaryCard`) y zona inferior (~45%) dividida entre el deck multipista (+ subpanel activo) y el rail lateral derecho.
  - **Horizontal / Tablet (Landscape)**: Fila superior centrada (~50% de altura) en modo 2 paneles o 3 paneles en pantallas anchas (visor + tarjeta resumen/transporte con chip interactivo de caché/proxies `cache_proxy_status_indicator` + subpanel activo) y fila inferior para pistas multipista (~50%), con el rail lateral derecho accesible.
- **`TimelineTracksPanel.kt` (`MultitrackTimelineDeck`)**:
  - Cabecera de regla temporal (`TimeRulerCanvas` + `PlayheadRulerHandle` + marcadores) fijada en la parte superior mientras las pistas y sus cabeceras se desplazan juntas en un `verticalScroll` independiente del reproductor.
  - Controles únicos de zoom de línea de tiempo (`timeline_zoom_reset_pill` y `timeline_zoom_fit_pill`) en la esquina inferior derecha del deck multipista, evitando duplicados en las barras de transporte.
  - Eliminación directa de pistas agregadas desde `TrackHeaderCell` (`track_delete_button_*`) con opción de eliminar clips o reasignarlos a otra pista compatible.
  - Visualización explícita de efectos activos en clips/pistas (`clip_fx_badge_*` y tinte en capas `ADJUSTMENT`) y mitigación de decodificación de miniaturas/formas de onda (`isDecodeThrottled`) durante reproducción, scrub, pinch o arrastre.
- **`EditorToolbarsPanel.kt` (`StudioHeaderBar` & `RightEditActionRail`)**:
  - Cabecera superior limpia con código de tiempo, calidad de preview, proxies y acceso a atajos de teclado; hoja modal dedicada (`CacheProxyToolsSheet`) accesible desde `cache_proxy_status_indicator`.
  - Rail vertical derecho unificado con las acciones contextuales de edición de clip (inserción rápida de Audio/Overlay/FX/Texto, dividir, recortar, inspector, duplicar, eliminar, volumen rápido/silenciar, Color/LUT, keyframes, herramientas de audio/subtítulos, activar/desactivar, marcadores, ripple y atributos/snapshots), junto con pestañas contextuales en `ClipInspectorPanel`.
- **`EditorPreviewAndKeyframes.kt` & `OverlayRenderers.kt`**:
  - Renderizado visible de LUTs y efectos ópticos (`viñeta`, `aberración cromática`, `glitch`, `bokeh`, `color`) tanto en vista previa activa como en monitor standby (`viewer_active_fx_badge`), comparación A/B, áreas táctiles mínimas seguras en modo compacto e indicador compacto (`viewer_effects_fallback_badge`) cuando `effectsDisabledFallback` está activo, además de gestos directos sobre el lienzo para overlays gráficos, texto/`SUBTITLE` y `VIDEO_PIP` sincronizado.
- **`TimelineInsertSheet.kt`**: Hoja modal de inserción anclada al playhead para audio/voz, overlays/PiP, efectos ópticos (`ADJUSTMENT`) y texto/subtítulos con entrada real y selección de estilo (`BuiltInSubtitleStyles`).

### 4. Asistencia de IA Local Offline (`core/ai`, `ui/ai`)
- **`DeviceResourceGuard.kt` / `LocalAiModels.kt` / `LocalEditModels.kt`**: Supervisión térmica y de RAM (`DeviceProfile`), desactivada por defecto salvo activación explícita del usuario.
- **`LocalEditAssistant.kt`**: Recopila `ProjectEditMetrics` actualizadas usando `TimelineEngine.CANONICAL_CORE_TRACK_IDS` (contabilizando correctamente pistas overlay añadidas `t_ovl_*`, overlays activos, clips `VIDEO_PIP`, subtítulos, rampas de velocidad, audio ducking y resumen de FX activos) y genera sugerencias aplicables/revertibles con historial Undo/Redo.
- **`LocalRhythmAndSilenceAssistant.kt` & `LocalSpeechTranscriptionService.kt`**: Detección DSP offline de silencios/ritmo y dictado local on-device a subtítulos.
