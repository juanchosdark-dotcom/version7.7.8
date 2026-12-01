package com.example.core.export

import android.graphics.Bitmap
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlUtil
import androidx.media3.transformer.ExportException
import androidx.test.core.app.ApplicationProvider
import com.example.core.ai.api.AiInstructionStance
import com.example.core.ai.api.AiPilotActionPayload
import com.example.core.ai.api.AiPilotActionType
import com.example.core.ai.api.AiPilotAutonomyLevel
import com.example.core.ai.api.AiPilotDecisionRecord
import com.example.core.ai.api.AiPilotDecisionVerdict
import com.example.core.ai.api.AiPilotFocusMode
import com.example.core.ai.api.AiPilotSessionReport
import com.example.core.media.engine.ExportBitmapLifecycleGuard
import com.example.core.media.engine.Media3EngineBackend
import com.example.core.media.engine.MediaEngineBackend
import com.example.core.media.engine.RenderProgress
import com.example.core.media.model.ExportPreset
import com.example.core.media.model.MediaRenderTarget
import com.example.core.model.AdjustmentClipConfig
import com.example.core.model.AppliedAiAdjustment
import com.example.core.model.ClipKeyframe
import com.example.core.model.ClipKind
import com.example.core.model.MarkerColor
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.SubtitleClipConfig
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineMarker
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.project.ProjectRepository
import com.example.core.storage.TempCacheStorageManager
import com.example.ui.editor.TimelineSkeletonViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ExportPipelineTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @After
  fun resetExportBitmapGuard() {
    ExportBitmapLifecycleGuard.resetForTesting()
  }

  private class FakeMediaBackend : MediaEngineBackend {
    var failNextRender: Boolean = false
    var streamChannel: Channel<RenderProgress>? = null
    var cancelCalls: Int = 0
    var renderCalls: Int = 0
    var lastOutputFile: File? = null
    var lastRenderedTimeline: TimelineState? = null
    var lastRenderedAssets: List<MediaAsset>? = null
    var createTmpFileOnStart: Boolean = false

    override fun renderTimeline(
      timeline: TimelineState,
      assets: List<MediaAsset>,
      projectRootDir: File,
      renderTarget: MediaRenderTarget,
      outputFile: File,
    ): Flow<RenderProgress> {
      renderCalls++
      lastOutputFile = outputFile
      lastRenderedTimeline = timeline
      lastRenderedAssets = assets
      if (createTmpFileOnStart) {
        outputFile.parentFile?.mkdirs()
        File(
          outputFile.parentFile,
          ".${outputFile.nameWithoutExtension}_s1${Media3EngineBackend.STAGING_TEMP_SUFFIX}",
        ).writeBytes(ByteArray(1_024))
      }
      val ch = streamChannel
      if (ch != null) {
        return ch.receiveAsFlow()
      }
      return flow {
        emit(RenderProgress.Preparing)
        emit(RenderProgress.Running(35))
        if (failNextRender) {
          emit(RenderProgress.Failed("Codec H.265 no soportado"))
        } else {
          outputFile.parentFile?.mkdirs()
          outputFile.writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70))
          emit(RenderProgress.Running(100))
          emit(
            RenderProgress.Completed(
              outputFile = outputFile,
              durationMs = 2_000L,
              fileSizeBytes = outputFile.length(),
            ),
          )
        }
      }
    }

    override fun transcodeProxy(
      sourceFile: File,
      proxyOutputFile: File,
      targetHeight: Int,
    ): Flow<RenderProgress> = flow { emit(RenderProgress.Cancelled) }

    override fun cancelActiveRender() {
      cancelCalls++
      streamChannel?.trySend(RenderProgress.Cancelled)
      streamChannel?.close()
    }
  }

  private fun sampleTimelineAndAssets(): Pair<TimelineState, List<MediaAsset>> {
    val timeline =
      TimelineState(
        tracks = listOf(Track("v1", TrackType.VIDEO, 0, "Video")),
        clips =
          listOf(
            TimelineClip(
              clipId = "c1",
              trackId = "v1",
              kind = ClipKind.VIDEO,
              label = "Clip 1",
              timelineStartMs = 0L,
              timelineEndMs = 2_000L,
              sourceInMs = 0L,
              sourceOutMs = 2_000L,
              assetId = "a1",
            ),
          ),
      )
    val assets =
      listOf(
        MediaAsset(
          assetId = "a1",
          type = MediaType.VIDEO,
          displayName = "clip1.mp4",
          relativePath = "media/clip1.mp4",
          fingerprint = MediaFingerprint(128L, 2_000L, "hash", "video/mp4"),
        ),
      )
    return timeline to assets
  }

  @Test
  fun enqueueExport_completesAndPublishesMp4PathAndGalleryUri() = runTest {
    val rootDir = tempFolder.newFolder("export_success")
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val backend = FakeMediaBackend()
    val queueManager =
      ExportQueueManager(
        backend = backend,
        gallerySaveHelper = GallerySaveHelper(
          context = context,
          ioDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        ),
        scope = TestScope(testScheduler),
      )

    val (timeline, assets) = sampleTimelineAndAssets()
    val jobId =
      queueManager.enqueue(
        title = "Reel_Final",
        range = ExportRange.FullTimeline,
        exportConfig = ExportPreset.HD_1080P_H264.config,
        timelineSnapshot = timeline,
        assetsSnapshot = assets,
        projectRootDir = rootDir,
      )

    advanceUntilIdle()

    val item = queueManager.queue.value.first { it.jobId == jobId }
    assertEquals(ExportJobStatus.COMPLETED, item.status)
    assertEquals(100, item.progressPercent)
    assertNotNull(item.outputFilePath)
    assertNotNull(item.galleryUri)
    assertTrue((item.outputSizeBytes ?: 0L) > 0L)
    assertNull(item.errorMessage)
  }

  @Test
  fun cancelRunningJob_transitionsSafelyToCancelledAndUnblocksNextJob() = runTest {
    val rootDir = tempFolder.newFolder("export_cancel")
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val backend = FakeMediaBackend().apply { createTmpFileOnStart = true }
    val channel = Channel<RenderProgress>(Channel.UNLIMITED)
    backend.streamChannel = channel

    val queueManager =
      ExportQueueManager(
        backend = backend,
        gallerySaveHelper = GallerySaveHelper(
          context = context,
          ioDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        ),
        scope = TestScope(testScheduler),
      )

    val (timeline, assets) = sampleTimelineAndAssets()
    val firstId =
      queueManager.enqueue(
        title = "First_Job",
        range = ExportRange.FullTimeline,
        exportConfig = ExportPreset.HD_1080P_H264.config,
        timelineSnapshot = timeline,
        assetsSnapshot = assets,
        projectRootDir = rootDir,
      )

    channel.trySend(RenderProgress.Preparing)
    channel.trySend(RenderProgress.Running(42))
    advanceUntilIdle()

    val firstOutput = backend.lastOutputFile!!
    val firstTmp =
      File(
        firstOutput.parentFile,
        ".${firstOutput.nameWithoutExtension}_s1${Media3EngineBackend.STAGING_TEMP_SUFFIX}",
      )
    assertTrue(firstTmp.exists())

    val runningItem = queueManager.queue.value.first { it.jobId == firstId }
    assertEquals(ExportJobStatus.RUNNING, runningItem.status)
    assertEquals(42, runningItem.progressPercent)

    // Switch backend to normal completion for the second job once the first is cancelled.
    queueManager.cancelJob(firstId)
    backend.streamChannel = null

    val secondId =
      queueManager.enqueue(
        title = "Second_Job",
        range = ExportRange.FullTimeline,
        exportConfig = ExportPreset.HD_1080P_H264.config,
        timelineSnapshot = timeline,
        assetsSnapshot = assets,
        projectRootDir = rootDir,
      )

    advanceUntilIdle()

    val firstAfterCancel = queueManager.queue.value.first { it.jobId == firstId }
    val secondAfterCancel = queueManager.queue.value.first { it.jobId == secondId }
    assertEquals(1, backend.cancelCalls)
    assertEquals(ExportJobStatus.CANCELLED, firstAfterCancel.status)
    assertFalse(firstOutput.exists())
    assertFalse(firstTmp.exists())
    assertEquals(ExportJobStatus.COMPLETED, secondAfterCancel.status)
    assertTrue(queueManager.storageUpdateVersion.value > 0L)
  }

  @Test
  fun cancelRaceWithCompletedEvent_preservesCancelledStateAndDeletesStagingFiles() = runTest {
    val rootDir = tempFolder.newFolder("export_cancel_race")
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val channel = Channel<RenderProgress>(Channel.UNLIMITED)
    val backend =
      FakeMediaBackend().apply {
        streamChannel = channel
        createTmpFileOnStart = true
      }

    val queueManager =
      ExportQueueManager(
        backend = backend,
        gallerySaveHelper = GallerySaveHelper(
          context = context,
          ioDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        ),
        scope = TestScope(testScheduler),
      )

    val (timeline, assets) = sampleTimelineAndAssets()
    val jobId =
      queueManager.enqueue(
        title = "Race_Job",
        range = ExportRange.FullTimeline,
        exportConfig = ExportPreset.HD_1080P_H264.config,
        timelineSnapshot = timeline,
        assetsSnapshot = assets,
        projectRootDir = rootDir,
      )

    channel.trySend(RenderProgress.Preparing)
    channel.trySend(RenderProgress.Running(95))
    advanceUntilIdle()

    val outFile = backend.lastOutputFile!!
    outFile.writeBytes(ByteArray(256))

    // Cancel and simulate an in-flight Completed callback arriving after cancellation.
    queueManager.cancelJob(jobId)
    channel.trySend(RenderProgress.Completed(outFile, durationMs = 2_000L, fileSizeBytes = 256L))
    channel.close()
    advanceUntilIdle()

    val item = queueManager.queue.value.first { it.jobId == jobId }
    assertEquals(ExportJobStatus.CANCELLED, item.status)
    assertNull(item.galleryUri)
    assertNull(item.outputFilePath)
    assertFalse(outFile.exists())
  }

  @Test
  fun clearFinished_deletesFinishedArtifactsWhilePreservingActiveExports() = runTest {
    val rootDir = tempFolder.newFolder("export_clear_finished")
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val backend = FakeMediaBackend()

    val queueManager =
      ExportQueueManager(
        backend = backend,
        gallerySaveHelper = GallerySaveHelper(
          context = context,
          ioDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        ),
        scope = TestScope(testScheduler),
      )

    val (timeline, assets) = sampleTimelineAndAssets()
    val finishedId =
      queueManager.enqueue(
        title = "Finished_Job",
        range = ExportRange.FullTimeline,
        exportConfig = ExportPreset.HD_1080P_H264.config,
        timelineSnapshot = timeline,
        assetsSnapshot = assets,
        projectRootDir = rootDir,
      )
    advanceUntilIdle()

    val finishedFile = File(queueManager.queue.value.first { it.jobId == finishedId }.outputFilePath!!)
    assertTrue(finishedFile.exists())

    // Start a second long-running job that stays active
    val activeChannel = Channel<RenderProgress>(Channel.UNLIMITED)
    backend.streamChannel = activeChannel
    backend.createTmpFileOnStart = true
    val activeId =
      queueManager.enqueue(
        title = "Active_Job",
        range = ExportRange.FullTimeline,
        exportConfig = ExportPreset.HD_1080P_H264.config,
        timelineSnapshot = timeline,
        assetsSnapshot = assets,
        projectRootDir = rootDir,
      )
    activeChannel.trySend(RenderProgress.Running(50))
    advanceUntilIdle()

    val activeTmp =
      File(
        backend.lastOutputFile!!.parentFile,
        ".${backend.lastOutputFile!!.nameWithoutExtension}_s1${Media3EngineBackend.STAGING_TEMP_SUFFIX}",
      )
    assertTrue(activeTmp.exists())

    queueManager.clearFinished()

    assertFalse(finishedFile.exists())
    assertTrue(activeTmp.exists())
    assertEquals(listOf(activeId), queueManager.queue.value.map { it.jobId })
  }

  @Test
  fun failedExport_surfacesErrorMessageAndRecoversOnRetry() = runTest {
    val rootDir = tempFolder.newFolder("export_retry")
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val backend = FakeMediaBackend().apply { failNextRender = true }
    val queueManager =
      ExportQueueManager(
        backend = backend,
        gallerySaveHelper = GallerySaveHelper(
          context = context,
          ioDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        ),
        scope = TestScope(testScheduler),
      )

    val (timeline, assets) = sampleTimelineAndAssets()
    val jobId =
      queueManager.enqueue(
        title = "Retry_Job",
        range = ExportRange.FullTimeline,
        exportConfig = ExportPreset.HD_1080P_H264.config,
        timelineSnapshot = timeline,
        assetsSnapshot = assets,
        projectRootDir = rootDir,
      )

    advanceUntilIdle()

    val failedItem = queueManager.queue.value.first { it.jobId == jobId }
    assertEquals(ExportJobStatus.FAILED, failedItem.status)
    assertEquals("Codec H.265 no soportado", failedItem.errorMessage)

    backend.failNextRender = false
    queueManager.retryJob(jobId)
    advanceUntilIdle()

    val retriedItem = queueManager.queue.value.first { it.jobId == jobId }
    assertEquals(ExportJobStatus.COMPLETED, retriedItem.status)
    assertNull(retriedItem.errorMessage)
    assertEquals(100, retriedItem.progressPercent)
  }

  @Test
  fun viewModel_updatesRealCacheDirMetricsOnFinishAndCancelAndPreservesActiveExport() = runTest {
    val testDispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(testDispatcher)
    val rootDir = tempFolder.newFolder("vm_export_cache")
    val filesDir = File(rootDir, "files").apply { mkdirs() }
    val cacheDir = File(rootDir, "cache").apply { mkdirs() }
    try {
      val context = ApplicationProvider.getApplicationContext<android.content.Context>()
      val backend = FakeMediaBackend()
      val queueManager =
        ExportQueueManager(
          backend = backend,
          gallerySaveHelper = GallerySaveHelper(context = context, ioDispatcher = testDispatcher),
          scope = TestScope(testScheduler),
        )
      val projectRepo = ProjectRepository(File(filesDir, "projects"), ioDispatcher = testDispatcher)
      val cacheManager =
        TempCacheStorageManager(cacheDir, projectRepo.projectsDir, ioDispatcher = testDispatcher)

      val vm =
        TimelineSkeletonViewModel(
          exportQueueManager = queueManager,
          projectRepository = projectRepo,
          tempCacheStorageManager = cacheManager,
          projectRootDir = cacheDir,
        )
      advanceUntilIdle()

      assertEquals(0L, vm.uiState.value.cacheStorageStats.totalCacheBytes)

      // 1. Finish export -> real cacheDir exportScratchBytes reported cleanly
      val (timeline, assets) = sampleTimelineAndAssets()
      val completedId =
        queueManager.enqueue(
          title = "VM_Done",
          range = ExportRange.FullTimeline,
          exportConfig = ExportPreset.HD_1080P_H264.config,
          timelineSnapshot = timeline,
          assetsSnapshot = assets,
          projectRootDir = cacheDir,
        )
      advanceUntilIdle()

      val completedItem = queueManager.queue.value.first { it.jobId == completedId }
      assertEquals(ExportJobStatus.COMPLETED, completedItem.status)
      assertTrue(vm.uiState.value.cacheStorageStats.exportScratchBytes > 0L)
      val bytesAfterFinish = vm.uiState.value.cacheStorageStats.exportScratchBytes

      // 2. Cancel running export -> .tmp.mp4 deleted and cacheStorageStats drops back down
      val cancelChannel = Channel<RenderProgress>(Channel.UNLIMITED)
      backend.streamChannel = cancelChannel
      backend.createTmpFileOnStart = true
      val cancelId =
        queueManager.enqueue(
          title = "VM_Cancel",
          range = ExportRange.FullTimeline,
          exportConfig = ExportPreset.HD_1080P_H264.config,
          timelineSnapshot = timeline,
          assetsSnapshot = assets,
          projectRootDir = cacheDir,
        )
      cancelChannel.trySend(RenderProgress.Running(30))
      advanceUntilIdle()
      assertTrue(cacheManager.measureStorage().exportScratchBytes > bytesAfterFinish)

      queueManager.cancelJob(cancelId)
      advanceUntilIdle()
      assertEquals(bytesAfterFinish, vm.uiState.value.cacheStorageStats.exportScratchBytes)

      // 3. Active export + stale proxy/temp_media -> clearTemporaryCache removes stale files & keeps active export + .json
      cacheManager.proxiesDir.apply { mkdirs() }.resolve("stale_proxy.mp4").writeBytes(ByteArray(2_000))
      cacheManager.tempMediaDir.apply { mkdirs() }.resolve("stale_clip.mp4").writeBytes(ByteArray(3_000))
      val activeChannel = Channel<RenderProgress>(Channel.UNLIMITED)
      backend.streamChannel = activeChannel
      backend.createTmpFileOnStart = true
      val activeId =
        queueManager.enqueue(
          title = "VM_Active",
          range = ExportRange.FullTimeline,
          exportConfig = ExportPreset.HD_1080P_H264.config,
          timelineSnapshot = timeline,
          assetsSnapshot = assets,
          projectRootDir = cacheDir,
        )
      activeChannel.trySend(RenderProgress.Running(65))
      advanceUntilIdle()

      val activeTmp =
        File(
          backend.lastOutputFile!!.parentFile,
          ".${backend.lastOutputFile!!.nameWithoutExtension}_s1${Media3EngineBackend.STAGING_TEMP_SUFFIX}",
        )
      assertTrue(activeTmp.exists())

      vm.clearTemporaryCache()
      advanceUntilIdle()

      assertTrue(activeTmp.exists())
      assertEquals(0L, vm.uiState.value.cacheStorageStats.proxiesBytes)
      assertEquals(0L, vm.uiState.value.cacheStorageStats.tempMediaBytes)
      assertEquals(activeTmp.length(), vm.uiState.value.cacheStorageStats.exportScratchBytes)
      assertTrue(projectRepo.projectFileFor(vm.uiState.value.recentProjects.first { it.isActive }.projectId).exists())
      assertEquals(1, vm.activeExportCount.value)
      assertEquals(ExportJobStatus.RUNNING, queueManager.queue.value.first { it.jobId == activeId }.status)

      queueManager.cancelJob(activeId)
      advanceUntilIdle()
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun formatExportErrorMessage_includesErrorCodeNameErrorCodeAndCauseMessage() {
    val rootCause = IllegalStateException("Canvas: trying to use a recycled bitmap")
    val exportException = ExportException.createForUnexpected(rootCause)

    val formatted =
      Media3EngineBackend.formatExportErrorMessage(
        exportException = exportException,
        fallbackMessage = "Error en Media3 Transformer",
      )

    assertTrue(formatted.contains(exportException.errorCodeName))
    assertTrue(formatted.contains(exportException.errorCode.toString()))
    assertTrue(formatted.contains("Canvas: trying to use a recycled bitmap"))
  }

  private fun createVideoFrameProcessingExportException(
    cause: VideoFrameProcessingException,
  ): ExportException {
    val method =
      ExportException::class.java.getDeclaredMethod(
        "createForVideoFrameProcessingException",
        VideoFrameProcessingException::class.java,
      )
    method.isAccessible = true
    return method.invoke(null, cause) as ExportException
  }

  @Test
  fun formatExportErrorMessage_extractsNestedCauseFor5001AndNeverMasksWithUnset() {
    val glCause = GlUtil.GlException("Fragment shader compile failed in color pass")
    val vfpException = VideoFrameProcessingException(glCause)
    val exportException = createVideoFrameProcessingExportException(vfpException)

    val formatted =
      Media3EngineBackend.formatExportErrorMessage(
        exportException = exportException,
        fallbackMessage = "Error en Media3 Transformer",
      )

    assertTrue(formatted.contains("ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED"))
    assertTrue(formatted.contains("5001"))
    assertTrue(formatted.contains("GlException"))
    assertTrue(formatted.contains("Fragment shader compile failed in color pass"))
    assertFalse("Must never leak @UNSET into queue error message: $formatted", formatted.contains("@UNSET"))
  }

  @Test
  fun formatExportErrorMessage_unwrapsMultiHopCauseChainAndFormatsTimestamp() {
    val root = IllegalArgumentException("Crop output width must be even")
    val wrapper = IllegalStateException("FrameProcessor configure failed", root)
    val vfpException = VideoFrameProcessingException(wrapper, 1_500_000L)
    val exportException = createVideoFrameProcessingExportException(vfpException)

    val formatted =
      Media3EngineBackend.formatExportErrorMessage(
        exportException = exportException,
        fallbackMessage = "Error en Media3 Transformer",
      )

    assertTrue(formatted.contains("IllegalArgumentException"))
    assertTrue(formatted.contains("Crop output width must be even"))
    assertTrue(formatted.contains("IllegalStateException"))
    assertTrue(formatted.contains("@1500ms"))
    assertFalse(formatted.contains("@UNSET"))
  }

  @Test
  fun formatExportErrorMessage_stripsStandaloneUnsetWhenInnerCauseMissing() {
    val vfpException = VideoFrameProcessingException("@UNSET")
    val exportException = createVideoFrameProcessingExportException(vfpException)

    val formatted =
      Media3EngineBackend.formatExportErrorMessage(
        exportException = exportException,
        fallbackMessage = "Error en Media3 Transformer",
      )

    assertTrue(formatted.contains("5001"))
    assertTrue(formatted.contains("VideoFrameProcessingException"))
    assertFalse(formatted.contains("@UNSET"))
  }

  @Test
  fun retryExportJob_refreshesTimelineAndAssetsSnapshotFromLiveEditorState() = runTest {
    val testDispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(testDispatcher)
    val rootDir = tempFolder.newFolder("vm_retry_snapshot")
    try {
      val context = ApplicationProvider.getApplicationContext<android.content.Context>()
      val backend = FakeMediaBackend().apply { failNextRender = true }
      val queueManager =
        ExportQueueManager(
          backend = backend,
          gallerySaveHelper = GallerySaveHelper(context = context, ioDispatcher = testDispatcher),
          scope = TestScope(testScheduler),
        )
      val vm =
        TimelineSkeletonViewModel(
          exportQueueManager = queueManager,
          projectRootDir = rootDir,
        )
      advanceUntilIdle()

      val (initialTimeline, initialAssets) = sampleTimelineAndAssets()
      val jobId =
        queueManager.enqueue(
          title = "Retry_Snapshot_Job",
          range = ExportRange.FullTimeline,
          exportConfig = ExportPreset.HD_1080P_H264.config,
          timelineSnapshot = initialTimeline,
          assetsSnapshot = initialAssets,
          projectRootDir = rootDir,
        )
      advanceUntilIdle()

      assertEquals(ExportJobStatus.FAILED, queueManager.queue.value.first { it.jobId == jobId }.status)
      assertEquals(1, backend.lastRenderedTimeline?.clips?.size)

      // Edit timeline in the ViewModel before retrying (e.g. add marker and split/modify clip)
      vm.addMarkerAtPlayhead("Fix aplicado")
      advanceUntilIdle()
      val liveTimeline = vm.uiState.value.timeline
      val liveAssets = vm.uiState.value.assets

      backend.failNextRender = false
      vm.retryExportJob(jobId)
      advanceUntilIdle()

      val retried = queueManager.queue.value.first { it.jobId == jobId }
      assertEquals(ExportJobStatus.COMPLETED, retried.status)
      assertEquals(liveTimeline, backend.lastRenderedTimeline)
      assertEquals(liveAssets, backend.lastRenderedAssets)
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun aiTraceability_distinguishesManualProjectVsAiShortAndLongModesWithActiveSteps() {
    val (baseTimeline, _) = sampleTimelineAndAssets()

    val manualSummary =
      ExportAiTraceability.buildSummaryForRange(
        timeline = baseTimeline,
        range = ExportRange.FullTimeline,
        appliedAiAdjustments = emptyList(),
        aiPilotSession = null,
      )
    assertFalse(manualSummary.aiUsed)
    assertEquals(0, manualSummary.activeInRenderCount)
    assertTrue(manualSummary.statusLabel.contains("Sin uso de IA"))
    assertTrue(manualSummary.stepSummaries.isEmpty())

    val aiTimeline =
      TimelineState(
        tracks =
          listOf(
            Track("t_adj", TrackType.ADJUSTMENT, 0, "Ajuste"),
            Track("t_sub", TrackType.SUBTITLE, 1, "Subtítulos"),
            Track("t_vid", TrackType.VIDEO, 2, "Video V1"),
          ),
        clips =
          listOf(
            TimelineClip(
              clipId = "clip_v1",
              trackId = "t_vid",
              kind = ClipKind.VIDEO,
              label = "Clip 1",
              timelineStartMs = 0L,
              timelineEndMs = 2_000L,
              sourceInMs = 0L,
              sourceOutMs = 2_000L,
              assetId = "a1",
            ),
            TimelineClip(
              clipId = "clip_v2",
              trackId = "t_vid",
              kind = ClipKind.VIDEO,
              label = "Clip 2",
              timelineStartMs = 2_000L,
              timelineEndMs = 6_000L,
              sourceInMs = 0L,
              sourceOutMs = 4_800L,
              assetId = "a1",
              speed = 1.2f,
              videoConfig =
                VideoClipConfig(
                  fadeInMs = 180L,
                  keyframes = listOf(ClipKeyframe("kf1", offsetMs = 0L, scale = 1.08f)),
                ),
            ),
            TimelineClip(
              clipId = "clip_ai_pilot_lut_1",
              trackId = "t_adj",
              kind = ClipKind.ADJUSTMENT,
              label = "Piloto IA · Color",
              timelineStartMs = 0L,
              timelineEndMs = 6_000L,
              adjustmentConfig = AdjustmentClipConfig(brightness = 0.08f, contrast = 1.1f),
            ),
            TimelineClip(
              clipId = "clip_ai_pilot_sub_1",
              trackId = "t_sub",
              kind = ClipKind.SUBTITLE,
              label = "Mira esto",
              timelineStartMs = 0L,
              timelineEndMs = 1_800L,
              subtitleConfig = SubtitleClipConfig(text = "Mira esto: Clip 1"),
            ),
          ),
        markers = listOf(TimelineMarker("m1", positionMs = 2_000L, label = "Beat Short 1", color = MarkerColor.CYAN)),
      )

    val shortAdjustments =
      listOf(
        AppliedAiAdjustment(
          adjustmentId = "pilot_adj_color",
          suggestionId = "dec_color",
          category = AiPilotActionType.COLOR_GRADE.name,
          title = "Gradación limpia",
          rationale = "Ajuste de contraste",
          targetClipId = "clip_v2",
          parametersSummary = "Brillo +0.08 · Contraste 1.10",
          appliedAtIso = "2026-11-28T10:00:00Z",
          modeLabel = "Modo Short ≤ 30 s",
        ),
        AppliedAiAdjustment(
          adjustmentId = "pilot_adj_speed",
          suggestionId = "dec_speed",
          category = AiPilotActionType.RHYTHM_SPEED_SHORT.name,
          title = "Ritmo ágil 1.20x",
          rationale = "Retención Short",
          targetClipId = "clip_v2",
          parametersSummary = "Velocidad 1.20x",
          appliedAtIso = "2026-11-28T10:00:00Z",
          modeLabel = "Modo Short ≤ 30 s",
        ),
        AppliedAiAdjustment(
          adjustmentId = "pilot_adj_sub",
          suggestionId = "dec_sub",
          category = AiPilotActionType.HOOK_SUBTITLE.name,
          title = "Insertar gancho inicial en subtítulos",
          rationale = "Gancho inicial",
          targetClipId = null,
          parametersSummary = "\"Mira esto: Clip 1\" (0–1800ms)",
          appliedAtIso = "2026-11-28T10:00:00Z",
          modeLabel = "Modo Short ≤ 30 s",
        ),
        AppliedAiAdjustment(
          adjustmentId = "pilot_adj_cut",
          suggestionId = "dec_cut",
          category = AiPilotActionType.CUT_MARKERS.name,
          title = "Marcar 1 punto de ritmo visual",
          rationale = "Cambio de plano",
          targetClipId = "clip_v2",
          parametersSummary = "1 marca (Beat Short)",
          appliedAtIso = "2026-11-28T10:00:00Z",
          modeLabel = "Modo Short ≤ 30 s",
        ),
      )

    val shortFullSummary =
      ExportAiTraceability.buildSummaryForRange(
        timeline = aiTimeline,
        range = ExportRange.FullTimeline,
        appliedAiAdjustments = shortAdjustments,
        aiPilotSession = null,
      )
    assertTrue(shortFullSummary.aiUsed)
    assertEquals("Modo Short ≤ 30 s", shortFullSummary.modeLabel)
    assertEquals(4, shortFullSummary.activeInRenderCount)
    assertEquals(0, shortFullSummary.outOfRangeOrRevertedCount)
    assertTrue(shortFullSummary.categoryBadges.contains("Color / LUT"))
    assertTrue(shortFullSummary.categoryBadges.contains("Ritmo / Velocidad"))
    assertTrue(shortFullSummary.categoryBadges.contains("Subtítulos IA"))
    assertTrue(shortFullSummary.categoryBadges.contains("Cortes / Marcas"))
    assertTrue(shortFullSummary.stepSummaries.any { it.contains("Gradación limpia") })
    assertTrue(shortFullSummary.stepSummaries.any { it.contains("Mira esto: Clip 1") })

    // Slicing only [0..1900ms] excludes clip_v2 (starts at 2000ms) and its marker at 2000ms, keeping only the hook subtitle
    val firstChapterSummary =
      ExportAiTraceability.buildSummaryForRange(
        timeline = aiTimeline,
        range = ExportRange.MarkerSpan(null, null, startMs = 0L, endMs = 1_900L, label = "Inicio"),
        appliedAiAdjustments = shortAdjustments,
        aiPilotSession = null,
      )
    assertTrue(firstChapterSummary.aiUsed)
    assertEquals(1, firstChapterSummary.activeInRenderCount)
    assertEquals(3, firstChapterSummary.outOfRangeOrRevertedCount)
    assertEquals(listOf("Subtítulos IA"), firstChapterSummary.categoryBadges)

    // Deleting subtitle clip and removing markers dynamically syncs traceability down to remaining valid edits
    val withoutSubAndMarkers =
      aiTimeline.copy(
        clips = aiTimeline.clips.filterNot { it.kind == ClipKind.SUBTITLE },
        markers = emptyList(),
      )
    val syncedAfterDelete =
      ExportAiTraceability.buildSummaryForRange(
        timeline = withoutSubAndMarkers,
        range = ExportRange.FullTimeline,
        appliedAiAdjustments = shortAdjustments,
        aiPilotSession = null,
      )
    assertTrue(syncedAfterDelete.aiUsed)
    assertEquals(2, syncedAfterDelete.activeInRenderCount)
    assertEquals(2, syncedAfterDelete.outOfRangeOrRevertedCount)
  }

  @Test
  fun exportQueueManager_capturesAndRefreshesAiTraceabilitySnapshotOnEnqueueAndRetry() = runTest {
    val testDispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(testDispatcher)
    val rootDir = tempFolder.newFolder("queue_ai_trace")
    try {
      val context = ApplicationProvider.getApplicationContext<android.content.Context>()
      val backend = FakeMediaBackend()
      val queueManager =
        ExportQueueManager(
          backend = backend,
          gallerySaveHelper = GallerySaveHelper(context = context, ioDispatcher = testDispatcher),
          scope = TestScope(testScheduler),
        )
      val vm =
        TimelineSkeletonViewModel(
          exportQueueManager = queueManager,
          projectRootDir = rootDir,
        )
      val (timeline, assets) = sampleTimelineAndAssets()

      // Enqueue manual job (no AI adjustments)
      val manualJobId =
        queueManager.enqueue(
          title = "Manual_Render",
          range = ExportRange.FullTimeline,
          exportConfig = ExportPreset.SOCIAL_720P_H264.config,
          timelineSnapshot = timeline,
          assetsSnapshot = assets,
          projectRootDir = rootDir,
          appliedAiAdjustmentsSnapshot = emptyList(),
        )
      advanceUntilIdle()
      val manualItem = queueManager.queue.value.first { it.jobId == manualJobId }
      assertFalse(manualItem.aiTraceability.aiUsed)
      assertTrue(manualItem.aiTraceability.statusLabel.contains("Sin uso de IA"))

      // Enqueue failing AI-assisted job via Long Video pilot session & retry after removing AI adjustments
      val aiTimeline =
        timeline.copy(
          tracks = timeline.tracks + Track("t_adj", TrackType.ADJUSTMENT, 1, "Color"),
          clips =
            timeline.clips +
              TimelineClip(
                clipId = "clip_ai_pilot_lut_long",
                trackId = "t_adj",
                kind = ClipKind.ADJUSTMENT,
                label = "Piloto IA · Color",
                timelineStartMs = 0L,
                timelineEndMs = 2_000L,
                adjustmentConfig = AdjustmentClipConfig(contrast = 1.12f),
              ),
        )
      val longPilotAdj =
        listOf(
          AppliedAiAdjustment(
            adjustmentId = "pilot_long_1",
            suggestionId = "dec_long_1",
            category = AiPilotActionType.COLOR_GRADE.name,
            title = "Color cinematográfico estable",
            rationale = "Continuidad en video largo",
            targetClipId = "c1",
            parametersSummary = "Contraste 1.12",
            appliedAtIso = "2026-11-28T10:15:00Z",
          ),
        )
      val longSession =
        AiPilotSessionReport(
          sessionId = "sess_long",
          focusMode = AiPilotFocusMode.LONG_VIDEO,
          resolvedStrategy = "Video largo (continuidad narrativa, audio limpio y color estable)",
          autonomyLevel = AiPilotAutonomyLevel.AUTONOMOUS,
          userInstruction = "",
          pilotCritiqueHeadline = "Plan ejecutado",
          instructionStance = AiInstructionStance.AUTONOMOUS_INITIATIVE,
          materialDigest = "2.0s · 1 clip",
          stepsLog = listOf("1/4 Material analizado"),
          decisions =
            listOf(
              AiPilotDecisionRecord(
                decisionId = "dec_long_1",
                actionType = AiPilotActionType.COLOR_GRADE,
                title = "Color cinematográfico estable",
                reasonWhy = "Continuidad",
                evidence = "Luma 48%",
                stance = AiInstructionStance.AUTONOMOUS_INITIATIVE,
                verdict = AiPilotDecisionVerdict.EXECUTED,
                targetClipId = "c1",
                parametersSummary = "Contraste 1.12",
                payload =
                  AiPilotActionPayload.ColorGradeAction(
                    targetClipId = "c1",
                    brightness = 0f,
                    contrast = 1.12f,
                    saturation = 1.0f,
                    vibrance = 0f,
                    temperature = 0f,
                    lutPresetId = null,
                    lutStrength = 0f,
                    spanStartMs = 0L,
                    spanEndMs = 2_000L,
                  ),
                executedAtIso = "2026-11-28T10:15:00Z",
              ),
            ),
        )

      backend.failNextRender = true
      val failedAiJobId =
        queueManager.enqueue(
          title = "AI_Long_Render",
          range = ExportRange.FullTimeline,
          exportConfig = ExportPreset.HD_1080P_H264.config,
          timelineSnapshot = aiTimeline,
          assetsSnapshot = assets,
          projectRootDir = rootDir,
          appliedAiAdjustmentsSnapshot = longPilotAdj,
          aiPilotSessionSnapshot = longSession,
        )
      advanceUntilIdle()

      val failedAiItem = queueManager.queue.value.first { it.jobId == failedAiJobId }
      assertEquals(ExportJobStatus.FAILED, failedAiItem.status)
      assertTrue(failedAiItem.aiTraceability.aiUsed)
      assertEquals("Modo Video largo", failedAiItem.aiTraceability.modeLabel)
      assertTrue(failedAiItem.aiTraceability.stepSummaries.any { it.contains("Color cinematográfico estable") })

      // Retry after rolling back AI edits in the live ViewModel -> snapshot traceability refreshes to manual
      backend.failNextRender = false
      vm.retryExportJob(failedAiJobId)
      advanceUntilIdle()

      val retriedAiItem = queueManager.queue.value.first { it.jobId == failedAiJobId }
      assertEquals(ExportJobStatus.COMPLETED, retriedAiItem.status)
      assertFalse(retriedAiItem.aiTraceability.aiUsed)
      assertTrue(retriedAiItem.aiTraceability.statusLabel.contains("Sin uso de IA"))
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun exportQueueManager_keepsBitmapProtectionActiveWhileRunningAndFlushesOnCleanCompletion() = runTest {
    val rootDir = tempFolder.newFolder("export_guard_queue")
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val channel = Channel<RenderProgress>(Channel.UNLIMITED)
    val backend = FakeMediaBackend().apply { streamChannel = channel }
    val queueManager =
      ExportQueueManager(
        backend = backend,
        gallerySaveHelper = GallerySaveHelper(
          context = context,
          ioDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        ),
        scope = TestScope(testScheduler),
      )

    val (timeline, assets) = sampleTimelineAndAssets()
    val jobId =
      queueManager.enqueue(
        title = "Guard_Queue_Job",
        range = ExportRange.FullTimeline,
        exportConfig = ExportPreset.HD_1080P_H264.config,
        timelineSnapshot = timeline,
        assetsSnapshot = assets,
        projectRootDir = rootDir,
      )
    channel.trySend(RenderProgress.Preparing)
    channel.trySend(RenderProgress.Running(55))
    advanceUntilIdle()

    val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
    ExportBitmapLifecycleGuard.deferOrRecycle(bitmap)
    assertTrue(ExportBitmapLifecycleGuard.isExportProtected())
    assertFalse("Bitmap must not be recycled while export job is running", bitmap.isRecycled)

    val outFile = backend.lastOutputFile!!
    outFile.parentFile?.mkdirs()
    outFile.writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70))
    channel.trySend(RenderProgress.Completed(outFile, durationMs = 2_000L, fileSizeBytes = outFile.length()))
    channel.close()
    advanceUntilIdle()

    val finished = queueManager.queue.value.first { it.jobId == jobId }
    assertEquals(ExportJobStatus.COMPLETED, finished.status)
    assertFalse(ExportBitmapLifecycleGuard.isExportProtected())
    assertTrue("Deferred bitmap must recycle cleanly once export queue is idle", bitmap.isRecycled)
  }
}
