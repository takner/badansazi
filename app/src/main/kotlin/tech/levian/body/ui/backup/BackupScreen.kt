package tech.levian.body.ui.backup

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import kotlinx.coroutines.launch
import tech.levian.body.R
import tech.levian.body.contract.BackupService
import tech.levian.body.model.*
import tech.levian.body.platform.BackupDocuments
import tech.levian.body.ui.components.BadansaziPrimaryButton
import tech.levian.body.ui.components.BadansaziSecondaryButton
import tech.levian.body.ui.format.*
import tech.levian.body.ui.theme.BadansaziThemeTokens

/**
 * Encrypted Backup & Restore screen using Android Storage Access Framework (BAK-01..BAK-07):
 * - Export: password entered twice + explicit non-recoverable warning + SAF document picker
 * - Restore: SAF open picker + password + mandatory inspect preview (date & counts) + explicit confirmation
 * - Plain Persian errors for every BackupFailure value including PREVIEW_REQUIRED
 */
@Composable
fun BackupScreen(
    backup: BackupService,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    zoneId: ZoneId = ZoneId.systemDefault(),
    onRequestCreateDocument: (((String) -> Unit) -> Unit)? = null,
    onRequestOpenDocument: (((String) -> Unit) -> Unit)? = null,
    restoreOnly: Boolean = false,
    onRestored: () -> Unit = {},
) {
    val colors = BadansaziThemeTokens.colors
    val scope = rememberCoroutineScope()
    val reminderDue by backup.reminderDue.collectAsState(initial = false)

    // Export state
    var exportPass1 by remember { mutableStateOf("") }
    var exportPass2 by remember { mutableStateOf("") }
    var showExportPass by remember { mutableStateOf(false) }
    var includePhotos by remember { mutableStateOf(true) }
    var exporting by remember { mutableStateOf(false) }
    @StringRes var exportErrorRes by remember { mutableStateOf<Int?>(null) }
    var exportedInfo by remember { mutableStateOf<BackupInfo?>(null) }

    // Restore state
    var restoreSourceUri by remember { mutableStateOf<String?>(null) }
    var restorePass by remember { mutableStateOf("") }
    var showRestorePass by remember { mutableStateOf(false) }
    var inspecting by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(false) }
    var inspectedInfo by remember { mutableStateOf<BackupInfo?>(null) }
    var restoredInfo by remember { mutableStateOf<BackupInfo?>(null) }
    @StringRes var restoreErrorRes by remember { mutableStateOf<Int?>(null) }

    fun performExport(targetUri: String) {
        scope.launch {
            exporting = true
            exportErrorRes = null
            exportedInfo = null
            val chars = exportPass1.toCharArray()
            try {
                when (val result = backup.export(targetUri, chars, includePhotos)) {
                    is BackupResult.Exported -> {
                        exportedInfo = result.info
                        exportPass1 = ""
                        exportPass2 = ""
                    }
                    is BackupResult.Failed -> {
                        exportErrorRes = result.cause.messageRes()
                    }
                }
            } finally {
                chars.fill('\u0000')
                exporting = false
            }
        }
    }

    val createLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data?.toString()
            if (uri != null) performExport(uri)
        }
    }

    val openLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data?.toString()
            if (uri != null) {
                restoreSourceUri = uri
                inspectedInfo = null
                restoredInfo = null
                restoreErrorRes = null
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.accent,
        unfocusedBorderColor = colors.borderStrong,
        focusedTextColor = colors.ink,
        unfocusedTextColor = colors.ink,
        focusedLabelColor = colors.accent,
        unfocusedLabelColor = colors.inkMuted,
        cursorColor = colors.accent,
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag("backup_screen"),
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
                    .testTag("backup_back_button"),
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
                text = stringResource(R.string.backup_screen_title),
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
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // BAK-06 reminder banner
            if (reminderDue && !restoreOnly) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.warnBg)
                        .border(1.5.dp, colors.warnBorder, RoundedCornerShape(10.dp))
                        .padding(12.dp)
                        .testTag("backup_reminder_banner"),
                ) {
                    Text(
                        text = stringResource(R.string.backup_reminder_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warnInk,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // --- EXPORT CARD ---
            if (!restoreOnly) Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bgElev)
                    .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(14.dp)
                    .testTag("backup_export_card"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.backup_export_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )

                // BAK-07 non-recoverable password warning
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.warnBg)
                        .border(1.dp, colors.warnBorder, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                        .testTag("backup_password_warning"),
                ) {
                    Text(
                        text = stringResource(R.string.backup_password_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warnInk,
                        fontWeight = FontWeight.Bold,
                    )
                }

                OutlinedTextField(
                    value = exportPass1,
                    onValueChange = {
                        exportPass1 = it
                        exportErrorRes = null
                    },
                    label = { Text(stringResource(R.string.backup_password_label)) },
                    singleLine = true,
                    visualTransformation = if (showExportPass) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_export_password_1"),
                )

                OutlinedTextField(
                    value = exportPass2,
                    onValueChange = {
                        exportPass2 = it
                        exportErrorRes = null
                    },
                    label = { Text(stringResource(R.string.backup_password_confirm_label)) },
                    singleLine = true,
                    visualTransformation = if (showExportPass) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_export_password_2"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = { includePhotos = !includePhotos },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .testTag("backup_include_photos_toggle"),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.bgSubtle,
                        border = BorderStroke(1.dp, if (includePhotos) colors.accent else colors.border),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.backup_include_photos),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.ink,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = stringResource(if (includePhotos) R.string.onb_style_on else R.string.onb_style_off),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (includePhotos) colors.accent else colors.inkMuted,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        onClick = { showExportPass = !showExportPass },
                        modifier = Modifier.heightIn(min = 42.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.bgSubtle,
                        border = BorderStroke(1.dp, colors.border),
                    ) {
                        Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(
                                    if (showExportPass) R.string.backup_password_hide
                                    else R.string.backup_password_show,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.ink,
                            )
                        }
                    }
                }

                exportErrorRes?.let { res ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.painBg)
                            .border(1.dp, colors.painBorder, RoundedCornerShape(8.dp))
                            .padding(10.dp)
                            .testTag("backup_export_error"),
                    ) {
                        Text(
                            text = stringResource(res),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.painInk,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                exportedInfo?.let { info ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.easyBg)
                            .border(1.dp, colors.easyBorder, RoundedCornerShape(8.dp))
                            .padding(10.dp)
                            .testTag("backup_export_success"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (!info.photosIncluded) {
                            Text(stringResource(R.string.backup_without_photos), style = MaterialTheme.typography.bodySmall, color = colors.easyInk)
                        }
                        Text(
                            text = stringResource(R.string.backup_export_success_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.easyInk,
                        )
                        Text(
                            text = stringResource(
                                R.string.backup_info_summary,
                                formatJalaliDateTime(info.createdAt, zoneId),
                                formatPersianInt(info.sessionCount),
                                formatPersianInt(info.setCount),
                                formatPersianInt(info.photoCount),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.easyInk,
                        )
                    }
                }

                BadansaziPrimaryButton(
                    text = stringResource(
                        if (exporting) R.string.backup_export_working
                        else R.string.backup_export_button,
                    ),
                    enabled = !exporting,
                    onClick = {
                        exportErrorRes = null
                        exportedInfo = null
                        when {
                            exportPass1.isEmpty() -> {
                                exportErrorRes = R.string.backup_fail_empty_password
                            }
                            exportPass1 != exportPass2 -> {
                                exportErrorRes = R.string.backup_export_mismatch
                            }
                            onRequestCreateDocument != null -> {
                                onRequestCreateDocument(::performExport)
                            }
                            else -> {
                                val launched = runCatching {
                                    createLauncher.launch(BackupDocuments.create())
                                }.isSuccess
                                if (!launched) exportErrorRes = R.string.backup_picker_unavailable
                            }
                        }
                    },
                    modifier = Modifier.testTag("backup_export_button"),
                )
            }

            // --- RESTORE CARD ---
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bgElev)
                    .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(14.dp)
                    .testTag("backup_restore_card"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.backup_restore_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )
                Text(
                    text = stringResource(R.string.backup_restore_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )

                BadansaziSecondaryButton(
                    text = stringResource(R.string.backup_pick_file_button),
                    enabled = !inspecting && !restoring,
                    onClick = {
                        restoreErrorRes = null
                        if (onRequestOpenDocument != null) {
                            onRequestOpenDocument { uri ->
                                restoreSourceUri = uri
                                inspectedInfo = null
                                restoredInfo = null
                                restoreErrorRes = null
                            }
                        } else {
                            val launched = runCatching {
                                openLauncher.launch(BackupDocuments.open())
                            }.isSuccess
                            if (!launched) restoreErrorRes = R.string.backup_picker_unavailable
                        }
                    },
                    modifier = Modifier.testTag("backup_pick_file_button"),
                )

                if (restoreSourceUri != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.accentSoft)
                            .border(1.dp, colors.accent, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("backup_file_selected_badge"),
                    ) {
                        Text(
                            text = stringResource(R.string.backup_file_selected),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.ink,
                        )
                    }
                }

                OutlinedTextField(
                    value = restorePass,
                    onValueChange = {
                        restorePass = it
                        inspectedInfo = null
                        restoreErrorRes = null
                    },
                    label = { Text(stringResource(R.string.backup_restore_password_label)) },
                    singleLine = true,
                    visualTransformation = if (showRestorePass) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_restore_password"),
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Surface(
                        onClick = { showRestorePass = !showRestorePass },
                        modifier = Modifier.heightIn(min = 38.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.bgSubtle,
                        border = BorderStroke(1.dp, colors.border),
                    ) {
                        Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(
                                    if (showRestorePass) R.string.backup_password_hide
                                    else R.string.backup_password_show,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.ink,
                            )
                        }
                    }
                }

                BadansaziSecondaryButton(
                    text = stringResource(
                        if (inspecting) R.string.backup_inspect_working
                        else R.string.backup_inspect_button,
                    ),
                    enabled = !inspecting && !restoring,
                    onClick = {
                        val src = restoreSourceUri
                        if (src == null) {
                            restoreErrorRes = R.string.backup_fail_file_unavailable
                            return@BadansaziSecondaryButton
                        }
                        if (restorePass.isEmpty()) {
                            restoreErrorRes = R.string.backup_fail_empty_password
                            return@BadansaziSecondaryButton
                        }
                        scope.launch {
                            inspecting = true
                            restoreErrorRes = null
                            inspectedInfo = null
                            restoredInfo = null
                            val chars = restorePass.toCharArray()
                            try {
                                when (val res = backup.inspect(src, chars)) {
                                    is InspectResult.Valid -> inspectedInfo = res.info
                                    is InspectResult.Failed -> restoreErrorRes = res.cause.messageRes()
                                }
                            } finally {
                                chars.fill('\u0000')
                                inspecting = false
                            }
                        }
                    },
                    modifier = Modifier.testTag("backup_inspect_button"),
                )

                // Mandatory inspect preview card before explicit confirmation (BAK-03)
                inspectedInfo?.let { info ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.warnBg)
                            .border(1.5.dp, colors.warnBorder, RoundedCornerShape(10.dp))
                            .padding(12.dp)
                            .testTag("backup_inspect_preview"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!info.photosIncluded) {
                            Text(stringResource(R.string.restore_without_photos), style = MaterialTheme.typography.bodySmall, color = colors.warnInk)
                        }
                        Text(
                            text = stringResource(R.string.backup_preview_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.warnInk,
                        )
                        Text(
                            text = stringResource(
                                R.string.backup_preview_counts,
                                formatJalaliDateTime(info.createdAt, zoneId),
                                formatPersianInt(info.sessionCount),
                                formatPersianInt(info.setCount),
                                formatPersianInt(info.photoCount),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.warnInk,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(R.string.backup_preview_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.warnInk,
                        )
                        BadansaziPrimaryButton(
                            text = stringResource(
                                if (restoring) R.string.backup_restore_working
                                else R.string.backup_confirm_restore_button,
                            ),
                            enabled = !restoring,
                            onClick = {
                                val src = restoreSourceUri ?: return@BadansaziPrimaryButton
                                scope.launch {
                                    restoring = true
                                    restoreErrorRes = null
                                    val chars = restorePass.toCharArray()
                                    try {
                                        when (val res = backup.restore(src, chars)) {
                                            is RestoreResult.Restored -> {
                                                restoredInfo = res.info
                                                inspectedInfo = null
                                                restorePass = ""
                                                onRestored()
                                            }
                                            is RestoreResult.Failed -> {
                                                restoreErrorRes = res.cause.messageRes()
                                            }
                                        }
                                    } finally {
                                        chars.fill('\u0000')
                                        restoring = false
                                    }
                                }
                            },
                            modifier = Modifier.testTag("backup_confirm_restore_button"),
                        )
                    }
                }

                restoreErrorRes?.let { res ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.painBg)
                            .border(1.dp, colors.painBorder, RoundedCornerShape(8.dp))
                            .padding(10.dp)
                            .testTag("backup_restore_error"),
                    ) {
                        Text(
                            text = stringResource(res),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.painInk,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                restoredInfo?.let { info ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.easyBg)
                            .border(1.dp, colors.easyBorder, RoundedCornerShape(8.dp))
                            .padding(10.dp)
                            .testTag("backup_restore_success"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (!info.photosIncluded) {
                            Text(stringResource(R.string.backup_without_photos), style = MaterialTheme.typography.bodySmall, color = colors.easyInk)
                        }
                        Text(
                            text = stringResource(R.string.backup_restore_success_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.easyInk,
                        )
                        Text(
                            text = stringResource(
                                R.string.backup_info_summary,
                                formatJalaliDateTime(info.createdAt, zoneId),
                                formatPersianInt(info.sessionCount),
                                formatPersianInt(info.setCount),
                                formatPersianInt(info.photoCount),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.easyInk,
                        )
                    }
                }
            }
        }
    }
}
