package com.example.ui.ai

import com.example.core.ai.api.AiInstructionStance
import com.example.core.ai.api.AiPilotActionPayload
import com.example.core.ai.api.AiPilotActionType
import com.example.core.ai.api.AiPilotAutonomyLevel
import com.example.core.ai.api.AiPilotDecisionRecord
import com.example.core.ai.api.AiPilotDecisionVerdict
import com.example.core.ai.api.AiPilotFocusMode
import com.example.core.ai.api.AiPilotSessionReport
import com.example.core.ai.api.DeviceMemoryTier
import com.example.core.ai.api.DeviceProfile
import com.example.core.ai.api.EditFixCategory
import com.example.core.ai.api.EditFixPayload
import com.example.core.ai.api.EditFixStatus
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.LocalEditAnalysisReport
import com.example.core.ai.api.LocalEditSuggestion
import com.example.core.ai.api.ProjectEditMetrics
import com.example.core.ai.api.ResourceGuard
import com.example.core.ai.api.ResourceSnapshot
import com.example.core.ai.api.ThermalTier
import com.example.core.ai.local.DeviceResourceGuard
import com.example.core.ai.local.LocalEditAssistant
import com.example.core.model.AiPilotMemoryEntry
import com.example.core.model.TimelineState
import com.example.ui.editor.TimelineSkeletonUiState
import com.example.ui.editor.TimelineSkeletonViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocalAiUiPresenterTest {

  private val testDispatcher = StandardTestDispatcher()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `presenter resolves essential statuses and active mode summary`() {
    val emptyTimeline = TimelineState()
    val disabled = LocalAiUiPresenter.buildState(TimelineSkeletonUiState(timeline = emptyTimeline))
    assertEquals(LocalAiViewStatus.DISABLED, disabled.status)
    assertEquals("Desactivada", disabled.statusLabel)

    val limited =
      LocalAiUiPresenter.buildState(
        TimelineSkeletonUiState(
          timeline = emptyTimeline,
          localAiSettings = LocalAiSettings(enabled = true),
          resourceSnapshot = ResourceSnapshot(canRunInference = false, blockReason = "Térmica alta"),
        ),
      )
    assertEquals(LocalAiViewStatus.LIMITED, limited.status)
    assertEquals("Limitada", limited.statusLabel)

    val processing =
      LocalAiUiPresenter.buildState(
        TimelineSkeletonUiState(
          timeline = emptyTimeline,
          localAiSettings = LocalAiSettings(enabled = true),
          isRunningAiPilot = true,
        ),
      )
    assertEquals(LocalAiViewStatus.PROCESSING, processing.status)
    assertEquals("Procesando", processing.statusLabel)

    val ready =
      LocalAiUiPresenter.buildState(
        TimelineSkeletonUiState(
          timeline = emptyTimeline,
          localAiSettings = LocalAiSettings(enabled = true),
          aiPilotFocusMode = AiPilotFocusMode.SHORT_30S,
          aiPilotAutonomyLevel = AiPilotAutonomyLevel.SUPERVISED,
        ),
      )
    assertEquals(LocalAiViewStatus.READY, ready.status)
    assertEquals("Lista", ready.statusLabel)
    assertEquals("Short ≤ 30 s · Supervisado", ready.activeModeSummary)
  }

  @Test
  fun `presenter filters denied pilot decisions, dismissed suggestions, and verbose step logs`() {
    val session =
      AiPilotSessionReport(
        sessionId = "pilot_1",
        focusMode = AiPilotFocusMode.SHORT_30S,
        resolvedStrategy = "Short ≤ 30 s",
        autonomyLevel = AiPilotAutonomyLevel.SUPERVISED,
        userInstruction = "",
        pilotCritiqueHeadline = "Plan listo",
        instructionStance = AiInstructionStance.AUTONOMOUS_INITIATIVE,
        materialDigest = "8.0s · 1 clip · Luma 42%",
        stepsLog =
          listOf(
            "1/4 Material analizado: 8.0s · 1 clip · Luma 42%",
            "2/4 Estrategia elegida: Short ≤ 30 s",
            "3/4 Criterio ante instrucción: Plan listo",
            "Memoria aplicada: conservo velocidad 1.0x según tu preferencia previa.",
            "✓ Permitido por usuario: Ajustar color",
            "✕ Denegado y aprendido: Zoom sutil",
            "4/4 Plan listo en modo supervisado (1 acciones esperan Permitir / Denegar).",
          ),
        decisions =
          listOf(
            AiPilotDecisionRecord(
              decisionId = "d_allow",
              actionType = AiPilotActionType.COLOR_GRADE,
              title = "Ajustar contraste",
              reasonWhy = "Mejora lectura de sombras.",
              evidence = "Luma 42%",
              stance = AiInstructionStance.AUTONOMOUS_INITIATIVE,
              verdict = AiPilotDecisionVerdict.ALLOWED,
              targetClipId = "clip_v1",
              parametersSummary = "+12% contraste",
              payload =
                AiPilotActionPayload.CritiqueOnlyAction(
                  rejectedDirective = "",
                  alternativeTaken = "",
                ),
              executedAtIso = "2026-11-28T10:00:00Z",
            ),
            AiPilotDecisionRecord(
              decisionId = "d_deny",
              actionType = AiPilotActionType.KEYFRAME_MOTION,
              title = "Zoom sutil",
              reasonWhy = "Añade movimiento.",
              evidence = "0 keyframes",
              stance = AiInstructionStance.AUTONOMOUS_INITIATIVE,
              verdict = AiPilotDecisionVerdict.DENIED,
              targetClipId = "clip_v1",
              parametersSummary = "1.00x -> 1.08x",
              payload =
                AiPilotActionPayload.CritiqueOnlyAction(
                  rejectedDirective = "",
                  alternativeTaken = "",
                ),
              executedAtIso = "2026-11-28T10:00:00Z",
            ),
            AiPilotDecisionRecord(
              decisionId = "d_prop",
              actionType = AiPilotActionType.CUT_MARKERS,
              title = "Marcar 2 cortes",
              reasonWhy = "Rompe monotonía visual.",
              evidence = "0 marcadores",
              stance = AiInstructionStance.AUTONOMOUS_INITIATIVE,
              verdict = AiPilotDecisionVerdict.PROPOSED,
              targetClipId = "clip_v1",
              parametersSummary = "2 marcas",
              payload =
                AiPilotActionPayload.CutMarkersAction(
                  positionsMs = listOf(2_000L, 4_000L),
                  labels = listOf("Beat 1", "Beat 2"),
                ),
              executedAtIso = "2026-11-28T10:00:00Z",
            ),
          ),
      )

    val report =
      LocalEditAnalysisReport(
        deviceProfile = DeviceProfile(tier = DeviceMemoryTier.BALANCED),
        clipMetrics = null,
        projectMetrics =
          ProjectEditMetrics(
            totalClips = 1,
            videoClipCount = 1,
            timelineDurationMs = 8_000L,
            markerCount = 0,
            hasAdjustmentLayer = false,
            selectedClipLabel = "clip.mp4",
            selectedClipDurationMs = 8_000L,
            selectedClipKeyframeCount = 0,
            selectedClipHasFades = false,
            selectedClipHasAudio = true,
          ),
        suggestions =
          listOf(
            LocalEditSuggestion(
              suggestionId = "s_pending",
              category = EditFixCategory.COLOR_LIGHT,
              title = "Subir exposición",
              rationale = "Clip oscuro.",
              metricsEvidence = "Luma 25%",
              targetClipId = "clip_v1",
              status = EditFixStatus.PENDING,
              payload = EditFixPayload.CutMarkersFix(emptyList(), emptyList()),
            ),
            LocalEditSuggestion(
              suggestionId = "s_dismissed",
              category = EditFixCategory.AUDIO_FADE,
              title = "Fade audio",
              rationale = "Evita clics.",
              metricsEvidence = "0 fades",
              targetClipId = "clip_v1",
              status = EditFixStatus.DISMISSED,
              payload = EditFixPayload.CutMarkersFix(emptyList(), emptyList()),
            ),
          ),
        memoryGuardNote = "RAM OK",
      )

    val memory =
      listOf(
        AiPilotMemoryEntry(
          memoryId = "entry_1",
          topic = "COLOR_GRADE",
          preferenceBias = "Ajustar contraste",
          outcome = "PREFER",
          strength = 2,
          note = "nota",
          recordedAtIso = "2026-11-28T10:00:00Z",
        ),
        AiPilotMemoryEntry(
          memoryId = "entry_2",
          topic = "COLOR_GRADE",
          preferenceBias = "Duplicado",
          outcome = "PREFER",
          strength = 1,
          note = "nota",
          recordedAtIso = "2026-11-28T10:01:00Z",
        ),
      )

    val essential =
      LocalAiUiPresenter.buildState(
        TimelineSkeletonUiState(
          timeline = TimelineState(),
          localAiSettings = LocalAiSettings(enabled = true),
          aiPilotSession = session,
          editAnalysisReport = report,
          aiPilotMemory = memory,
        ),
      )

    assertEquals(listOf("d_allow", "d_prop"), essential.visiblePilotDecisions.map { it.decisionId })
    assertEquals(1, essential.pendingPilotCount)
    assertEquals(1, essential.appliedPilotCount)
    assertEquals(1, essential.deniedPilotCount)
    assertTrue(essential.canRollbackSession)

    assertEquals(listOf("s_pending"), essential.visibleSuggestions.map { it.suggestionId })
    assertEquals(1, essential.pendingSuggestionsCount)
    assertEquals(1, essential.dismissedSuggestionsCount)

    assertEquals(
      listOf(
        "Memoria aplicada: conservo velocidad 1.0x según tu preferencia previa.",
        "Plan listo en modo supervisado (1 acciones esperan Permitir / Denegar).",
      ),
      essential.essentialSteps,
    )
    assertEquals(1, essential.visibleMemoryEntries.size)
  }

  @Test
  fun `supervised allow, deny, rollback, and undo update essential presenter state via ViewModel history`() =
    runTest(testDispatcher) {
      val guard = StubResourceGuard()
      val assistant = LocalEditAssistant(guard, workDispatcher = testDispatcher)
      val vm =
        TimelineSkeletonViewModel(
          resourceGuard = guard,
          localEditAssistant = assistant,
          workDispatcher = testDispatcher,
        )

      vm.setLocalAiEnabled(true)
      vm.selectClip("clip_v2")
      vm.setAiPilotFocusMode(AiPilotFocusMode.SHORT_30S)
      vm.setAiPilotAutonomyLevel(AiPilotAutonomyLevel.SUPERVISED)
      vm.runAiPilot()
      advanceUntilIdle()

      val afterRun = LocalAiUiPresenter.buildState(vm.uiState.value)
      assertTrue(afterRun.pendingPilotCount >= 2)
      assertFalse(afterRun.canRollbackSession)

      val firstAction = afterRun.visiblePilotDecisions.first { it.verdict == AiPilotDecisionVerdict.PROPOSED }
      val secondAction =
        afterRun.visiblePilotDecisions.first {
          it.verdict == AiPilotDecisionVerdict.PROPOSED && it.decisionId != firstAction.decisionId
        }

      vm.allowPilotDecision(firstAction.decisionId)
      val afterAllow = LocalAiUiPresenter.buildState(vm.uiState.value)
      assertEquals(1, afterAllow.appliedPilotCount)
      assertEquals(1, afterAllow.appliedChangesCount)
      assertTrue(afterAllow.canUndo)
      assertTrue(afterAllow.canRollbackSession)

      vm.denyPilotDecision(secondAction.decisionId)
      val afterDeny = LocalAiUiPresenter.buildState(vm.uiState.value)
      assertFalse(afterDeny.visiblePilotDecisions.any { it.decisionId == secondAction.decisionId })
      assertEquals(1, afterDeny.deniedPilotCount)

      vm.rollbackLastAiPilotSession()
      val afterRollback = LocalAiUiPresenter.buildState(vm.uiState.value)
      assertFalse(afterRollback.canRollbackSession)
      assertEquals(0, afterRollback.appliedChangesCount)
      assertTrue(afterRollback.activeModeSummary.contains("Revertida"))

      vm.undo()
      val afterUndo = LocalAiUiPresenter.buildState(vm.uiState.value)
      assertEquals(1, afterUndo.appliedChangesCount)
      assertFalse(afterUndo.activeModeSummary.contains("Revertida"))
    }

  private class StubResourceGuard : ResourceGuard {
    private val _snapshot =
      MutableStateFlow(
        ResourceSnapshot(
          thermalTier = ThermalTier.NORMAL,
          availableRamMb = 1_800L,
          isLowMemory = false,
          batteryPercent = 85,
          isPowerSaveMode = false,
          canRunInference = true,
          blockReason = null,
        ),
      )
    override val snapshot: StateFlow<ResourceSnapshot> = _snapshot
    private val _deviceProfile = MutableStateFlow(DeviceProfile())
    override val deviceProfile: StateFlow<DeviceProfile> = _deviceProfile

    override fun refreshNow(settings: LocalAiSettings): ResourceSnapshot =
      _snapshot.value.also {
        val reason =
          DeviceResourceGuard.evaluatePolicy(
            settings = settings,
            thermalTier = ThermalTier.NORMAL,
            isLowMemory = false,
            isPowerSave = false,
            batteryPercent = 85,
          )
        _snapshot.value = it.copy(canRunInference = reason == null, blockReason = reason)
      }

    override fun resolveDeviceProfile(settings: LocalAiSettings): DeviceProfile = _deviceProfile.value
    override fun startMonitoring(settings: LocalAiSettings) = Unit
    override fun stopMonitoring() = Unit
  }
}
