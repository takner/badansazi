package tech.levian.body.ui

import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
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
import tech.levian.body.ui.exercise.ExerciseDetailScreen
import tech.levian.body.ui.theme.BadansaziTheme
import tech.levian.body.ui.updates.UpdateScreen

/**
 * Roborazzi screenshot matrix for B5 screens (Light, Dark, 130% font scale at 360x800):
 * - Exercise detail with real bundled 448x328 (barbell_bench_press) & 384x412 (hanging_knee_raise) WebP animations
 * - Session history
 * - Settings (sound/vibration, preferences, backup reminder badge, theme note)
 * - Backup & Restore (reminderDue + non-recoverable warning + inspect preview)
 * - Updates (A7 contract: automaticChecks, Available, Verified + Install CTA, zero paths/hashes)
 * - Home with backup reminder + update available notice
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class B5ScreenshotsTest {
    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    private val fixedInstant = Instant.parse("2026-12-10T18:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    private val sampleUpdateInfo = UpdateInfo(
        versionCode = 3,
        versionName = "0.3",
        apkUrl = "https://body.levian.tech/badansazi-0.3.apk",
        sha256 = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
        sizeBytes = 14L * 1024 * 1024,
        minSdk = 26,
        notesFa = "بهبود تایمر استراحت و افزودن انیمیشن‌های جدید",
        releasedAt = fixedInstant,
    )

    private val fakeAlerts = object : RestAlerts {
        override val availability: Flow<RestAvailability> = flowOf(RestAvailability.AVAILABLE)
        override val settings: Flow<FeedbackSettings> = flowOf(FeedbackSettings(sound = true, vibration = true))
        override fun setSound(enabled: Boolean) {}
        override fun setVibration(enabled: Boolean) {}
        override fun enableNotifications() {}
    }

    private fun containerWithRealMediaAndNotices(): AppContainer {
        val base = fakeApp(FakeScenario.UPPER_A, fixedClock).withRealBundledMedia(fixedClock)
        return base.copy(
            backup = object : BackupService by base.backup {
                override val reminderDue: Flow<Boolean> = flowOf(true)
            },
            updates = object : UpdateService {
                override val automaticChecks: Flow<Boolean> = flowOf(true)
                override val latestCheck: Flow<UpdateCheck?> = flowOf(UpdateCheck.Available(sampleUpdateInfo))
                override fun installPermission() = InstallPermission.ALLOWED
                override suspend fun check() = UpdateCheck.Available(sampleUpdateInfo)
                override suspend fun download(info: UpdateInfo) = DownloadResult.Verified("/cache/badansazi-0.3.apk")
                override suspend fun install(info: UpdateInfo) = InstallerResult.OPENED
            },
            restAlerts = fakeAlerts,
        )
    }

    private fun awaitRealMedia() {
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithTag("exercise_media_animated", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
    }

    // --- Real bundled 448x328 barbell_bench_press.webp ---
    @Test fun exerciseDetailLight360() {
        val container = containerWithRealMediaAndNotices()
        compose.setContent {
            AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false, zoneId = ZoneOffset.UTC)
        }
        compose.onNodeWithTag("home_preview_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("preview_exercise_barbell_bench_press").performScrollTo().performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-exercise-detail-light-360x800.png")
    }

    @Test fun exerciseDetailDark360() {
        val container = containerWithRealMediaAndNotices()
        compose.setContent {
            AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L, reduceMotion = false, zoneId = ZoneOffset.UTC)
        }
        compose.onNodeWithTag("home_preview_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("preview_exercise_barbell_bench_press").performScrollTo().performClick()
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-exercise-detail-dark-360x800.png")
    }

    // --- Real bundled 384x412 hanging_knee_raise.webp (tall aspect ratio check) ---
    @Test fun exerciseDetailTallLight360() {
        val realCatalog = BundledCatalogHelper.realCatalog(fixedClock)
        val exercise = requireNotNull(realCatalog.exercise("hanging_knee_raise"))
        val media = realCatalog.media("hanging_knee_raise")
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                ExerciseDetailScreen(
                    exercise = exercise,
                    media = media,
                    history = emptyList(),
                    equipment = emptyList(),
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    onBack = {},
                    reduceMotion = false,
                    zoneId = ZoneOffset.UTC,
                )
            }
        }
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-exercise-detail-tall-light-360x800.png")
    }

    @Test fun exerciseDetailTallDark360() {
        val realCatalog = BundledCatalogHelper.realCatalog(fixedClock)
        val exercise = requireNotNull(realCatalog.exercise("hanging_knee_raise"))
        val media = realCatalog.media("hanging_knee_raise")
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                ExerciseDetailScreen(
                    exercise = exercise,
                    media = media,
                    history = emptyList(),
                    equipment = emptyList(),
                    dumbbellMode = DumbbellEntryMode.PER_HAND,
                    onBack = {},
                    reduceMotion = false,
                    zoneId = ZoneOffset.UTC,
                )
            }
        }
        awaitRealMedia()
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-exercise-detail-tall-dark-360x800.png")
    }

    @Test fun historyLight360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        compose.setContent {
            AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.onNodeWithTag("home_open_history").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-history-light-360x800.png")
    }

    @Test fun historyDark360() {
        val container = fakeApp(FakeScenario.UPPER_A, fixedClock)
        compose.setContent {
            AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.onNodeWithTag("home_open_history").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-history-dark-360x800.png")
    }

    @Test fun settingsLight360() {
        val container = containerWithRealMediaAndNotices()
        compose.setContent {
            AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.onNodeWithTag("home_open_settings").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-settings-light-360x800.png")
    }

    @Test fun settingsDark360() {
        val container = containerWithRealMediaAndNotices()
        compose.setContent {
            AppRoot(container, darkTheme = true, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.onNodeWithTag("home_open_settings").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-settings-dark-360x800.png")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun settingsLight130() {
        val container = containerWithRealMediaAndNotices()
        compose.setContent {
            AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.onNodeWithTag("home_open_settings").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-settings-light-130-360x800.png")
    }

    @Test fun backupLight360() {
        val info = BackupInfo(fixedInstant, sessionCount = 8, setCount = 142, photoCount = 0, schemaVersion = 2, appVersionCode = 1)
        val fakeBackup = object : BackupService {
            override val reminderDue: Flow<Boolean> = flowOf(true)
            override suspend fun export(target: String, password: CharArray, includePhotos: Boolean) = BackupResult.Exported(info)
            override suspend fun inspect(source: String, password: CharArray) = InspectResult.Valid(info)
            override suspend fun restore(source: String, password: CharArray) = RestoreResult.Restored(info)
        }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                BackupScreen(backup = fakeBackup, onBack = {}, zoneId = ZoneOffset.UTC)
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-backup-light-360x800.png")
    }

    @Test fun backupInspectPreviewDark360() {
        val info = BackupInfo(fixedInstant, sessionCount = 8, setCount = 142, photoCount = 2, schemaVersion = 2, appVersionCode = 1)
        val fakeBackup = object : BackupService {
            override val reminderDue: Flow<Boolean> = flowOf(false)
            override suspend fun export(target: String, password: CharArray, includePhotos: Boolean) = BackupResult.Exported(info)
            override suspend fun inspect(source: String, password: CharArray) = InspectResult.Valid(info)
            override suspend fun restore(source: String, password: CharArray) = RestoreResult.Restored(info)
        }
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                BackupScreen(
                    backup = fakeBackup,
                    onBack = {},
                    zoneId = ZoneOffset.UTC,
                    onRequestOpenDocument = { cb -> cb("content://test/badansazi.bsbak") },
                )
            }
        }
        compose.onNodeWithTag("backup_pick_file_button").performScrollTo().performClick()
        compose.onNodeWithTag("backup_restore_password").performScrollTo().performTextInput("demo")
        compose.onNodeWithTag("backup_inspect_button").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("backup_confirm_restore_button").performScrollTo()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-backup-inspect-dark-360x800.png")
    }

    @Test fun updateAvailableLight360() {
        val fakeUpdates = object : UpdateService {
            override val automaticChecks: Flow<Boolean> = flowOf(true)
            override val latestCheck: Flow<UpdateCheck?> = flowOf(UpdateCheck.Available(sampleUpdateInfo))
            override fun installPermission() = InstallPermission.ALLOWED
            override suspend fun check() = UpdateCheck.Available(sampleUpdateInfo)
            override suspend fun download(info: UpdateInfo) = DownloadResult.Verified("/cache/badansazi-0.3.apk")
            override suspend fun install(info: UpdateInfo) = InstallerResult.OPENED
        }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                UpdateScreen(
                    updates = fakeUpdates,
                    onBack = {},
                    zoneId = ZoneOffset.UTC,
                )
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-update-available-light-360x800.png")
    }

    @Test fun updateVerifiedDark360() {
        val fakeUpdates = object : UpdateService {
            override val automaticChecks: Flow<Boolean> = flowOf(true)
            override val latestCheck: Flow<UpdateCheck?> = flowOf(UpdateCheck.Available(sampleUpdateInfo))
            override fun installPermission() = InstallPermission.REQUIRED
            override suspend fun check() = UpdateCheck.Available(sampleUpdateInfo)
            override suspend fun download(info: UpdateInfo) = DownloadResult.Verified("/cache/badansazi-0.3.apk")
            override suspend fun install(info: UpdateInfo) = InstallerResult.PERMISSION_REQUIRED
        }
        compose.setContent {
            BadansaziTheme(darkTheme = true) {
                UpdateScreen(
                    updates = fakeUpdates,
                    onBack = {},
                    zoneId = ZoneOffset.UTC,
                    initialDownload = DownloadResult.Verified("/cache/badansazi-0.3.apk"),
                )
            }
        }
        compose.onNodeWithTag("update_install_button").performScrollTo()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-update-verified-dark-360x800.png")
    }

    @Test fun homeWithBackupReminderLight360() {
        val container = containerWithRealMediaAndNotices()
        compose.setContent {
            AppRoot(container, darkTheme = false, nowProvider = { fixedInstant }, armingDelayMs = 0L, zoneId = ZoneOffset.UTC)
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/b5-home-reminder-light-360x800.png")
    }
}
