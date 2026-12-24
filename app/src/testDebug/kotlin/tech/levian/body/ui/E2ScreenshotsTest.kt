package tech.levian.body.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.model.DumbbellEntryMode
import tech.levian.body.model.Muscle
import tech.levian.body.model.SaveResult
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp
import tech.levian.body.ui.photos.PhotoCameraScreen
import tech.levian.body.ui.photos.PhotoComparisonScreen
import tech.levian.body.ui.photos.PhotoGalleryScreen
import tech.levian.body.ui.session.SessionSummaryScreen
import tech.levian.body.ui.theme.BadansaziTheme

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class E2ScreenshotsTest {

    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2025-06-10T10:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    @Test @Config(fontScale = 1.3f)
    fun startPhotoWithoutPermission() = startCamera(false)

    @Test @Config(fontScale = 1.3f)
    fun startPhotoWithPermission() = startCamera(true)

    private fun startCamera(granted: Boolean) {
        val app = fakeApp(FakeScenario.UPPER_A, fixedClock)
        compose.setContent {
            AppRoot(app, darkTheme = granted, nowProvider = { fixedInstant },
                initialCameraPermissionGranted = granted,
                cameraPreviewOverride = { _, register ->
                    register { it(null) }
                    Box(Modifier.fillMaxSize().background(Color(0xFF232931)))
                })
        }
        compose.onNodeWithTag("home_preview_button").performClick()
        compose.onNodeWithTag("preview_start_button").performClick()
        compose.onNodeWithTag("camera_skip_photo").assertIsDisplayed()
        val mode = if (granted) "camera" else "denied"
        compose.onRoot().captureRoboImage("src/test/screenshots/start-photo-$mode-130.png")
    }

    @Test
    fun cameraFirstPhotoGuideLight() {
        val app = fakeApp(FakeScenario.NO_PHOTOS, fixedClock)
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                PhotoCameraScreen(
                    photoRepository = app.photos,
                    existingPhotos = emptyList(),
                    onSaved = {},
                    onBack = {},
                    initialPermissionGranted = true,
                    cameraPreviewOverride = { _, register ->
                        register { it(null) }
                        Box(Modifier.fillMaxSize().background(Color(0xFF232931)))
                    },
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e2-camera-first-guide-light-360x800.png")
    }

    @Test
    fun cameraGhostOverlayDark() {
        val app = fakeApp(FakeScenario.FIRST_PHOTO, fixedClock)
        val photos = runBlocking { app.photos.photos.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                PhotoCameraScreen(
                    photoRepository = app.photos,
                    existingPhotos = photos,
                    today = java.time.LocalDate.now(fixedClock).plusDays(1),
                    zoneId = fixedClock.zone,
                    onSaved = {},
                    onBack = {},
                    initialPermissionGranted = true,
                    cameraPreviewOverride = { _, register ->
                        register { it(null) }
                        Box(Modifier.fillMaxSize().background(Color(0xFF232931)))
                    },
                )
            }
        }
        compose.waitUntil(3_000L) {
            compose.onAllNodesWithTag("camera_ghost_overlay").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e2-camera-ghost-dark-360x800.png")
    }

    @Test
    fun cameraCountdownOverlayDark() {
        val app = fakeApp(FakeScenario.FIRST_PHOTO, fixedClock)
        val photos = runBlocking { app.photos.photos.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                PhotoCameraScreen(
                    photoRepository = app.photos,
                    existingPhotos = photos,
                    today = java.time.LocalDate.now(fixedClock).plusDays(1),
                    zoneId = fixedClock.zone,
                    onSaved = {},
                    onBack = {},
                    initialPermissionGranted = true,
                    countdownTickMs = 60_000L,
                    cameraPreviewOverride = { _, register ->
                        register { it(null) }
                        Box(Modifier.fillMaxSize().background(Color(0xFF232931)))
                    },
                )
            }
        }
        compose.waitUntil(3_000L) {
            compose.onAllNodesWithTag("camera_ghost_overlay").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("camera_timer_5").performClick()
        compose.onNodeWithTag("camera_capture_button").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e2-camera-countdown-dark-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun cameraPermissionDeniedLightLarge() {
        val app = fakeApp(FakeScenario.NO_PHOTOS, fixedClock)
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                PhotoCameraScreen(
                    photoRepository = app.photos,
                    existingPhotos = emptyList(),
                    onSaved = {},
                    onBack = {},
                    initialPermissionGranted = false,
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e2-camera-permission-denied-light-130-360x800.png")
    }

    @Test
    fun galleryDueComparisonLight() {
        val app = fakeApp(FakeScenario.DUE_COMPARISON, fixedClock)
        val photos = runBlocking { app.photos.photos.first() }
        val due = runBlocking { app.photos.comparison.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                PhotoGalleryScreen(
                    photoRepository = app.photos,
                    photos = photos,
                    dueComparison = due,
                    comparisonDays = 28,
                    zoneId = ZoneOffset.UTC,
                    onOpenCamera = {},
                    onOpenComparison = { _, _ -> },
                    onBack = {},
                )
            }
        }
        compose.waitUntil(3_000L) {
            compose.onAllNodesWithTag("gallery_photo_image_4", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithTag("gallery_photo_image_3", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e2-gallery-due-light-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun galleryDueComparisonDarkLarge() {
        val app = fakeApp(FakeScenario.DUE_COMPARISON, fixedClock)
        val photos = runBlocking { app.photos.photos.first() }
        val due = runBlocking { app.photos.comparison.first() }
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                PhotoGalleryScreen(
                    photoRepository = app.photos,
                    photos = photos,
                    dueComparison = due,
                    comparisonDays = 28,
                    zoneId = ZoneOffset.UTC,
                    onOpenCamera = {},
                    onOpenComparison = { _, _ -> },
                    onBack = {},
                )
            }
        }
        compose.waitUntil(3_000L) {
            compose.onAllNodesWithTag("gallery_photo_image_4", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithTag("gallery_photo_image_3", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e2-gallery-due-dark-130-360x800.png")
    }

    @Test
    fun comparisonAndFocusLight() {
        val app = fakeApp(FakeScenario.DUE_COMPARISON, fixedClock)
        val photos = runBlocking { app.photos.photos.first() }
        val due = runBlocking { requireNotNull(app.photos.comparison.first()) }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                PhotoComparisonScreen(
                    photoRepository = app.photos,
                    allPhotos = photos,
                    initialEarlierId = due.earlier.id,
                    initialLaterId = due.later.id,
                    savedFocus = setOf(Muscle.BACK, Muscle.CHEST),
                    zoneId = ZoneOffset.UTC,
                    onSaveFocus = { SaveResult.SAVED },
                    onBack = {},
                )
            }
        }
        compose.waitUntil(3_000L) {
            compose.onAllNodesWithTag("compare_photo_image_${due.earlier.id}").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithTag("compare_photo_image_${due.later.id}").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e2-comparison-focus-light-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun comparisonAndFocusDarkLarge() {
        val app = fakeApp(FakeScenario.DUE_COMPARISON, fixedClock)
        val photos = runBlocking { app.photos.photos.first() }
        val due = runBlocking { requireNotNull(app.photos.comparison.first()) }
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                PhotoComparisonScreen(
                    photoRepository = app.photos,
                    allPhotos = photos,
                    initialEarlierId = due.earlier.id,
                    initialLaterId = due.later.id,
                    savedFocus = setOf(Muscle.BACK),
                    zoneId = ZoneOffset.UTC,
                    onSaveFocus = { SaveResult.SAVED },
                    onBack = {},
                )
            }
        }
        compose.waitUntil(3_000L) {
            compose.onAllNodesWithTag("compare_photo_image_${due.earlier.id}").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithTag("compare_photo_image_${due.later.id}").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("photo_focus_honest_statement").performScrollTo()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e2-comparison-focus-dark-130-360x800.png")
    }

    @Test
    fun summaryWithPhotoOfferLight() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        val goal = runBlocking { app.goals.goal.first() }
        val report = runBlocking { app.goals.report.first() }
        val summary = runBlocking { app.history.sessions.first().first() }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                SessionSummaryScreen(
                    summary = summary,
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    exerciseLookup = app.catalog::exercise,
                    equipmentLookup = { null },
                    goal = goal,
                    goalReport = report,
                    showGoalReport = true,
                    showPhotoOffer = true,
                    zoneId = ZoneOffset.UTC,
                    onBackHome = {},
                )
            }
        }
        compose.onNodeWithTag("summary_photo_offer_card").performScrollTo()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/e2-summary-photo-offer-light-360x800.png")
    }
}
