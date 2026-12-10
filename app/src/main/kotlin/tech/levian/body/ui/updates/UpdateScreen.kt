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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.ZoneId
import kotlinx.coroutines.launch
import tech.levian.body.BuildConfig
import tech.levian.body.R
import tech.levian.body.contract.UpdateService
import tech.levian.body.model.*
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Update screen wired to the A7 UpdateService contract (UPD-01..UPD-03):
 * - automaticChecks switch
 * - latestCheck observation
 * - Every UpdateCheck (UpToDate, Available, Offline, Failed) & DownloadResult (Verified, HashMismatch, Failed)
 * - Verified install(info) handoff with every InstallerResult (OPENED, PERMISSION_REQUIRED, INVALID_APK, UNAVAILABLE)
 * - installPermission() re-read on ON_RESUME + openInstallSettings()
 * - Plain Persian sentences only (never exposes file paths or raw hashes to the owner)
 */
@Composable
fun UpdateScreen(
    updates: UpdateService,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    zoneId: ZoneId = ZoneId.systemDefault(),
    initialCheck: UpdateCheck? = null,
    initialDownload: DownloadResult? = null,
    initialInstallerResult: InstallerResult? = null,
) {
    val colors = BadansaziThemeTokens.colors
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val automaticChecks by updates.automaticChecks.collectAsState(initial = false)
    val latestCheck by updates.latestCheck.collectAsState(initial = null)

    var manualCheck by remember(initialCheck) { mutableStateOf(initialCheck) }
    val checkResult = manualCheck ?: latestCheck

    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var downloadResult by remember(initialDownload) { mutableStateOf(initialDownload) }
    var installerResult by remember(initialInstallerResult) { mutableStateOf(initialInstallerResult) }
    var openSettingsFailed by remember { mutableStateOf(false) }
    var installPermission by remember(updates) { mutableStateOf(updates.installPermission()) }

    // Re-read installPermission() whenever returning from Android system settings (A7 contract)
    DisposableEffect(lifecycleOwner, updates) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val refreshed = updates.installPermission()
                installPermission = refreshed
                if (refreshed == InstallPermission.ALLOWED && installerResult == InstallerResult.PERMISSION_REQUIRED) {
                    installerResult = null
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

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
            // Current version + automatic check toggle + manual check button
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bgElev)
                    .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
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

                // Automatic daily check toggle (UPD-01)
                Surface(
                    onClick = {
                        scope.launch { updates.setAutomaticChecks(!automaticChecks) }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("update_auto_check_toggle"),
                    shape = RoundedCornerShape(10.dp),
                    color = colors.bgSubtle,
                    border = BorderStroke(1.dp, if (automaticChecks) colors.accent else colors.border),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.update_auto_check_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.ink,
                            )
                            Text(
                                text = stringResource(R.string.update_auto_check_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkMuted,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (automaticChecks) colors.accent else colors.bgElev)
                                .border(1.dp, if (automaticChecks) colors.accent else colors.borderStrong, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = stringResource(if (automaticChecks) R.string.onb_style_on else R.string.onb_style_off),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (automaticChecks) colors.accentInk else colors.inkMuted,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                BadansaziPrimaryButton(
                    text = stringResource(
                        if (checking) R.string.update_checking
                        else R.string.update_check_button,
                    ),
                    enabled = !checking && !downloading && !installing,
                    onClick = {
                        scope.launch {
                            checking = true
                            downloadResult = null
                            installerResult = null
                            openSettingsFailed = false
                            try {
                                manualCheck = updates.check()
                                installPermission = updates.installPermission()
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
                        if (downloadResult !is DownloadResult.Verified) {
                            BadansaziPrimaryButton(
                                text = stringResource(
                                    if (downloading) R.string.update_downloading
                                    else R.string.update_download_button,
                                ),
                                enabled = !downloading && !checking && !installing,
                                onClick = {
                                    scope.launch {
                                        downloading = true
                                        downloadResult = null
                                        installerResult = null
                                        openSettingsFailed = false
                                        try {
                                            downloadResult = updates.download(info)
                                            installPermission = updates.installPermission()
                                        } finally {
                                            downloading = false
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("update_download_button"),
                            )
                        }
                    }

                    // DownloadResult + Verified Install handoff (no paths or raw hashes shown)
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
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.update_verified_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.easyInk,
                                )
                                Text(
                                    text = stringResource(R.string.update_verified_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.easyInk,
                                )

                                val needsPermission = installPermission == InstallPermission.REQUIRED ||
                                    installerResult == InstallerResult.PERMISSION_REQUIRED

                                if (needsPermission) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colors.warnBg)
                                            .border(1.dp, colors.warnBorder, RoundedCornerShape(10.dp))
                                            .padding(10.dp)
                                            .testTag("update_permission_card"),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.update_permission_required_title),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.warnInk,
                                        )
                                        Text(
                                            text = stringResource(R.string.update_permission_required_body),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.warnInk,
                                        )
                                        BadansaziSecondaryButton(
                                            text = stringResource(R.string.update_open_install_settings),
                                            onClick = {
                                                openSettingsFailed = !updates.openInstallSettings()
                                            },
                                            modifier = Modifier.testTag("update_open_settings_button"),
                                        )
                                        if (openSettingsFailed) {
                                            Text(
                                                text = stringResource(R.string.update_open_settings_failed),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.painInk,
                                                modifier = Modifier.testTag("update_open_settings_failed"),
                                            )
                                        }
                                    }
                                }

                                BadansaziPrimaryButton(
                                    text = stringResource(
                                        if (installing) R.string.update_installing
                                        else R.string.update_install_button,
                                    ),
                                    enabled = !installing && !downloading && !checking,
                                    onClick = {
                                        scope.launch {
                                            installing = true
                                            openSettingsFailed = false
                                            try {
                                                val result = updates.install(info)
                                                installerResult = result
                                                installPermission = updates.installPermission()
                                                if (result == InstallerResult.INVALID_APK) {
                                                    downloadResult = null
                                                }
                                            } finally {
                                                installing = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("update_install_button"),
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

                    // InstallerResult feedback card (covers OPENED, PERMISSION_REQUIRED, INVALID_APK, UNAVAILABLE)
                    installerResult?.let { result ->
                        val isPositive = result == InstallerResult.OPENED
                        val isWarning = result == InstallerResult.PERMISSION_REQUIRED
                        val bg = when {
                            isPositive -> colors.easyBg
                            isWarning -> colors.warnBg
                            else -> colors.painBg
                        }
                        val border = when {
                            isPositive -> colors.easyBorder
                            isWarning -> colors.warnBorder
                            else -> colors.painBorder
                        }
                        val ink = when {
                            isPositive -> colors.easyInk
                            isWarning -> colors.warnInk
                            else -> colors.painInk
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(bg)
                                .border(1.5.dp, border, RoundedCornerShape(12.dp))
                                .padding(14.dp)
                                .testTag("update_installer_result_${result.name}"),
                        ) {
                            Text(
                                text = stringResource(result.messageRes()),
                                style = MaterialTheme.typography.bodyMedium,
                                color = ink,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}
