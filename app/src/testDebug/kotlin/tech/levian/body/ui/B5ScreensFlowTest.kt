package tech.levian.body.ui

import android.content.Context
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tech.levian.body.contract.*
import tech.levian.body.model.*
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp
import tech.levian.body.ui.BundledCatalogHelper.withRealBundledMedia
import tech.levian.body.ui.backup.BackupScreen
import tech.levian.body.ui.format.messageRes
import tech.levian.body.ui.theme.BadansaziTheme
import tech.levian.body.ui.updates.UpdateScreen

/**
 * Functional Compose UI tests for B5:
 * - Exercise detail page (animation, cues, media source, YouTube, set history)
 * - Session history -> details -> exercise page -> back navigation
 * - Back during active session returns Home without losing the running session
 * - Settings (sound/vibration via RestAlerts, dumbbell mode, training style, schedule)
 * - Backup & Restore (password twice + warning, inspect counts/date, confirm restore, reminderDue, all BackupFailure)
 * - Updates (every UpdateCheck & DownloadResult + all UpdateFailure)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class B5ScreensFlowTest {
    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2026-12-10T18:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    @Test fun skipPhotoFromPreview() = skipPhoto(null)
    @Test fun skipPhotoWithCamera() = skipPhoto(true)
    @Test fun skipPhotoWhenDenied() = skipPhoto(false)

    private fun skipPhoto(permission: Boolean?) {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, initialCameraPermissionGranted = permission,
                cameraPreviewOverride = { _, _ -> })
        }
        compose.onNodeWithTag("home_preview_button").performClick()
        if (permission != null) compose.onNodeWithTag("preview_start_button").performClick()
        compose.onNodeWithText("این بار بدون عکس").assertIsDisplayed().performClick()
        compose.onNodeWithTag("active_session_screen").assertIsDisplayed()
        assertTrue(runBlocking { container.photos.photos.first().isEmpty() })
    }

    @Test fun savedPhotoSurvivesRestorationAtSameDayConfirmation() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        runBlocking {
            container.session.start(SessionVariant.SHORT, emptyMap())
            container.session.finish()
        }
        val state = androidx.compose.ui.test.junit4.StateRestorationTester(compose)
        state.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, initialCameraPermissionGranted = true,
                cameraPreviewOverride = { _, capture -> capture { it(byteArrayOf(-1, -40, -1, -39)) } })
        }
        compose.onNodeWithTag("home_preview_button").performClick()
        compose.onNodeWithTag("preview_start_button").performClick()
        compose.onNodeWithTag("camera_timer_0").performScrollTo().performClick()
        compose.onNodeWithTag("camera_capture_button").performClick()
        compose.onNodeWithTag("photo_review_save_button").performClick()
        compose.onNodeWithTag("confirm_second_session").assertIsDisplayed()
        state.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("confirm_second_session").performClick()
        compose.onNodeWithTag("active_session_screen").assertIsDisplayed()
        assertEquals(1, runBlocking { container.photos.photos.first().size })
    }

    @Test fun exerciseDetailShowsAnimationCuesMediaSourceAndHistory() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false, zoneId = ZoneOffset.UTC)
        }
        compose.onNodeWithTag("home_preview_button").performClick()
        compose.waitForIdle()

        // Tap first exercise in preview -> ExerciseDetailScreen
        compose.onNodeWithTag("preview_exercise_barbell_bench_press").performScrollTo().performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("exercise_media_animated", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNodeWithTag("exercise_detail_screen").assertIsDisplayed()
        compose.onNodeWithTag("exercise_media_animated", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("exercise_cues_card").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("exercise_history_section").performScrollTo().assertIsDisplayed()

        // Back returns cleanly to preview
        compose.onNodeWithTag("exercise_detail_back").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("preview_screen").assertIsDisplayed()
    }

    @Test fun historyToSummaryToExerciseAndBackNavigationWorks() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        // One tap from Home -> History
        compose.onNodeWithTag("home_open_history").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("history_screen").assertIsDisplayed()

        // Open seeded session from history -> Summary
        val firstSessionId = runBlocking { container.history.sessions.first().first().id }
        compose.onNodeWithTag("history_session_$firstSessionId").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("summary_screen").assertIsDisplayed()

        // Tap an exercise inside summary -> ExerciseDetail
        val firstExId = runBlocking { container.history.sessions.first().first().records.first().exerciseId }
        compose.onNodeWithTag("summary_exercise_$firstExId").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("exercise_detail_screen").assertIsDisplayed()

        // Back -> Summary -> Back -> History -> Back -> Home
        compose.onNodeWithTag("exercise_detail_back").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("summary_screen").assertIsDisplayed()

        compose.onNodeWithTag("summary_home_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("history_screen").assertIsDisplayed()

        compose.onNodeWithTag("history_back_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("home_screen").assertIsDisplayed()
    }

    @Test fun backDuringActiveSessionReturnsHomeWithoutLosingSession() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        var backDispatcher: OnBackPressedDispatcher? = null
        compose.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            AppRoot(
                container,
                nowProvider = { fixedInstant },
                armingDelayMs = 0L,
                zoneId = ZoneOffset.UTC,
                initialCameraPermissionGranted = true,
                cameraPreviewOverride = { _, registerCapture ->
                    registerCapture { onBytes -> onBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())) }
                },
            )
        }

        // Start session via Preview -> the primary action offers a photo
        compose.onNodeWithTag("home_preview_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("preview_start_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("photo_camera_screen").assertIsDisplayed()
        compose.onNodeWithTag("photo_start_badge").assertIsDisplayed()
        assertNull(runBlocking { container.session.active.first() })

        // Back without photo returns to Preview and STILL does not start the workout
        compose.onNodeWithTag("photo_camera_back").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("preview_screen").assertIsDisplayed()
        assertNull(runBlocking { container.session.active.first() })

        // Take a start photo (instant timer -> capture -> save) -> starts workout!
        compose.onNodeWithTag("preview_start_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("camera_timer_0").performScrollTo().performClick()
        compose.onNodeWithTag("camera_capture_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("photo_review_save_button").performClick()
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("active_session_screen").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("active_session_screen").assertIsDisplayed()

        // Open exercise detail from active session, then press system Back -> still on Active
        compose.onNodeWithTag("exercise_title").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("exercise_detail_screen").assertIsDisplayed()

        compose.runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag("active_session_screen").assertIsDisplayed()

        // Press system Back on Active -> goes to Home, active session is STILL alive!
        compose.runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag("home_screen").assertIsDisplayed()
        compose.onNodeWithTag("resume_session_card").assertIsDisplayed()
        assertNotNull(runBlocking { container.session.active.first() })
    }

    @Test fun settingsTogglesSoundVibrationDumbbellModeAndTrainingStyle() {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val settingsFlow = MutableStateFlow(FeedbackSettings(sound = true, vibration = true))
        val fakeAlerts = object : RestAlerts {
            override val availability: Flow<RestAvailability> = flowOf(RestAvailability.AVAILABLE)
            override val settings: Flow<FeedbackSettings> = settingsFlow
            override fun setSound(enabled: Boolean) { settingsFlow.value = settingsFlow.value.copy(sound = enabled) }
            override fun setVibration(enabled: Boolean) { settingsFlow.value = settingsFlow.value.copy(vibration = enabled) }
            override fun enableNotifications() {}
        }
        val container = base.copy(restAlerts = fakeAlerts)

        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.onNodeWithTag("home_open_settings").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("settings_screen").assertIsDisplayed()

        // Toggle sound & vibration
        compose.onNodeWithTag("settings_sound_toggle").performScrollTo().performClick()
        compose.onNodeWithTag("settings_vibration_toggle").performScrollTo().performClick()
        compose.waitForIdle()
        assertFalse(settingsFlow.value.sound)
        assertFalse(settingsFlow.value.vibration)

        // Switch dumbbell mode to BOTH_HANDS & toggle bodyweight off (clusters are always off)
        compose.onNodeWithTag("settings_db_both_hands").performScrollTo().performClick()
        compose.onNodeWithTag("settings_bw_toggle").performScrollTo().performClick()
        compose.waitForIdle()

        val savedState = runBlocking { container.onboarding.state.first() }
        assertEquals(DumbbellEntryMode.BOTH_HANDS, savedState.gym?.dumbbellMode)
        assertEquals(false, savedState.style?.bodyweight)
        assertEquals(false, savedState.style?.clusters)
    }

    @Test fun backupExportValidatesMismatchThenExportsAndShowsCounts() {
        val exportedInfo = BackupInfo(
            createdAt = fixedInstant,
            sessionCount = 8,
            setCount = 142,
            photoCount = 0,
            schemaVersion = 2,
            appVersionCode = 1,
        )
        var capturedTarget: String? = null
        var capturedIncludePhotos: Boolean? = null
        val fakeBackup = object : BackupService {
            override val reminderDue: Flow<Boolean> = flowOf(true)
            override suspend fun export(target: String, password: CharArray, includePhotos: Boolean): BackupResult {
                capturedTarget = target
                capturedIncludePhotos = includePhotos
                return BackupResult.Exported(exportedInfo)
            }
            override suspend fun inspect(source: String, password: CharArray) = InspectResult.Failed(BackupFailure.UNAVAILABLE)
            override suspend fun restore(source: String, password: CharArray) = RestoreResult.Failed(BackupFailure.UNAVAILABLE)
        }

        compose.setContent {
            BadansaziTheme {
                BackupScreen(
                    backup = fakeBackup,
                    onBack = {},
                    zoneId = ZoneOffset.UTC,
                    onRequestCreateDocument = { cb -> cb("content://test/badansazi.bsbak") },
                )
            }
        }

        compose.onNodeWithTag("backup_reminder_banner").assertIsDisplayed()
        compose.onNodeWithTag("backup_password_warning").assertIsDisplayed()

        // Mismatch rejected before picker
        compose.onNodeWithTag("backup_export_password_1").performScrollTo().performTextInput("secret123")
        compose.onNodeWithTag("backup_export_password_2").performScrollTo().performTextInput("different")
        compose.onNodeWithTag("backup_export_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("backup_export_error").assertIsDisplayed()
        assertNull(capturedTarget)

        compose.onNodeWithTag("backup_include_photos_toggle").performScrollTo().performClick()
        // Matching passwords export cleanly
        compose.onNodeWithTag("backup_export_password_2").performScrollTo().performTextClearance()
        compose.onNodeWithTag("backup_export_password_2").performTextInput("secret123")
        compose.onNodeWithTag("backup_export_button").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals("content://test/badansazi.bsbak", capturedTarget)
        assertEquals(false, capturedIncludePhotos)
        compose.onNodeWithTag("backup_export_success").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("این پشتیبان شامل عکس‌های پیشرفت نیست.").assertExists()
        compose.onNodeWithText("۱۴۲ ست", substring = true).assertIsDisplayed()
    }

    @Test fun backupRestoreRequiresInspectPreviewThenConfirmsAndHandlesFailures() {
        val previewInfo = BackupInfo(
            createdAt = fixedInstant,
            sessionCount = 5,
            setCount = 96,
            photoCount = 0,
            photosIncluded = false,
            schemaVersion = 2,
            appVersionCode = 1,
        )
        var inspected = false
        var restored = false
        val fakeBackup = object : BackupService {
            override suspend fun export(target: String, password: CharArray, includePhotos: Boolean) =
                BackupResult.Failed(BackupFailure.UNAVAILABLE)
            override suspend fun inspect(source: String, password: CharArray): InspectResult {
                return if (String(password) == "good-pass") {
                    inspected = true
                    InspectResult.Valid(previewInfo)
                } else {
                    InspectResult.Failed(BackupFailure.WRONG_PASSWORD)
                }
            }
            override suspend fun restore(source: String, password: CharArray): RestoreResult {
                if (!inspected) return RestoreResult.Failed(BackupFailure.PREVIEW_REQUIRED)
                restored = true
                return RestoreResult.Restored(previewInfo)
            }
        }

        compose.setContent {
            BadansaziTheme {
                BackupScreen(
                    backup = fakeBackup,
                    onBack = {},
                    zoneId = ZoneOffset.UTC,
                    onRequestOpenDocument = { cb -> cb("content://test/existing.bsbak") },
                )
            }
        }

        // Pick file & wrong password -> WRONG_PASSWORD error, no confirm restore button
        compose.onNodeWithTag("backup_pick_file_button").performScrollTo().performClick()
        compose.onNodeWithTag("backup_restore_password").performScrollTo().performTextInput("wrong")
        compose.onNodeWithTag("backup_inspect_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("backup_restore_error").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("backup_confirm_restore_button").assertDoesNotExist()
        assertFalse(restored)

        // Correct password -> inspect preview with counts & date -> confirm restore
        compose.onNodeWithTag("backup_restore_password").performScrollTo().performTextClearance()
        compose.onNodeWithTag("backup_restore_password").performTextInput("good-pass")
        compose.onNodeWithTag("backup_inspect_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("backup_inspect_preview").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("عکس‌های پیشرفت فعلی", substring = true).assertExists()
        compose.onNodeWithText("۹۶", substring = true).assertIsDisplayed()

        compose.onNodeWithTag("backup_confirm_restore_button").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(restored)
        compose.onNodeWithTag("backup_restore_success").performScrollTo().assertIsDisplayed()

        // Verify all 8 BackupFailure values map to non-blank Persian strings
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        for (failure in BackupFailure.entries) {
            assertTrue("Missing Persian string for $failure", ctx.getString(failure.messageRes()).isNotBlank())
        }
    }

    @Test fun updateScreenRendersEveryCheckDownloadAndInstallerStateWithA7Contract() {
        val sampleInfo = UpdateInfo(
            versionCode = 3,
            versionName = "0.3",
            apkUrl = "https://body.levian.tech/badansazi-0.3.apk",
            sha256 = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
            sizeBytes = 14L * 1024 * 1024,
            minSdk = 26,
            notesFa = "بهبود تایمر استراحت و افزودن انیمیشن‌های جدید",
            releasedAt = fixedInstant,
        )
        val autoChecksFlow = MutableStateFlow(true)
        val latestCheckFlow = MutableStateFlow<UpdateCheck?>(null)
        var nextCheck: UpdateCheck = UpdateCheck.UpToDate
        var nextDownload: DownloadResult = DownloadResult.HashMismatch
        var nextInstaller: InstallerResult = InstallerResult.PERMISSION_REQUIRED
        var currentPermission: InstallPermission = InstallPermission.REQUIRED
        var openSettingsCalls = 0
        var permissionReads = 0

        val fakeUpdates = object : UpdateService {
            override val automaticChecks: Flow<Boolean> = autoChecksFlow
            override suspend fun setAutomaticChecks(enabled: Boolean) { autoChecksFlow.value = enabled }
            override val latestCheck: Flow<UpdateCheck?> = latestCheckFlow
            override fun installPermission(): InstallPermission {
                permissionReads++
                return currentPermission
            }
            override fun openInstallSettings(): Boolean {
                openSettingsCalls++
                return true
            }
            override suspend fun install(info: UpdateInfo): InstallerResult = nextInstaller
            override suspend fun check(): UpdateCheck = nextCheck.also { latestCheckFlow.value = it }
            override suspend fun download(info: UpdateInfo): DownloadResult = nextDownload
        }

        val lifecycleOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
            override val lifecycle: Lifecycle get() = registry
        }

        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                BadansaziTheme {
                    UpdateScreen(updates = fakeUpdates, onBack = {}, zoneId = ZoneOffset.UTC)
                }
            }
        }

        // Toggle automaticChecks switch
        compose.onNodeWithTag("update_auto_check_toggle").performClick()
        compose.waitForIdle()
        assertFalse(autoChecksFlow.value)

        // 1. UpToDate
        compose.onNodeWithTag("update_check_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("update_status_uptodate").assertIsDisplayed()

        // 2. Offline
        nextCheck = UpdateCheck.Offline
        compose.onNodeWithTag("update_check_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("update_status_offline").assertIsDisplayed()

        // 3. Check Failed (new INCOMPATIBLE_SDK failure)
        nextCheck = UpdateCheck.Failed(UpdateFailure.INCOMPATIBLE_SDK)
        compose.onNodeWithTag("update_check_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("update_status_failed").assertIsDisplayed()

        // 4. Available -> no SHA-256 hash exposed -> HashMismatch -> Failed -> Verified (no file path exposed)
        nextCheck = UpdateCheck.Available(sampleInfo)
        compose.onNodeWithTag("update_check_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("update_status_available").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("abcdef01", substring = true).assertDoesNotExist()

        compose.onNodeWithTag("update_download_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("update_download_hash_mismatch").performScrollTo().assertIsDisplayed()

        nextDownload = DownloadResult.Failed(UpdateFailure.INVALID_APK)
        compose.onNodeWithTag("update_download_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("update_download_failed").performScrollTo().assertIsDisplayed()

        nextDownload = DownloadResult.Verified("/cache/badansazi-0.3.apk")
        compose.onNodeWithTag("update_download_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("update_download_verified").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("/cache/badansazi-0.3.apk", substring = true).assertDoesNotExist()

        // Permission required -> openInstallSettings() -> ON_RESUME re-reads installPermission()
        compose.onNodeWithTag("update_permission_card").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("update_open_settings_button").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, openSettingsCalls)

        val readsBeforeResume = permissionReads
        currentPermission = InstallPermission.ALLOWED
        compose.runOnUiThread {
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        compose.waitForIdle()
        assertTrue("Expected installPermission() re-read on ON_RESUME", permissionReads > readsBeforeResume)
        compose.onNodeWithTag("update_permission_card").assertDoesNotExist()

        // Exercise every InstallerResult: PERMISSION_REQUIRED, UNAVAILABLE, OPENED, INVALID_APK
        nextInstaller = InstallerResult.PERMISSION_REQUIRED
        compose.onNodeWithTag("update_install_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("update_installer_result_PERMISSION_REQUIRED").performScrollTo().assertIsDisplayed()

        nextInstaller = InstallerResult.UNAVAILABLE
        compose.onNodeWithTag("update_install_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("update_installer_result_UNAVAILABLE").performScrollTo().assertIsDisplayed()

        nextInstaller = InstallerResult.OPENED
        compose.onNodeWithTag("update_install_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("update_installer_result_OPENED").performScrollTo().assertIsDisplayed()

        nextInstaller = InstallerResult.INVALID_APK
        compose.onNodeWithTag("update_install_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("update_installer_result_INVALID_APK").performScrollTo().assertIsDisplayed()

        // Verify all 8 UpdateFailure and 4 InstallerResult values map to non-blank Persian strings
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        for (failure in UpdateFailure.entries) {
            assertTrue("Missing Persian string for $failure", ctx.getString(failure.messageRes()).isNotBlank())
        }
        for (res in InstallerResult.entries) {
            assertTrue("Missing Persian string for $res", ctx.getString(res.messageRes()).isNotBlank())
        }
    }

    @Test fun homeShowsUpdateAvailableNoticeFromLatestCheckAndOpensUpdates() {
        val sampleInfo = UpdateInfo(
            versionCode = 3,
            versionName = "0.3",
            apkUrl = "https://body.levian.tech/badansazi-0.3.apk",
            sha256 = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
            sizeBytes = 14L * 1024 * 1024,
            minSdk = 26,
            notesFa = "تغییرات نسخه جدید",
            releasedAt = fixedInstant,
        )
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock)
        val container = base.copy(
            updates = object : UpdateService {
                override val latestCheck: Flow<UpdateCheck?> = flowOf(UpdateCheck.Available(sampleInfo))
                override suspend fun check() = UpdateCheck.Available(sampleInfo)
                override suspend fun download(info: UpdateInfo) = DownloadResult.Failed(UpdateFailure.UNAVAILABLE)
            },
        )
        compose.setContent {
            AppRoot(container, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.onNodeWithTag("home_update_notice_card").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("home_open_updates_from_notice").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("update_screen").assertIsDisplayed()
        compose.onNodeWithTag("update_status_available").performScrollTo().assertIsDisplayed()
    }
}
