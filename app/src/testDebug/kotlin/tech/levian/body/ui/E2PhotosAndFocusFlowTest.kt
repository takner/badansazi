package tech.levian.body.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.model.*
import tech.levian.body.platform.MainActivity
import tech.levian.body.platform.OfflineGymApplication
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp
import tech.levian.body.ui.photos.*
import tech.levian.body.ui.session.SessionSummaryScreen
import tech.levian.body.ui.theme.BadansaziTheme

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class E2PhotosAndFocusFlowTest {

    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2025-06-10T10:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    private fun makeAsymmetricJpeg(width: Int = 400, height: Int = 300): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint()
        paint.color = AndroidColor.RED
        canvas.drawRect(0f, 0f, width / 2f, height.toFloat(), paint)
        paint.color = AndroidColor.BLUE
        canvas.drawRect(width / 2f, 0f, width.toFloat(), height.toFloat(), paint)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
        bmp.recycle()
        return out.toByteArray()
    }

    @Test
    fun normalizeCapturedPhotoMatches3to4CropAndFrontCameraMirroring() {
        val raw = makeAsymmetricJpeg(400, 300)

        // Front camera: mirrored horizontally + 3:4 center crop
        val frontBytes = requireNotNull(
            normalizeCapturedPhoto(raw, rotationDegrees = 0, mirrorHorizontally = true),
        )
        val frontBmp = requireNotNull(BitmapFactory.decodeByteArray(frontBytes, 0, frontBytes.size))
        assertEquals(3f / 4f, frontBmp.width.toFloat() / frontBmp.height.toFloat(), 0.02f)
        // Original left=RED, right=BLUE -> mirrored left should now be BLUE-ish, right RED-ish
        val leftPixelFront = frontBmp.getPixel(frontBmp.width / 4, frontBmp.height / 2)
        val rightPixelFront = frontBmp.getPixel((frontBmp.width * 3) / 4, frontBmp.height / 2)
        assertTrue(AndroidColor.blue(leftPixelFront) > AndroidColor.red(leftPixelFront))
        assertTrue(AndroidColor.red(rightPixelFront) > AndroidColor.blue(rightPixelFront))
        frontBmp.recycle()

        // Back camera: NOT mirrored + 3:4 center crop
        val backBytes = requireNotNull(
            normalizeCapturedPhoto(raw, rotationDegrees = 0, mirrorHorizontally = false),
        )
        val backBmp = requireNotNull(BitmapFactory.decodeByteArray(backBytes, 0, backBytes.size))
        assertEquals(3f / 4f, backBmp.width.toFloat() / backBmp.height.toFloat(), 0.02f)
        val leftPixelBack = backBmp.getPixel(backBmp.width / 4, backBmp.height / 2)
        val rightPixelBack = backBmp.getPixel((backBmp.width * 3) / 4, backBmp.height / 2)
        assertTrue(AndroidColor.red(leftPixelBack) > AndroidColor.blue(leftPixelBack))
        assertTrue(AndroidColor.blue(rightPixelBack) > AndroidColor.red(rightPixelBack))
        backBmp.recycle()
    }

    @Test
    fun cameraFirstPhotoGuideTimerReviewRetakeAndSaveRetry() {
        val app = fakeApp(FakeScenario.PROGRESS_SAVE_FAILURE, fixedClock)
        val syntheticJpeg = makeAsymmetricJpeg(300, 400)
        var savedCalled = false
        var seenFront = true

        compose.setContent {
            BadansaziTheme {
                PhotoCameraScreen(
                    photoRepository = app.photos,
                    existingPhotos = emptyList(),
                    sessionId = 42L,
                    today = java.time.LocalDate.now(fixedClock),
                    zoneId = fixedClock.zone,
                    onSaved = { savedCalled = true },
                    onBack = {},
                    initialPermissionGranted = true,
                    countdownTickMs = 5L,
                    cameraPreviewOverride = { isFront, registerCapture ->
                        seenFront = isFront
                        registerCapture { cb -> cb(syntheticJpeg) }
                        Box(Modifier.fillMaxSize().background(Color(0xFF20252C)))
                    },
                )
            }
        }
        compose.waitForIdle()

        // First photo shows fixed guide line, NOT ghost
        compose.onNodeWithTag("camera_first_guide_overlay").assertExists()
        compose.onNodeWithTag("camera_ghost_overlay").assertDoesNotExist()

        // Switch lens & pose
        compose.onNodeWithTag("photo_camera_switch_lens").performClick()
        compose.waitForIdle()
        assertFalse(seenFront)
        compose.onNodeWithTag("camera_pose_SIDE").performClick()

        // Capture with 3s timer (fast tick in test) -> lands on review screen
        compose.onNodeWithTag("camera_timer_3").performClick()
        compose.onNodeWithTag("camera_capture_button").performClick()
        compose.waitUntil(3_000L) {
            compose.onAllNodesWithTag("photo_review_view").fetchSemanticsNodes().isNotEmpty()
        }

        // Retake discards photo and returns to live view
        compose.onNodeWithTag("photo_review_retake_button").performClick()
        compose.onNodeWithTag("photo_camera_preview_frame").assertExists()

        // Instant capture -> Save (1st fails via PROGRESS_SAVE_FAILURE, retry succeeds)
        compose.onNodeWithTag("camera_timer_0").performClick()
        compose.onNodeWithTag("camera_capture_button").performClick()
        compose.waitUntil(3_000L) {
            compose.onAllNodesWithTag("photo_review_save_button").fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNodeWithTag("photo_review_save_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("photo_review_error").assertExists()
        assertFalse(savedCalled)

        // Retry save succeeds
        compose.onNodeWithTag("photo_review_save_button").performClick()
        compose.waitForIdle()
        assertFalse(savedCalled)
        compose.onNodeWithText("۲ از ۳").assertExists()
        val stored = runBlocking { app.photos.photos.first() }
        assertEquals(1, stored.size)
        assertEquals(PhotoPose.SIDE, stored.first().pose)
        assertEquals(42L, stored.first().sessionId)
        repeat(2) {
            compose.onNodeWithTag("camera_capture_button").performClick()
            compose.onNodeWithTag("photo_review_save_button").performClick()
            compose.waitForIdle()
        }
        assertTrue(savedCalled)
        assertEquals(PhotoPose.entries.toSet(), runBlocking { app.photos.photos.first() }.map { it.pose }.toSet())
    }

    @Test
    fun cameraShows30PercentGhostWhenPreviousPhotoExistsAndExplainsDeniedPermission() {
        val app = fakeApp(FakeScenario.FIRST_PHOTO, fixedClock)
        val existing = runBlocking { app.photos.photos.first() }
        var granted by mutableStateOf(true)
        var backPressed = false

        compose.setContent {
            BadansaziTheme {
                PhotoCameraScreen(
                    photoRepository = app.photos,
                    existingPhotos = existing,
                    today = java.time.LocalDate.now(fixedClock).plusDays(1),
                    zoneId = fixedClock.zone,
                    onSaved = {},
                    onBack = { backPressed = true },
                    initialPermissionGranted = granted,
                    cameraPreviewOverride = { _, registerCapture ->
                        registerCapture { it(null) }
                        Box(Modifier.fillMaxSize().background(Color(0xFF20252C)))
                    },
                )
            }
        }
        compose.waitUntil(3_000L) {
            compose.onAllNodesWithTag("camera_ghost_overlay").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("camera_ghost_percent_label").assertTextContains("۳۰٪", substring = true)

        // Switch to denied permission: calm explanation + back does not block training
        granted = false
        compose.waitForIdle()
        compose.onNodeWithTag("photo_permission_denied_view").assertExists()
        compose.onNodeWithTag("photo_permission_back_button").performClick()
        assertTrue(backPressed)
    }

    @Test
    fun postSessionPhotoOfferIsQuietAndSkippable() {
        val app = fakeApp(FakeScenario.GOAL_K, fixedClock)
        val goal = runBlocking { app.goals.goal.first() }
        val report = runBlocking { app.goals.report.first() }
        val summary = runBlocking { app.history.sessions.first().first() }
        var tookPhoto = false

        compose.setContent {
            BadansaziTheme {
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
                    onTakeSessionPhoto = { tookPhoto = true },
                    onBackHome = {},
                )
            }
        }
        compose.onNodeWithTag("summary_photo_offer_card").performScrollTo().assertExists()
        compose.onNodeWithTag("summary_photo_offer_skip_button").performScrollTo().performClick()
        compose.onNodeWithTag("summary_photo_offer_card").assertDoesNotExist()
        compose.onNodeWithTag("summary_goal_report_card").assertExists()
        assertFalse(tookPhoto)
    }

    @Test
    fun galleryDueComparisonManualCompareFocusChoiceAndDeletes() {
        val app = fakeApp(FakeScenario.DUE_COMPARISON, fixedClock)

        compose.setContent {
            AppRoot(dependencies = app, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()

        // Home shows 28-day comparison due badge -> open Gallery
        compose.onNodeWithTag("home_photo_due_badge").performScrollTo().assertExists()
        compose.onNodeWithTag("home_open_photos_gallery").performScrollTo().performClick()
        compose.onNodeWithTag("photo_gallery_screen").assertExists()
        compose.onNodeWithTag("photo_due_comparison_card").assertExists()

        compose.onNodeWithTag("photo_comparison_reminder").performScrollTo().performClick()
        compose.onNodeWithTag("photo_due_comparison_card").assertDoesNotExist()
        assertFalse(runBlocking { app.photos.comparisonReminderEnabled.first() })
        compose.onNodeWithTag("photo_comparison_reminder").performScrollTo().performClick()

        // Open 28-day comparison -> check honest statement & max-2 muscle focus
        compose.onNodeWithTag("photo_due_comparison_button").performScrollTo().performClick()
        compose.onNodeWithTag("photo_comparison_screen").assertExists()
        compose.onNodeWithTag("photo_focus_honest_statement")
            .performScrollTo()
            .assertTextContains("اپ عکس را تحلیل نمی‌کند؛ انتخاب با خودت است.", substring = true)

        compose.onNodeWithTag("focus_muscle_BACK").performScrollTo().performClick()
        compose.onNodeWithTag("focus_muscle_CHEST").performScrollTo().performClick()
        // 3rd muscle is refused and shows max-2 hint
        compose.onNodeWithTag("focus_muscle_QUADS").performScrollTo().performClick()
        compose.onNodeWithTag("photo_focus_max_two_hint").performScrollTo().assertExists()

        compose.onNodeWithTag("focus_muscle_save_button").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(setOf(Muscle.BACK, Muscle.CHEST), runBlocking { app.focus.focus.first() })

        // Back to Gallery -> delete one photo with confirmation, then delete all with confirmation
        compose.onNodeWithTag("photo_comparison_back").performClick()
        compose.onNodeWithTag("gallery_photo_open_3").performScrollTo().performClick()
        compose.onNodeWithTag("photo_detail_delete_button").performClick()
        compose.onNodeWithTag("photo_delete_one_confirm_button").performClick()
        compose.waitForIdle()
        assertEquals(3, runBlocking { app.photos.photos.first().size })

        compose.onNodeWithTag("photo_gallery_delete_all_button").performClick()
        compose.onNodeWithTag("photo_delete_all_confirm_button").performClick()
        compose.waitForIdle()
        assertTrue(runBlocking { app.photos.photos.first().isEmpty() })
        compose.onNodeWithTag("photo_gallery_empty").assertExists()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = OfflineGymApplication::class, sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class E2SecureWindowFlagTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun photoScreensSetAndClearFlagSecureOnActivityWindow() {
        val window = compose.activity.window
        compose.waitUntil(5_000L) {
            compose.onAllNodes(hasContentDescription("انتخاب وضعیت آزمایشی")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("انتخاب وضعیت آزمایشی").performClick()
        compose.onNodeWithText("زمان مقایسهٔ عکس‌ها").performScrollTo().performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("home_open_photos_gallery").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()

        // Home does NOT have FLAG_SECURE
        assertEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)

        // Open Photo Gallery -> FLAG_SECURE MUST be set
        compose.onNodeWithTag("home_open_photos_gallery").performScrollTo().performClick()
        compose.waitForIdle()
        assertNotEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)

        // Open Comparison from Gallery -> FLAG_SECURE MUST stay set
        compose.onNodeWithTag("photo_due_comparison_button").performScrollTo().performClick()
        compose.waitForIdle()
        assertNotEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)

        // Back to Gallery -> FLAG_SECURE MUST stay set
        compose.onNodeWithTag("photo_comparison_back").performClick()
        compose.waitForIdle()
        assertNotEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)

        // Back to Home -> FLAG_SECURE cleanly cleared
        compose.onNodeWithTag("photo_gallery_back").performClick()
        compose.waitForIdle()
        assertEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
    }
}
