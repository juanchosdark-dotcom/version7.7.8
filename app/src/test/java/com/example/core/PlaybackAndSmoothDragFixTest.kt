package com.example.core

import android.app.Application
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.core.media.model.MediaUiErrorKind
import com.example.core.media.model.RenderSettings
import com.example.core.media.playback.PreviewPlayerController
import com.example.core.media.probe.MediaProbe
import com.example.core.model.ClipKind
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import com.example.core.model.VideoClipConfig
import com.example.core.project.ProjectRepository
import com.example.core.storage.TempCacheStorageManager
import com.example.core.timeline.TimelineEngine
import com.example.ui.editor.TimelineSkeletonViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlaybackAndSmoothDragFixTest {

  @Test
  fun `media probe infers concrete image mime types from extensions and handles corrupt images safely`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val probe = MediaProbe(app)
    val tempDir = Files.createTempDirectory("probe_fix_").toFile()
    try {
      val pngFile = File(tempDir, "photo.png")
      pngFile.outputStream().use { out ->
        Bitmap.createBitmap(16, 12, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
      }
      val fpPng = probe.probeFile(pngFile, fallbackMimeType = "application/octet-stream")
      assertEquals("image/png", fpPng.mimeType)
      assertEquals(16, fpPng.width)
      assertEquals(12, fpPng.height)
      assertTrue(fpPng.durationMs > 0L)

      val heicFile = File(tempDir, "still.heic").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
      val fpHeic = probe.probeFile(heicFile, fallbackMimeType = "image/*")
      assertEquals("image/heic", fpHeic.mimeType)
    } finally {
      tempDir.deleteRecursively()
    }
  }

  @Test
  fun `preview player maps codec image mime errors without masking them as missing local file and resets errors on retry`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val controller = PreviewPlayerController(app)
    try {
      val mimeErr = PreviewPlayerController.mapThrowableToUiError(IllegalArgumentException("Unsupported image mime type"))
      assertEquals(MediaUiErrorKind.UNSUPPORTED_FORMAT_OR_DECODER, mimeErr.kind)

      val missingErr = PreviewPlayerController.mapThrowableToUiError(FileNotFoundException("missing.mp4"))
      assertEquals(MediaUiErrorKind.FILE_UNAVAILABLE, missingErr.kind)

      val timeline =
        TimelineState(
          tracks = listOf(Track(trackId = "t_vid", name = "V1", type = TrackType.VIDEO, order = 0)),
          clips = emptyList(),
        )
      controller.loadTimelinePreview(
        timeline = timeline,
        assets = emptyList(),
        projectRootDir = app.cacheDir,
        renderSettings = RenderSettings(),
      )
      controller.clearError()
      assertNull(controller.state.value.uiError)
      assertNull(controller.state.value.statusNote)
      assertNull(controller.state.value.diagnosticNotice)
      controller.retryLastPreview()
      assertNull(controller.state.value.uiError)
    } finally {
      controller.release()
    }
  }

  @Test
  fun `retryPreviewPlayback revalidates orphaned tracks clamps overlong clips and clears status errors`() {
    val tempRoot = Files.createTempDirectory("retry_revalidate_").toFile()
    try {
      val mediaDir = File(tempRoot, "media").apply { mkdirs() }
      val realFile = File(mediaDir, "real_clip.mp4").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
      val asset =
        MediaAsset(
          assetId = "asset_real",
          type = MediaType.VIDEO,
          displayName = "real_clip.mp4",
          relativePath = "media/real_clip.mp4",
          proxyRelativePath = "proxies/missing_proxy.mp4",
          fingerprint = MediaFingerprint(byteSize = realFile.length(), durationMs = 2_000L, partialSha256 = "abc", mimeType = "video/mp4"),
        )
      val overlongOrphanClip =
        TimelineClip(
          clipId = "clip_real",
          trackId = "missing_track",
          assetId = asset.assetId,
          kind = ClipKind.VIDEO,
          label = "Real Clip",
          timelineStartMs = 0L,
          timelineEndMs = 6_000L,
          sourceInMs = 0L,
          sourceOutMs = 6_000L,
          speed = 1f,
          videoConfig = VideoClipConfig(),
        )
      val repo = ProjectRepository(File(tempRoot, "projects"))
      val doc =
        TimelineSkeletonViewModel.createInitialProjectDocument().copy(
          projectId = "proj_retry",
          assets = listOf(asset),
          timeline =
            TimelineState(
              tracks = listOf(Track(trackId = "t_vid", name = "V1", type = TrackType.VIDEO, order = 0)),
              clips = listOf(overlongOrphanClip),
            ),
        )
      runBlocking { repo.saveProject(doc) }

      val vm = TimelineSkeletonViewModel(projectRepository = repo, projectRootDir = tempRoot)
      vm.openRecentProject("proj_retry")
      val deadline = System.currentTimeMillis() + 5_000L
      while (vm.uiState.value.assets.none { it.assetId == asset.assetId } && System.currentTimeMillis() < deadline) {
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(20L)
      }
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

      vm.retryPreviewPlayback()
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

      val revalidatedClip = vm.uiState.value.timeline.clips.first { it.clipId == "clip_real" }
      assertEquals("t_vid", revalidatedClip.trackId)
      assertTrue("Expected clip sourceOutMs clamped to <= 2000ms (was ${revalidatedClip.sourceOutMs})", revalidatedClip.sourceOutMs <= 2_000L)
      assertTrue("Expected clip timelineEndMs clamped to <= 2000ms (was ${revalidatedClip.timelineEndMs})", revalidatedClip.timelineEndMs <= 2_000L)
      assertNull(vm.uiState.value.assets.first { it.assetId == asset.assetId }.proxyRelativePath)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `clearTemporaryCache protects active and saved project media files while deleting unreferenced stale cache`() {
    val tempRoot = Files.createTempDirectory("cache_protect_").toFile()
    try {
      val mediaDir = File(tempRoot, "media").apply { mkdirs() }
      val tempMediaDir = File(tempRoot, "temp_media").apply { mkdirs() }
      val protectedMedia = File(mediaDir, "clip_v1.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
      val protectedTempMedia = File(tempMediaDir, "imported_temp.mp4").apply { writeBytes(byteArrayOf(4, 5, 6)) }
      val staleUnreferencedTemp = File(tempMediaDir, "orphan_cache.mp4").apply { writeBytes(byteArrayOf(7, 8, 9)) }

      val protectedAsset =
        MediaAsset(
          assetId = "asset_temp_keep",
          type = MediaType.VIDEO,
          displayName = "imported_temp.mp4",
          relativePath = "temp_media/imported_temp.mp4",
          fingerprint = MediaFingerprint(byteSize = 3L, durationMs = 2_000L, partialSha256 = "h1", mimeType = "video/mp4"),
        )
      val savedAsset =
        MediaAsset(
          assetId = "asset_saved_keep",
          type = MediaType.VIDEO,
          displayName = "clip_v1.mp4",
          relativePath = "media/clip_v1.mp4",
          fingerprint = MediaFingerprint(byteSize = 3L, durationMs = 2_000L, partialSha256 = "h2", mimeType = "video/mp4"),
        )
      val repo = ProjectRepository(File(tempRoot, "projects"))
      val doc =
        TimelineSkeletonViewModel.createInitialProjectDocument().copy(
          projectId = "proj_keep",
          assets = listOf(protectedAsset, savedAsset),
        )
      runBlocking { repo.saveProject(doc) }

      val cacheManager =
        TempCacheStorageManager(
          cacheRootDir = tempRoot,
          projectsRootDir = File(tempRoot, "projects"),
        )
      val vm =
        TimelineSkeletonViewModel(
          projectRepository = repo,
          tempCacheStorageManager = cacheManager,
          projectRootDir = tempRoot,
        )
      vm.openRecentProject("proj_keep")
      val deadline = System.currentTimeMillis() + 5_000L
      while (vm.uiState.value.assets.none { it.assetId == protectedAsset.assetId } && System.currentTimeMillis() < deadline) {
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(20L)
      }
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

      vm.clearTemporaryCache()
      val clearDeadline = System.currentTimeMillis() + 5_000L
      while ((vm.uiState.value.isClearingCache || staleUnreferencedTemp.exists()) && System.currentTimeMillis() < clearDeadline) {
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(20L)
      }
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

      assertTrue("Protected media file must survive cache clear", protectedMedia.exists())
      assertTrue("Referenced temp_media asset must survive cache clear", protectedTempMedia.exists())
      assertFalse("Unreferenced stale temp file should be cleaned up", staleUnreferencedTemp.exists())
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `trim clamps to real asset duration and drag move avoids mid-drag overlap jumps until drop`() {
    val tempRoot = Files.createTempDirectory("drag_trim_").toFile()
    try {
      val vm = TimelineSkeletonViewModel(projectRootDir = tempRoot)

      // Test bounded trim clamp against real asset duration
      val shortClip = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }
      val maxBound = vm.maxSourceDurationForClip(shortClip)
      vm.trimSelectedClipEdge(clipId = shortClip.clipId, isStartEdge = false, rawTargetMs = 999_999L, fromDrag = false)
      val trimmed = vm.uiState.value.timeline.clips.first { it.clipId == shortClip.clipId }
      assertTrue("Trimmed sourceOutMs (${trimmed.sourceOutMs}) must stay <= real asset duration ($maxBound)", trimmed.sourceOutMs <= maxBound)

      // Test smooth drag move: mid-drag across clip_v2 does not jump past clip_v2; drop resolves overlap cleanly in 1 undo step
      val beforeHistorySize = vm.uiState.value.undoStepsCount
      vm.beginClipEditTransaction()
      // clip_v1 is 0..3000, clip_v2 is 3000..7000; drag clip_v1 partially over clip_v2 at 2500ms
      vm.moveClip(clipId = "clip_v1", rawTargetStartMs = 2_500L, targetTrackId = "t_vid", fromDrag = true)
      val midDragClip = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }
      assertEquals("During drag, clip start must remain smooth at desired position without jumping", 2_500L, midDragClip.timelineStartMs)
      assertEquals("During drag, undo stack must not receive intermediate entries", beforeHistorySize, vm.uiState.value.undoStepsCount)

      // Move past clip_v2 and release -> settles cleanly without overlap and pushes 1 undo entry
      vm.moveClip(clipId = "clip_v1", rawTargetStartMs = 7_500L, targetTrackId = "t_vid", fromDrag = true)
      vm.endClipEditTransaction()
      val settledClip = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v1" }
      val neighborClip = vm.uiState.value.timeline.clips.first { it.clipId == "clip_v2" }
      assertTrue(
        "On drop, overlap with clip_v2 should be resolved cleanly",
        settledClip.timelineEndMs <= neighborClip.timelineStartMs || settledClip.timelineStartMs >= neighborClip.timelineEndMs,
      )
      assertEquals("Drop must push exactly 1 undo entry", beforeHistorySize + 1, vm.uiState.value.undoStepsCount)

      // Test track reorder transaction commits 1 undo step on release
      val trackBefore = vm.uiState.value.timeline.tracksSorted().map { it.trackId }
      val undoBeforeReorder = vm.uiState.value.undoStepsCount
      vm.beginTrackReorder()
      vm.moveTrack(trackId = trackBefore.first(), toOrderIndex = 1, fromDrag = true)
      assertEquals(undoBeforeReorder, vm.uiState.value.undoStepsCount)
      vm.endTrackReorder()
      val trackAfter = vm.uiState.value.timeline.tracksSorted().map { it.trackId }
      assertNotEquals(trackBefore, trackAfter)
      assertEquals(undoBeforeReorder + 1, vm.uiState.value.undoStepsCount)
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `engine moveClip supports resolveOverlaps false for smooth drag preview`() {
    val engine = TimelineEngine()
    val state =
      TimelineState(
        tracks = listOf(Track(trackId = "t1", name = "V1", type = TrackType.VIDEO, order = 0)),
        clips =
          listOf(
            TimelineClip(
              clipId = "c1",
              trackId = "t1",
              kind = ClipKind.VIDEO,
              label = "Clip 1",
              timelineStartMs = 0L,
              timelineEndMs = 2_000L,
              sourceInMs = 0L,
              sourceOutMs = 2_000L,
              assetId = "a1",
            ),
            TimelineClip(
              clipId = "c2",
              trackId = "t1",
              kind = ClipKind.VIDEO,
              label = "Clip 2",
              timelineStartMs = 2_000L,
              timelineEndMs = 4_000L,
              sourceInMs = 0L,
              sourceOutMs = 2_000L,
              assetId = "a2",
            ),
          ),
      )

    val previewMove = engine.moveClip(state, "c1", 1_500L, resolveOverlaps = false)
    assertTrue(previewMove is com.example.core.timeline.TimelineOperationResult.Success)
    val movedPreview = (previewMove as com.example.core.timeline.TimelineOperationResult.Success).newState.clips.first { it.clipId == "c1" }
    assertEquals(1_500L, movedPreview.timelineStartMs)
  }
}
