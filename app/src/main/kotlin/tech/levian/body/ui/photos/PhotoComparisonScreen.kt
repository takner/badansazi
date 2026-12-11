package tech.levian.body.ui.photos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import tech.levian.body.model.Muscle
import tech.levian.body.model.PhotoInfo
import tech.levian.body.model.SaveResult
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.formatJalaliDate
import tech.levian.body.ui.format.formatPersianInt
import tech.levian.body.ui.format.labelRes
import tech.levian.body.ui.format.messageRes
import tech.levian.body.ui.session.BadansaziBottomSheetOverlay
import tech.levian.body.ui.theme.BadansaziThemeTokens

private enum class CompareSide { EARLIER, LATER }

/**
 * Side-by-side progress photo comparison + explicit owner-chosen Muscle Focus (PHO-04, PHO-05, PLN-06):
 * - FLAG_SECURE protected.
 * - Compares any two photos side by side with Jalali dates, day gap, and variability note.
 * - Lets the owner pick up to 2 muscles (or none) for the next training plan with the mandatory
 *   statement «اپ عکس را تحلیل نمی‌کند؛ انتخاب با خودت است.».
 */
@Composable
fun PhotoComparisonScreen(
    photoRepository: PhotoRepository,
    allPhotos: List<PhotoInfo>,
    initialEarlierId: Long,
    initialLaterId: Long,
    savedFocus: Set<Muscle>,
    zoneId: ZoneId,
    onSaveFocus: suspend (Set<Muscle>) -> SaveResult,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SecurePhotoScreen()

    val colors = BadansaziThemeTokens.colors
    val scope = rememberCoroutineScope()

    var earlierId by remember(initialEarlierId) { mutableLongStateOf(initialEarlierId) }
    var laterId by remember(initialLaterId) { mutableLongStateOf(initialLaterId) }
    var pickingSide by remember { mutableStateOf<CompareSide?>(null) }

    var draftFocus by remember(savedFocus) { mutableStateOf(savedFocus) }
    var maxTwoHint by remember { mutableStateOf(false) }
    var focusSavedBanner by remember { mutableStateOf(false) }
    var focusErrorRes by remember { mutableStateOf<Int?>(null) }
    var isSavingFocus by remember { mutableStateOf(false) }

    val earlier = allPhotos.firstOrNull { it.id == earlierId }
    val later = allPhotos.firstOrNull { it.id == laterId }
    val gapDays = if (earlier != null && later != null) {
        abs(Duration.between(earlier.takenAt, later.takenAt).toDays()).toInt()
    } else null

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("photo_comparison_screen"),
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = onBack,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("photo_comparison_back"),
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.photo_compare_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    if (gapDays != null) {
                        Text(
                            text = stringResource(R.string.photo_compare_gap_days, formatPersianInt(gapDays)),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accent,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("photo_compare_gap_label"),
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Side-by-side photos
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("photo_compare_pair_row"),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ComparePhotoColumn(
                        headerLabel = stringResource(R.string.photo_compare_earlier_label),
                        photo = earlier,
                        photoRepository = photoRepository,
                        zoneId = zoneId,
                        changeTag = "photo_compare_change_earlier",
                        onChangeClick = { pickingSide = CompareSide.EARLIER },
                        modifier = Modifier.weight(1f),
                    )
                    ComparePhotoColumn(
                        headerLabel = stringResource(R.string.photo_compare_later_label),
                        photo = later,
                        photoRepository = photoRepository,
                        zoneId = zoneId,
                        changeTag = "photo_compare_change_later",
                        onChangeClick = { pickingSide = CompareSide.LATER },
                        modifier = Modifier.weight(1f),
                    )
                }

                // Fixed PHO-04 variability note
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.bgElev)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .padding(12.dp)
                        .testTag("photo_variability_note"),
                ) {
                    Text(
                        text = stringResource(R.string.photo_compare_variability_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                }

                // Muscle focus section (PHO-05, PLN-06)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.bgElev)
                        .border(1.5.dp, colors.borderStrong, RoundedCornerShape(12.dp))
                        .padding(14.dp)
                        .testTag("photo_focus_section"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.photo_focus_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    // Mandatory honest statement (PHO-05)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.accentSoft)
                            .border(1.dp, colors.accent, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.photo_focus_honest_statement),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.ink,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.testTag("photo_focus_honest_statement"),
                        )
                    }
                    Text(
                        text = stringResource(R.string.photo_focus_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                    Text(
                        text = stringResource(
                            R.string.photo_focus_selected_count,
                            formatPersianInt(draftFocus.size),
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accent,
                        fontWeight = FontWeight.Bold,
                    )

                    if (maxTwoHint) {
                        Text(
                            text = stringResource(R.string.photo_focus_max_two_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.warnInk,
                            modifier = Modifier.testTag("photo_focus_max_two_hint"),
                        )
                    }

                    // 2-column grid of all 10 muscles
                    Muscle.entries.chunked(2).forEach { rowMuscles ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowMuscles.forEach { muscle ->
                                val selected = muscle in draftFocus
                                Surface(
                                    onClick = {
                                        focusSavedBanner = false
                                        focusErrorRes = null
                                        if (selected) {
                                            draftFocus = draftFocus - muscle
                                            maxTwoHint = false
                                        } else if (draftFocus.size < 2) {
                                            draftFocus = draftFocus + muscle
                                            maxTwoHint = false
                                        } else {
                                            maxTwoHint = true
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("focus_muscle_${muscle.name}"),
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) colors.accent else colors.bgSubtle,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) colors.accent else colors.borderStrong,
                                    ),
                                ) {
                                    Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = stringResource(muscle.labelRes()),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (selected) colors.accentInk else colors.ink,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    BadansaziSecondaryButton(
                        text = stringResource(R.string.photo_focus_none_btn),
                        onClick = {
                            draftFocus = emptySet()
                            maxTwoHint = false
                            focusSavedBanner = false
                            focusErrorRes = null
                        },
                        modifier = Modifier.testTag("focus_muscle_clear_button"),
                    )

                    focusErrorRes?.let { res ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.painBg)
                                .border(1.dp, colors.painBorder, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                                .testTag("photo_focus_error"),
                        ) {
                            Text(stringResource(res), style = MaterialTheme.typography.bodySmall, color = colors.painInk)
                        }
                    }

                    if (focusSavedBanner) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.easyBg)
                                .border(1.dp, colors.easyBorder, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                                .testTag("photo_focus_saved_banner"),
                        ) {
                            Text(
                                text = stringResource(R.string.photo_focus_saved_banner),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.easyInk,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    BadansaziPrimaryButton(
                        text = stringResource(R.string.photo_focus_save_btn),
                        enabled = !isSavingFocus,
                        onClick = {
                            scope.launch {
                                isSavingFocus = true
                                focusSavedBanner = false
                                focusErrorRes = null
                                try {
                                    when (val res = onSaveFocus(draftFocus)) {
                                        SaveResult.SAVED -> focusSavedBanner = true
                                        else -> focusErrorRes = res.messageRes()
                                    }
                                } finally {
                                    isSavingFocus = false
                                }
                            }
                        },
                        modifier = Modifier.testTag("focus_muscle_save_button"),
                    )
                }
            }
        }

        // Photo swap picker sheet so any two photos can be compared
        pickingSide?.let { side ->
            BadansaziBottomSheetOverlay(
                title = stringResource(
                    if (side == CompareSide.EARLIER) R.string.photo_compare_pick_earlier_title
                    else R.string.photo_compare_pick_later_title,
                ),
                onDismiss = { pickingSide = null },
                sheetTag = "photo_compare_picker_sheet",
                footer = {
                    BadansaziSecondaryButton(
                        text = stringResource(R.string.cancel),
                        onClick = { pickingSide = null },
                    )
                },
            ) {
                allPhotos.sortedByDescending { it.takenAt }.forEach { candidate ->
                    val isCurrent = (side == CompareSide.EARLIER && candidate.id == earlierId) ||
                        (side == CompareSide.LATER && candidate.id == laterId)
                    Surface(
                        onClick = {
                            if (side == CompareSide.EARLIER) earlierId = candidate.id else laterId = candidate.id
                            pickingSide = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("compare_pick_photo_${candidate.id}"),
                        shape = RoundedCornerShape(10.dp),
                        color = if (isCurrent) colors.accentSoft else colors.bgElev,
                        border = BorderStroke(1.dp, if (isCurrent) colors.accent else colors.border),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(candidate.pose.labelRes()),
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.ink,
                            )
                            Text(
                                text = formatJalaliDate(candidate.takenAt, zoneId),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkMuted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComparePhotoColumn(
    headerLabel: String,
    photo: PhotoInfo?,
    photoRepository: PhotoRepository,
    zoneId: ZoneId,
    changeTag: String,
    onChangeClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BadansaziThemeTokens.colors
    val fullState = rememberLoadedPhoto(key = photo?.id) {
        photo?.let { photoRepository.full(it.id) }
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgElev)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = headerLabel,
            style = MaterialTheme.typography.labelMedium,
            color = colors.inkMuted,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(PHOTO_ASPECT_RATIO)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF1A1E24)),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = fullState.bitmap
            when {
                bmp != null -> Image(
                    bitmap = bmp,
                    contentDescription = headerLabel,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("compare_photo_image_${photo?.id ?: 0}"),
                )
                !fullState.loading -> Text(
                    text = stringResource(R.string.photo_gallery_missing_file),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(8.dp),
                )
            }
        }
        if (photo != null) {
            Text(
                text = "${stringResource(photo.pose.labelRes())} · ${formatJalaliDate(photo.takenAt, zoneId)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold,
            )
        }
        Surface(
            onClick = onChangeClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .testTag(changeTag),
            shape = RoundedCornerShape(8.dp),
            color = colors.bgSubtle,
            border = BorderStroke(1.dp, colors.border),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Text(
                    text = stringResource(R.string.photo_compare_change_photo),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
