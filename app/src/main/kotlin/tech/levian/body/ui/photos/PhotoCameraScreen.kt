package tech.levian.body.ui.photos

import java.time.LocalDate
import java.time.ZoneId
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Rational
import android.view.Surface as AndroidSurface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tech.levian.body.platform.SecurePhotoScreen
import tech.levian.body.R
import tech.levian.body.contract.PhotoRepository
import tech.levian.body.model.PhotoInfo
import tech.levian.body.model.PhotoPose
import tech.levian.body.model.SaveResult
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.formatPersianInt
import tech.levian.body.ui.format.labelRes
import tech.levian.body.ui.format.messageRes
import tech.levian.body.ui.theme.BadansaziThemeTokens

private val TIMER_OPTIONS_SECONDS = listOf(0, 3, 5, 10)

/**
 * In-app progress photo camera screen (PHO-01, PHO-02, PHO-03):
 * - FLAG_SECURE protected.
 * - Three poses (FRONT / SIDE / BACK) with previous photo ghost overlay (30% default, adjustable)
 *   or a fixed guide line for the first photo of that pose.
 * - 3 / 5 / 10 second timer (plus instant) with a large countdown readable from a distance.
 * - Front & back camera switch; saved photo matches preview crop and front-camera mirroring.
 * - Review screen with retake; writes strictly through [PhotoRepository.save] and nowhere else.
 * - Denied camera permission explains itself plainly and never blocks training.
 */
@Composable
fun PhotoCameraScreen(
    photoRepository: PhotoRepository,
    existingPhotos: List<PhotoInfo>,
    sessionId: Long? = null,
    initialPose: PhotoPose = PhotoPose.FRONT,
    today: LocalDate = LocalDate.now(),
    zoneId: ZoneId = ZoneId.systemDefault(),
    onSaved: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSkipStartPhoto: (() -> Unit)? = null,
    initialPermissionGranted: Boolean? = null,
    countdownTickMs: Long = 1000L,
    cameraPreviewOverride: (@Composable (
        isFrontCamera: Boolean,
        registerCapture: (((ByteArray?) -> Unit) -> Unit) -> Unit,
    ) -> Unit)? = null,
) {
    SecurePhotoScreen()
    val forStart = onSkipStartPhoto != null

    val colors = BadansaziThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasPermission by remember(initialPermissionGranted) {
        mutableStateOf(
            initialPermissionGranted ?: (
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                ),
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        permissionRequested = true
    }

    LaunchedEffect(hasPermission, initialPermissionGranted) {
        if (!hasPermission && initialPermissionGranted == null && !permissionRequested) {
            permissionRequested = true
            try {
                permissionLauncher.launch(Manifest.permission.CAMERA)
            } catch (_: Exception) {
            }
        }
    }

    val posesToday = remember(existingPhotos, today, zoneId) {
        existingPhotos.filter { it.takenAt.atZone(zoneId).toLocalDate() == today }.map { it.pose }.toSet()
    }
    var savedHere by remember(today) { mutableStateOf(emptySet<PhotoPose>()) }
    val taken = posesToday + savedHere
    var selectedPose by remember(initialPose, today) { mutableStateOf(
        initialPose.takeUnless { it in taken } ?: PhotoPose.entries.firstOrNull { it !in taken } ?: initialPose
    ) }
    var ghostAlpha by remember { mutableFloatStateOf(0.30f) } // 30% default (PHO-01)
    var timerSeconds by remember { mutableIntStateOf(3) }
    var isFrontCamera by remember { mutableStateOf(true) }
    var countdownRemaining by remember { mutableIntStateOf(0) }
    var isCapturing by remember { mutableStateOf(false) }
    var capturedBytes by remember { mutableStateOf<ByteArray?>(null) }
    var showGhostOnReview by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }

    // Reference to the active capture trigger (either CameraX ImageCapture or test override)
    var captureTrigger by remember { mutableStateOf<(((ByteArray?) -> Unit) -> Unit)?>(null) }

    // Latest existing photo for the selected pose (for ghost overlay)
    val latestForPose = remember(existingPhotos, selectedPose) {
        existingPhotos
            .filter { it.pose == selectedPose }
            .maxByOrNull { it.takenAt }
    }
    val ghostState = rememberLoadedPhoto(key = latestForPose?.id) {
        latestForPose?.let { photoRepository.full(it.id) }
    }
    val reviewBitmapState = rememberLoadedPhoto(key = capturedBytes) { capturedBytes }

    fun triggerActualCapture() {
        val trigger = captureTrigger
        if (trigger == null) {
            errorRes = R.string.photo_camera_unavailable
            isCapturing = false
            return
        }
        isCapturing = true
        errorRes = null
        trigger { bytes ->
            isCapturing = false
            if (bytes != null && bytes.isNotEmpty()) {
                capturedBytes = bytes
                showGhostOnReview = false
            } else {
                errorRes = R.string.photo_camera_capture_failed
            }
        }
    }

    // Countdown coroutine (cancellable by setting countdownRemaining = 0 or navigating away)
    LaunchedEffect(countdownRemaining) {
        if (countdownRemaining > 0) {
            delay(countdownTickMs)
            val next = countdownRemaining - 1
            countdownRemaining = next
            if (next == 0) {
                triggerActualCapture()
            }
        }
    }

    fun openAppSettings() {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("photo_camera_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgElev)
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    enabled = !isSaving,
                    onClick = {
                        countdownRemaining = 0
                        capturedBytes = null
                        if (savedHere.isEmpty()) onBack() else onSaved()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("photo_camera_back"),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.bgSubtle,
                    border = BorderStroke(1.dp, colors.border),
                ) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(if (savedHere.isEmpty()) R.string.preview_back else R.string.photo_camera_finish),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.ink,
                        )
                    }
                }
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            when {
                                capturedBytes != null -> R.string.photo_review_title
                                forStart -> R.string.photo_start_camera_title
                                else -> R.string.photo_camera_title
                            },
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    if (forStart) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.accentSoft)
                                .border(1.dp, colors.accent.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("photo_start_badge"),
                        ) {
                            Text(
                                text = stringResource(R.string.photo_start_camera_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accent,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                    }
                }
                if (hasPermission && capturedBytes == null) {
                    Surface(
                        onClick = { isFrontCamera = !isFrontCamera },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("photo_camera_switch_lens"),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.bgSubtle,
                        border = BorderStroke(1.dp, colors.borderStrong),
                    ) {
                        Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(
                                    if (isFrontCamera) R.string.photo_camera_switch_front
                                    else R.string.photo_camera_switch_back,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.ink,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))

            if (onSkipStartPhoto != null) {
                BadansaziSecondaryButton(
                    text = stringResource(R.string.skip_start_photo),
                    onClick = onSkipStartPhoto,
                    enabled = !isSaving,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp).testTag("camera_skip_photo"),
                )
            }
            if (hasPermission) {
                Text(stringResource(R.string.photo_pose_progress, formatPersianInt((taken + selectedPose).size),
                    formatPersianInt(PhotoPose.entries.size)), modifier = Modifier.padding(horizontal = 14.dp),
                    style = MaterialTheme.typography.labelMedium, color = colors.ink)
            }
            when {
                // Case 1: Camera permission denied — explain calmly, never block training
                !hasPermission -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                            .testTag("photo_permission_denied_view"),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.bgElev)
                                .border(1.5.dp, colors.border, RoundedCornerShape(14.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.photo_camera_permission_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.ink,
                            )
                            Text(
                                text = stringResource(
                                    if (forStart) R.string.photo_start_permission_body
                                    else R.string.photo_camera_permission_body,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkMuted,
                            )
                            BadansaziPrimaryButton(
                                text = stringResource(R.string.photo_camera_permission_request),
                                onClick = {
                                    try {
                                        permissionLauncher.launch(Manifest.permission.CAMERA)
                                    } catch (_: Exception) {
                                    }
                                },
                                modifier = Modifier.testTag("photo_permission_request_button"),
                            )
                            BadansaziSecondaryButton(
                                text = stringResource(R.string.photo_camera_permission_settings),
                                onClick = ::openAppSettings,
                                modifier = Modifier.testTag("photo_permission_settings_button"),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.bgDock)
                            .border(1.dp, colors.border)
                            .navigationBarsPadding()
                            .padding(14.dp),
                    ) {
                        BadansaziSecondaryButton(
                            text = stringResource(R.string.preview_back),
                            onClick = onBack,
                            modifier = Modifier.testTag("photo_permission_back_button"),
                        )
                    }
                }

                // Case 2: Review captured photo with Retake & Save
                capturedBytes != null -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp)
                            .testTag("photo_review_view"),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "${stringResource(selectedPose.labelRes())} · ${stringResource(R.string.photo_review_subtitle)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        errorRes?.let { res ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.painBg)
                                    .border(1.dp, colors.painBorder, RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                                    .testTag("photo_review_error"),
                            ) {
                                Text(stringResource(res), style = MaterialTheme.typography.bodySmall, color = colors.painInk)
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.86f)
                                .aspectRatio(PHOTO_ASPECT_RATIO)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black)
                                .border(1.5.dp, colors.borderStrong, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            reviewBitmapState.bitmap?.let { bmp ->
                                Image(
                                    bitmap = bmp,
                                    contentDescription = stringResource(selectedPose.labelRes()),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            if (showGhostOnReview && ghostState.bitmap != null) {
                                Image(
                                    bitmap = ghostState.bitmap,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .alpha(ghostAlpha),
                                )
                            }
                        }

                        if (ghostState.bitmap != null) {
                            Surface(
                                onClick = { showGhostOnReview = !showGhostOnReview },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("photo_review_ghost_toggle"),
                                shape = RoundedCornerShape(8.dp),
                                color = if (showGhostOnReview) colors.accentSoft else colors.bgElev,
                                border = BorderStroke(1.dp, if (showGhostOnReview) colors.accent else colors.border),
                            ) {
                                Box(Modifier.padding(10.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = stringResource(R.string.photo_review_show_ghost),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (showGhostOnReview) colors.accent else colors.ink,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }

                    // Fixed footer above nav bar
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.bgDock)
                            .border(1.dp, colors.border)
                            .navigationBarsPadding()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BadansaziPrimaryButton(
                            text = stringResource(
                                when {
                                    isSaving -> R.string.photo_review_saving
                                    forStart -> R.string.photo_start_save_and_begin
                                    else -> R.string.photo_review_save_btn
                                },
                            ),
                            enabled = !isSaving,
                            onClick = {
                                val bytes = capturedBytes ?: return@BadansaziPrimaryButton
                                scope.launch {
                                    isSaving = true
                                    errorRes = null
                                    try {
                                        when (val result = photoRepository.save(bytes, selectedPose, sessionId)) {
                                            SaveResult.SAVED -> {
                                                capturedBytes = null
                                                savedHere = savedHere + selectedPose
                                                if (forStart) {
                                                    onSaved()
                                                } else {
                                                    val next = PhotoPose.entries.firstOrNull { it !in taken && it != selectedPose }
                                                    if (next == null) onSaved() else selectedPose = next
                                                }
                                            }
                                            else -> {
                                                errorRes = result.messageRes()
                                            }
                                        }
                                    } finally {
                                        isSaving = false
                                    }
                                }
                            },
                            modifier = Modifier.testTag("photo_review_save_button"),
                        )
                        BadansaziSecondaryButton(
                            text = stringResource(R.string.photo_review_retake_btn),
                            enabled = !isSaving,
                            onClick = {
                                capturedBytes = null
                                errorRes = null
                            },
                            modifier = Modifier.testTag("photo_review_retake_button"),
                        )
                    }
                }

                // Case 3: Live camera with ghost / guide line + timer + controls
                else -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Pose selector (FRONT / SIDE / BACK)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.bgSubtle)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PhotoPose.entries.forEach { pose ->
                                val active = selectedPose == pose
                                Surface(
                                    onClick = {
                                        if (countdownRemaining == 0) {
                                            selectedPose = pose
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("camera_pose_${pose.name}"),
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (active) colors.bgElev else colors.bgSubtle,
                                    border = if (active) BorderStroke(1.5.dp, colors.accent) else null,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = stringResource(pose.labelRes()),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (active) colors.accent else colors.inkMuted,
                                            fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }

                        if (forStart) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.accentSoft)
                                    .border(1.dp, colors.accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("photo_start_banner"),
                            ) {
                                Text(
                                    text = stringResource(R.string.photo_start_camera_banner),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.ink,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        // Short framing advice on light, distance, and place (PHO-03)
                        Text(
                            text = stringResource(R.string.photo_camera_advice),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        errorRes?.let { res ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.painBg)
                                    .border(1.dp, colors.painBorder, RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                                    .testTag("photo_camera_error"),
                            ) {
                                Text(stringResource(res), style = MaterialTheme.typography.bodySmall, color = colors.painInk)
                            }
                        }

                        // Camera viewfinder (exact 3:4 portrait matching saved crop + mirroring)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.84f)
                                .aspectRatio(PHOTO_ASPECT_RATIO)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF14171C))
                                .border(1.5.dp, colors.borderStrong, RoundedCornerShape(14.dp))
                                .testTag("photo_camera_preview_frame"),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (cameraPreviewOverride != null) {
                                cameraPreviewOverride(isFrontCamera) { trigger ->
                                    captureTrigger = trigger
                                }
                            } else {
                                CameraXLiveView(
                                    isFrontCamera = isFrontCamera,
                                    onCaptureTriggerReady = { captureTrigger = it },
                                    onError = { errorRes = R.string.photo_camera_unavailable },
                                )
                            }

                            // Ghost overlay (when previous photo exists) OR fixed guide line (first photo)
                            val ghostBmp = ghostState.bitmap
                            if (ghostBmp != null) {
                                Image(
                                    bitmap = ghostBmp,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .alpha(ghostAlpha)
                                        .testTag("camera_ghost_overlay"),
                                )
                            } else if (latestForPose == null) {
                                FirstPhotoGuideOverlay(
                                    pose = selectedPose,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("camera_first_guide_overlay"),
                                )
                            }

                            // Large distance-readable countdown overlay
                            if (countdownRemaining > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.52f))
                                        .testTag("camera_countdown_overlay"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = formatPersianInt(countdownRemaining),
                                        fontSize = 128.sp,
                                        lineHeight = 136.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color.White,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.testTag("camera_countdown_number"),
                                    )
                                }
                            }
                        }

                        // Ghost opacity slider (only when a previous photo exists) OR first-photo tip
                        if (latestForPose != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.bgElev)
                                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.photo_camera_ghost_label,
                                        formatPersianInt((ghostAlpha * 100f).roundToInt()),
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.ink,
                                    modifier = Modifier.testTag("camera_ghost_percent_label"),
                                )
                                Slider(
                                    value = ghostAlpha,
                                    onValueChange = { ghostAlpha = it.coerceIn(0f, 0.70f) },
                                    valueRange = 0f..0.70f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = colors.accent,
                                        activeTrackColor = colors.accent,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("camera_ghost_slider"),
                                )
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.photo_camera_first_guide_hint),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("camera_first_guide_hint"),
                            )
                        }

                        // Timer selector: Instant / 3s / 5s / 10s
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.photo_camera_timer_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.inkMuted,
                            )
                            TIMER_OPTIONS_SECONDS.forEach { sec ->
                                val active = timerSeconds == sec
                                Surface(
                                    onClick = { if (countdownRemaining == 0) timerSeconds = sec },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("camera_timer_$sec"),
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (active) colors.accent else colors.bgElev,
                                    border = BorderStroke(1.dp, if (active) colors.accent else colors.borderStrong),
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                        Text(
                                            text = if (sec == 0) {
                                                stringResource(R.string.photo_camera_timer_off)
                                            } else {
                                                stringResource(R.string.photo_camera_timer_sec, formatPersianInt(sec))
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (active) colors.accentInk else colors.ink,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Fixed footer above system nav bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.bgDock)
                            .border(1.dp, colors.border)
                            .navigationBarsPadding()
                            .padding(14.dp),
                    ) {
                        if (countdownRemaining > 0) {
                            BadansaziSecondaryButton(
                                text = stringResource(R.string.photo_camera_cancel_timer),
                                onClick = { countdownRemaining = 0 },
                                modifier = Modifier.testTag("camera_cancel_timer_button"),
                            )
                        } else {
                            BadansaziPrimaryButton(
                                text = when {
                                    isCapturing -> stringResource(R.string.photo_camera_capturing)
                                    timerSeconds == 0 -> stringResource(R.string.photo_camera_capture_btn)
                                    else -> stringResource(
                                        R.string.photo_camera_capture_timer_btn,
                                        formatPersianInt(timerSeconds),
                                    )
                                },
                                enabled = !isCapturing,
                                onClick = {
                                    errorRes = null
                                    if (timerSeconds > 0) {
                                        countdownRemaining = timerSeconds
                                    } else {
                                        triggerActualCapture()
                                    }
                                },
                                modifier = Modifier.testTag("camera_capture_button"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraXLiveView(
    isFrontCamera: Boolean,
    onCaptureTriggerReady: ((((ByteArray?) -> Unit) -> Unit)?) -> Unit,
    onError: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val previewView = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(lifecycleOwner, isFrontCamera, previewView) {
        val executor = ContextCompat.getMainExecutor(context)
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var providerRef: ProcessCameraProvider? = null
        var disposed = false

        providerFuture.addListener(
            {
                if (disposed) return@addListener
                runCatching {
                    val provider = providerFuture.get()
                    providerRef = provider
                    val selector = if (isFrontCamera && provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    } else {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    }
                    val actualFront = selector == CameraSelector.DEFAULT_FRONT_CAMERA
                    val rotation = previewView.display?.rotation ?: AndroidSurface.ROTATION_0
                    val preview = Preview.Builder()
                        .setTargetRotation(rotation)
                        .build()
                        .also { it.surfaceProvider = previewView.surfaceProvider }
                    val imageCapture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setTargetRotation(rotation)
                        .build()
                    val viewPort = ViewPort.Builder(Rational(3, 4), rotation)
                        .setScaleType(ViewPort.FILL_CENTER)
                        .build()
                    val useCaseGroup = UseCaseGroup.Builder()
                        .addUseCase(preview)
                        .addUseCase(imageCapture)
                        .setViewPort(viewPort)
                        .build()

                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, selector, useCaseGroup)

                    onCaptureTriggerReady { onCaptured ->
                        imageCapture.takePicture(
                            executor,
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    val rotationDeg = image.imageInfo.rotationDegrees
                                    val raw = runCatching {
                                        val buffer = image.planes[0].buffer
                                        ByteArray(buffer.remaining()).also { buffer.get(it) }
                                    }.getOrNull()
                                    image.close()
                                    scope.launch {
                                        val normalized = if (raw != null) {
                                            withContext(Dispatchers.Default) {
                                                normalizeCapturedPhoto(
                                                    rawJpeg = raw,
                                                    rotationDegrees = rotationDeg,
                                                    mirrorHorizontally = actualFront,
                                                )
                                            }
                                        } else null
                                        onCaptured(normalized)
                                    }
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    onCaptured(null)
                                }
                            },
                        )
                    }
                }.onFailure {
                    onCaptureTriggerReady(null)
                    onError()
                }
            },
            executor,
        )

        onDispose {
            disposed = true
            onCaptureTriggerReady(null)
            try {
                providerRef?.unbindAll()
            } catch (_: Exception) {
            }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxSize(),
    )
}
