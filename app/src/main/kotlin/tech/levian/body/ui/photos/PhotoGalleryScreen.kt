package tech.levian.body.ui.photos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.launch
import tech.levian.body.platform.SecurePhotoScreen
import tech.levian.body.R
import tech.levian.body.contract.PhotoRepository
import tech.levian.body.model.PhotoComparison
import tech.levian.body.model.PhotoInfo
import tech.levian.body.model.PhotoPose
import tech.levian.body.model.SaveResult
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.formatJalaliDate
import tech.levian.body.ui.format.formatPersianInt
import tech.levian.body.ui.format.labelRes
import tech.levian.body.ui.format.messageRes
import tech.levian.body.ui.session.BadansaziBottomSheetOverlay
import tech.levian.body.ui.theme.BadansaziThemeTokens

private val INTERVAL_CHOICES_DAYS = listOf(14, 21, 28, 35, 42)

/**
 * Private offline progress photo gallery (PHO-02, PHO-04, PHO-06):
 * - FLAG_SECURE protected.
 * - Highlights the due 28-day (configurable 14..42) comparison pair.
 * - Filters by pose and lists photos by date with thumbnails loaded off the main thread.
 * - Lets the owner select any two photos for side-by-side comparison, view any photo full size,
 *   delete one photo with confirmation, or delete all photos with confirmation.
 */
@Composable
fun PhotoGalleryScreen(
    photoRepository: PhotoRepository,
    photos: List<PhotoInfo>,
    dueComparison: PhotoComparison?,
    comparisonDays: Int,
    zoneId: ZoneId,
    onOpenCamera: (PhotoPose) -> Unit,
    onOpenComparison: (earlierId: Long, laterId: Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SecurePhotoScreen()
    val reminderEnabled by photoRepository.comparisonReminderEnabled.collectAsState(initial = null)

    val colors = BadansaziThemeTokens.colors
    val scope = rememberCoroutineScope()

    var filterPose by remember { mutableStateOf<PhotoPose?>(null) } // null = all poses
    var selectedIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var viewingPhoto by remember { mutableStateOf<PhotoInfo?>(null) }
    var confirmDeleteOne by remember { mutableStateOf<PhotoInfo?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var isWorking by remember { mutableStateOf(false) }

    // Keep selection valid if photos are deleted
    LaunchedEffect(photos) {
        val existingIds = photos.map { it.id }.toSet()
        selectedIds = selectedIds.filter { it in existingIds }
        if (viewingPhoto != null && viewingPhoto!!.id !in existingIds) {
            viewingPhoto = null
        }
    }

    val filteredPhotos = remember(photos, filterPose) {
        val base = if (filterPose == null) photos else photos.filter { it.pose == filterPose }
        base.sortedByDescending { it.takenAt }
    }

    fun toggleCompareSelect(id: Long) {
        selectedIds = when {
            id in selectedIds -> selectedIds - id
            selectedIds.size >= 2 -> listOf(selectedIds.last(), id)
            else -> selectedIds + id
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("photo_gallery_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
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
                    onClick = onBack,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("photo_gallery_back"),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.bgSubtle,
                    border = BorderStroke(1.dp, colors.border),
                ) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.preview_back),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.ink,
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.photo_gallery_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                if (photos.isNotEmpty()) {
                    Surface(
                        onClick = { confirmDeleteAll = true },
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .testTag("photo_gallery_delete_all_button"),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.painBg,
                        border = BorderStroke(1.dp, colors.painBorder),
                    ) {
                        Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.photo_gallery_delete_all_btn),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.painInk,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.photo_gallery_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )

                errorRes?.let { res ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.painBg)
                            .border(1.dp, colors.painBorder, RoundedCornerShape(8.dp))
                            .padding(10.dp)
                            .testTag("photo_gallery_error"),
                    ) {
                        Text(stringResource(res), style = MaterialTheme.typography.bodySmall, color = colors.painInk)
                    }
                }

                // Highlighted 28-day (configurable) comparison card (PHO-04)
                dueComparison?.let { pair ->
                    val gapDays = abs(Duration.between(pair.earlier.takenAt, pair.later.takenAt).toDays()).toInt()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.accentSoft)
                            .border(1.5.dp, colors.accent, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                            .testTag("photo_due_comparison_card"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.photo_gallery_due_title, formatPersianInt(comparisonDays)),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(
                                R.string.photo_gallery_due_body,
                                stringResource(pair.later.pose.labelRes()),
                                formatJalaliDate(pair.earlier.takenAt, zoneId),
                                formatJalaliDate(pair.later.takenAt, zoneId),
                                formatPersianInt(gapDays),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.ink,
                        )
                        BadansaziPrimaryButton(
                            text = stringResource(R.string.photo_gallery_due_open_btn),
                            onClick = { onOpenComparison(pair.earlier.id, pair.later.id) },
                            modifier = Modifier.testTag("photo_due_comparison_button"),
                        )
                    }
                }

                // Comparison interval selector (14..42 days, default 28)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.photo_comparison_reminder), modifier = Modifier.weight(1f),
                            color = colors.ink, style = MaterialTheme.typography.bodyMedium)
                        androidx.compose.material3.Switch(
                            checked = reminderEnabled == true, enabled = reminderEnabled != null,
                            onCheckedChange = { enabled -> scope.launch {
                                errorRes = photoRepository.setComparisonReminderEnabled(enabled).messageRes()
                            } }, modifier = Modifier.testTag("photo_comparison_reminder"),
                        )
                    }
                    Text(
                        text = stringResource(R.string.photo_gallery_interval_label, formatPersianInt(comparisonDays)),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                        modifier = Modifier.testTag("photo_interval_label"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        INTERVAL_CHOICES_DAYS.forEach { days ->
                            val selected = comparisonDays == days
                            Surface(
                                onClick = {
                                    scope.launch {
                                        errorRes = photoRepository.setComparisonDays(days).messageRes()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 42.dp)
                                    .testTag("photo_interval_$days"),
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) colors.accent else colors.bgSubtle,
                                border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = formatPersianInt(days),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) colors.accentInk else colors.ink,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }

                // Pose filter tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.bgSubtle)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    PoseFilterTab(
                        label = stringResource(R.string.photo_pose_all),
                        selected = filterPose == null,
                        tag = "gallery_filter_ALL",
                        onClick = { filterPose = null },
                        modifier = Modifier.weight(1f),
                    )
                    PhotoPose.entries.forEach { pose ->
                        PoseFilterTab(
                            label = stringResource(pose.labelRes()),
                            selected = filterPose == pose,
                            tag = "gallery_filter_${pose.name}",
                            onClick = { filterPose = pose },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Manual 2-photo comparison status bar
                if (photos.size >= 2) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.bgElev)
                            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.photo_gallery_select_compare_hint,
                                formatPersianInt(selectedIds.size),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                        if (selectedIds.size == 2) {
                            val pair = selectedIds.mapNotNull { id -> photos.firstOrNull { it.id == id } }
                                .sortedBy { it.takenAt }
                            if (pair.size == 2) {
                                BadansaziPrimaryButton(
                                    text = stringResource(R.string.photo_gallery_compare_selected_btn),
                                    onClick = { onOpenComparison(pair[0].id, pair[1].id) },
                                    modifier = Modifier.testTag("photo_compare_selected_button"),
                                )
                            }
                        }
                    }
                } else if (photos.size == 1) {
                    Text(
                        text = stringResource(R.string.photo_gallery_need_two_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                        modifier = Modifier.testTag("photo_need_two_hint"),
                    )
                }

                // Photo list / grid
                if (filteredPhotos.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.bgElev)
                            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                            .padding(16.dp)
                            .testTag("photo_gallery_empty"),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.photo_gallery_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.photo_gallery_empty_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                    }
                } else {
                    filteredPhotos.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowItems.forEach { photo ->
                                GalleryPhotoCard(
                                    photo = photo,
                                    photoRepository = photoRepository,
                                    zoneId = zoneId,
                                    selected = photo.id in selectedIds,
                                    canSelectForCompare = photos.size >= 2,
                                    onView = { viewingPhoto = photo },
                                    onToggleSelect = { toggleCompareSelect(photo.id) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (rowItems.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // Fixed footer above nav bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgDock)
                    .border(1.dp, colors.border)
                    .navigationBarsPadding()
                    .padding(14.dp),
            ) {
                BadansaziPrimaryButton(
                    text = stringResource(R.string.home_photo_capture_btn),
                    onClick = { onOpenCamera(filterPose ?: PhotoPose.FRONT) },
                    modifier = Modifier.testTag("photo_gallery_capture_button"),
                )
            }
        }

        // Full photo detail sheet
        viewingPhoto?.let { photo ->
            val fullState = rememberLoadedPhoto(key = photo.id) { photoRepository.full(photo.id) }
            val otherPhoto = photos.firstOrNull { it.id != photo.id && it.pose == photo.pose }
                ?: photos.firstOrNull { it.id != photo.id }
            BadansaziBottomSheetOverlay(
                title = stringResource(R.string.photo_detail_sheet_title, stringResource(photo.pose.labelRes())),
                onDismiss = { viewingPhoto = null },
                sheetTag = "photo_detail_sheet",
                footer = {
                    if (otherPhoto != null) {
                        val ordered = listOf(photo, otherPhoto).sortedBy { it.takenAt }
                        BadansaziPrimaryButton(
                            text = stringResource(R.string.photo_detail_compare_btn),
                            onClick = {
                                viewingPhoto = null
                                onOpenComparison(ordered[0].id, ordered[1].id)
                            },
                            modifier = Modifier.testTag("photo_detail_compare_button"),
                        )
                    }
                    BadansaziSecondaryButton(
                        text = stringResource(R.string.photo_gallery_delete_one_btn),
                        onClick = {
                            viewingPhoto = null
                            confirmDeleteOne = photo
                        },
                        modifier = Modifier.testTag("photo_detail_delete_button"),
                    )
                },
            ) {
                Text(
                    text = formatJalaliDate(photo.takenAt, zoneId),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.76f)
                        .align(Alignment.CenterHorizontally)
                        .aspectRatio(PHOTO_ASPECT_RATIO)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.bgSubtle)
                        .border(1.dp, colors.border, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = fullState.bitmap
                    when {
                        bmp != null -> Image(
                            bitmap = bmp,
                            contentDescription = stringResource(photo.pose.labelRes()),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        !fullState.loading -> Text(
                            text = stringResource(R.string.photo_gallery_missing_file),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }

        // Delete one photo confirmation sheet (PHO-06)
        confirmDeleteOne?.let { photo ->
            BadansaziBottomSheetOverlay(
                title = stringResource(R.string.photo_delete_one_title),
                onDismiss = { confirmDeleteOne = null },
                sheetTag = "photo_delete_one_sheet",
                footer = {
                    BadansaziPrimaryButton(
                        text = stringResource(R.string.photo_delete_one_confirm),
                        enabled = !isWorking,
                        onClick = {
                            scope.launch {
                                isWorking = true
                                try {
                                    val res = photoRepository.delete(photo.id)
                                    errorRes = res.messageRes()
                                    confirmDeleteOne = null
                                } finally {
                                    isWorking = false
                                }
                            }
                        },
                        modifier = Modifier.testTag("photo_delete_one_confirm_button"),
                    )
                    BadansaziSecondaryButton(
                        text = stringResource(R.string.cancel),
                        onClick = { confirmDeleteOne = null },
                    )
                },
            ) {
                Text(
                    text = stringResource(
                        R.string.photo_delete_one_body,
                        stringResource(photo.pose.labelRes()),
                        formatJalaliDate(photo.takenAt, zoneId),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                )
            }
        }

        // Delete all photos confirmation sheet (PHO-06)
        if (confirmDeleteAll) {
            BadansaziBottomSheetOverlay(
                title = stringResource(R.string.photo_delete_all_title),
                onDismiss = { confirmDeleteAll = false },
                sheetTag = "photo_delete_all_sheet",
                footer = {
                    BadansaziPrimaryButton(
                        text = stringResource(R.string.photo_delete_all_confirm),
                        enabled = !isWorking,
                        onClick = {
                            scope.launch {
                                isWorking = true
                                try {
                                    val res = photoRepository.deleteAll()
                                    errorRes = res.messageRes()
                                    confirmDeleteAll = false
                                } finally {
                                    isWorking = false
                                }
                            }
                        },
                        modifier = Modifier.testTag("photo_delete_all_confirm_button"),
                    )
                    BadansaziSecondaryButton(
                        text = stringResource(R.string.cancel),
                        onClick = { confirmDeleteAll = false },
                    )
                },
            ) {
                Text(
                    text = stringResource(R.string.photo_delete_all_body, formatPersianInt(photos.size)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                )
            }
        }
    }
}

@Composable
private fun PoseFilterTab(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 42.dp)
            .testTag(tag),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) colors.bgElev else colors.bgSubtle,
        border = if (selected) BorderStroke(1.5.dp, colors.accent) else null,
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) colors.accent else colors.inkMuted,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun GalleryPhotoCard(
    photo: PhotoInfo,
    photoRepository: PhotoRepository,
    zoneId: ZoneId,
    selected: Boolean,
    canSelectForCompare: Boolean,
    onView: () -> Unit,
    onToggleSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val thumbState = rememberLoadedPhoto(key = photo.id) { photoRepository.thumbnail(photo.id) }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) colors.accent else colors.border,
                shape = RoundedCornerShape(12.dp),
            )
            .padding(8.dp)
            .testTag("gallery_photo_${photo.id}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(PHOTO_ASPECT_RATIO)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF1A1E24))
                .clickable(onClick = onView)
                .testTag("gallery_photo_open_${photo.id}"),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = thumbState.bitmap
            when {
                bmp != null -> Image(
                    bitmap = bmp,
                    contentDescription = stringResource(photo.pose.labelRes()),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("gallery_photo_image_${photo.id}"),
                )
                !thumbState.loading -> Text(
                    text = stringResource(R.string.photo_gallery_missing_file),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(8.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.bgElev.copy(alpha = 0.9f))
                    .border(1.dp, colors.border, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = stringResource(photo.pose.labelRes()),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        Text(
            text = formatJalaliDate(photo.takenAt, zoneId),
            style = MaterialTheme.typography.labelSmall,
            color = colors.inkMuted,
            maxLines = 1,
        )

        if (canSelectForCompare) {
            Surface(
                onClick = onToggleSelect,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .testTag("gallery_photo_select_${photo.id}"),
                shape = RoundedCornerShape(8.dp),
                color = if (selected) colors.accent else colors.bgSubtle,
                border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                    Text(
                        text = stringResource(
                            if (selected) R.string.photo_gallery_selected_btn else R.string.photo_gallery_select_btn,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) colors.accentInk else colors.ink,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
