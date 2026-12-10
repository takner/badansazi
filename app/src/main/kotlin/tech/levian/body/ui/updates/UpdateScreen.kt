package tech.levian.body.ui.updates

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import kotlinx.coroutines.launch
import tech.levian.body.BuildConfig
import tech.levian.body.R
import tech.levian.body.contract.UpdateService
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Update screen (UPD-01..UPD-03):
 * - Renders every UpdateCheck state (UpToDate, Available, Offline, Failed)
 * - Renders every DownloadResult state (Verified, HashMismatch, Failed)
 * - Plain Persian copy for every UpdateFailure
 */
@Composable
fun UpdateScreen(
    updates: UpdateService,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    zoneId: ZoneId = ZoneId.systemDefault(),
    initialCheck: UpdateCheck? = null,
    initialDownload: DownloadResult? = null,
) {
    val colors = BadansaziThemeTokens.colors
    val scope = rememberCoroutineScope()

    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var checkResult by remember(initialCheck) { mutableStateOf(initialCheck) }
    var downloadResult by remember(initialDownload) { mutableStateOf(initialDownload) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("update_screen"),
    ) {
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
                    .testTag("update_back_button"),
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
                text = stringResource(R.string.update_screen_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(14.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Current version + privacy guarantee
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bgElev)
                    .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.settings_version_label,
                        toPersianDigits(BuildConfig.VERSION_NAME),
                        formatPersianInt(BuildConfig.VERSION_CODE),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                )
                Text(
                    text = stringResource(R.string.update_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )
                BadansaziPrimaryButton(
                    text = stringResource(
                        if (checking) R.string.update_checking
                        else R.string.update_check_button,
                    ),
                    enabled = !checking && !downloading,
                    onClick = {
                        scope.launch {
                            checking = true
                            downloadResult = null
                            try {
                                checkResult = updates.check()
                            } finally {
                                checking = false
                            }
                        }
                    },
                    modifier = Modifier.testTag("update_check_button"),
                )
            }

            // UpdateCheck result card
            when (val res = checkResult) {
                null -> Unit
                UpdateCheck.UpToDate -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.easyBg)
                            .border(1.5.dp, colors.easyBorder, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                            .testTag("update_status_uptodate"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.update_uptodate_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.easyInk,
                        )
                        Text(
                            text = stringResource(R.string.update_uptodate_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.easyInk,
                        )
                    }
                }
                UpdateCheck.Offline -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.bgElev)
                            .border(1.dp, colors.borderStrong, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                            .testTag("update_status_offline"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.update_offline_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.update_offline_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                    }
                }
                is UpdateCheck.Failed -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.painBg)
                            .border(1.5.dp, colors.painBorder, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                            .testTag("update_status_failed"),
                    ) {
                        Text(
                            text = stringResource(res.cause.messageRes()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.painInk,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                is UpdateCheck.Available -> {
                    val info = res.info
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.bgElev)
                            .border(1.5.dp, colors.accent, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                            .testTag("update_status_available"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.update_available_title, toPersianDigits(info.versionName)),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(
                                R.string.update_available_meta,
                                formatPersianInt(info.versionCode),
                                formatFileSize(info.sizeBytes),
                                formatJalaliDate(info.releasedAt, zoneId),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                        )
                        if (info.notesFa.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.update_available_notes_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.ink,
                            )
                            Text(
                                text = info.notesFa,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.ink,
                            )
                        }
                        val shortHash = if (info.sha256.length > 16) {
                            "${info.sha256.take(8)}…${info.sha256.takeLast(8)}"
                        } else {
                            info.sha256
                        }
                        Text(
                            text = stringResource(R.string.update_available_sha_label, shortHash),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted,
                        )
                        BadansaziPrimaryButton(
                            text = stringResource(
                                if (downloading) R.string.update_downloading
                                else R.string.update_download_button,
                            ),
                            enabled = !downloading && !checking,
                            onClick = {
                                scope.launch {
                                    downloading = true
                                    downloadResult = null
                                    try {
                                        downloadResult = updates.download(info)
                                    } finally {
                                        downloading = false
                                    }
                                }
                            },
                            modifier = Modifier.testTag("update_download_button"),
                        )
                    }
                }
            }

            // DownloadResult card
            when (val dl = downloadResult) {
                null -> Unit
                is DownloadResult.Verified -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.easyBg)
                            .border(1.5.dp, colors.easyBorder, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                            .testTag("update_download_verified"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.update_verified_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.easyInk,
                        )
                        Text(
                            text = stringResource(R.string.update_verified_body, "\u2066${dl.path}\u2069"),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.easyInk,
                        )
                    }
                }
                DownloadResult.HashMismatch -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.painBg)
                            .border(1.5.dp, colors.painBorder, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                            .testTag("update_download_hash_mismatch"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.update_hash_mismatch_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.painInk,
                        )
                        Text(
                            text = stringResource(R.string.update_hash_mismatch_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.painInk,
                        )
                    }
                }
                is DownloadResult.Failed -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.painBg)
                            .border(1.5.dp, colors.painBorder, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                            .testTag("update_download_failed"),
                    ) {
                        Text(
                            text = stringResource(dl.cause.messageRes()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.painInk,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
