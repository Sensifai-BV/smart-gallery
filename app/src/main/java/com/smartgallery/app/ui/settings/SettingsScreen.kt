package com.smartgallery.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoFilter
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartgallery.app.R
import com.smartgallery.app.data.preferences.UserPreferences
import com.smartgallery.app.data.repository.MediaRepository
import com.smartgallery.app.ui.theme.GalleryTypography
import com.smartgallery.app.ui.theme.LocalGalleryColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.smartgallery.app.domain.vault.EncryptedVaultManager
import java.io.File

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: MediaRepository,
    private val preferences: UserPreferences,
    private val vaultManager: EncryptedVaultManager
) : ViewModel() {

    val hideDuplicates: StateFlow<Boolean> = preferences.hideDuplicatesOnTimeline
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    var vaultProgress by mutableStateOf<Pair<Float, String>?>(null)
        private set

    fun setHideDuplicates(hide: Boolean) {
        viewModelScope.launch { preferences.setHideDuplicatesOnTimeline(hide) }
    }

    fun reindex() {
        viewModelScope.launch { repository.startIndexing(force = true) }
    }

    fun reclassify() {
        viewModelScope.launch { repository.reclassify() }
    }

    fun exportVault(
        destinationFile: File,
        password: String,
        onComplete: (Result<File>) -> Unit
    ) {
        viewModelScope.launch {
            vaultProgress = 0f to "Starting encryption..."
            val result = vaultManager.exportVault(destinationFile, password) { prog, msg ->
                vaultProgress = prog to msg
            }
            vaultProgress = null
            onComplete(result)
        }
    }

    fun restoreVault(
        sourceFile: File,
        password: String,
        onComplete: (Result<Int>) -> Unit
    ) {
        viewModelScope.launch {
            vaultProgress = 0f to "Starting decryption..."
            val result = vaultManager.restoreVault(sourceFile, password) { prog, msg ->
                vaultProgress = prog to msg
            }
            vaultProgress = null
            onComplete(result)
        }
    }

    fun offloadWebDav(
        endpointUrl: String,
        user: String,
        pass: String,
        vaultPassword: String,
        tempFile: File,
        onComplete: (Result<Unit>) -> Unit
    ) {
        viewModelScope.launch {
            vaultProgress = 0f to "Encrypting for WebDAV..."
            val exportResult = vaultManager.exportVault(tempFile, vaultPassword) { prog, msg ->
                vaultProgress = (prog * 0.5f) to msg
            }
            if (exportResult.isSuccess) {
                val uploadResult = vaultManager.offloadToWebDav(endpointUrl, user, pass, tempFile) { prog, msg ->
                    vaultProgress = (0.5f + prog * 0.5f) to msg
                }
                vaultProgress = null
                onComplete(uploadResult)
            } else {
                vaultProgress = null
                onComplete(Result.failure(exportResult.exceptionOrNull() ?: Exception("Export failed")))
            }
        }
    }
}

@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val colors = LocalGalleryColors.current
    val hideDuplicates by viewModel.hideDuplicates.collectAsStateWithLifecycle()

    var showExportDialog by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var showWebDavDialog by remember { mutableStateOf(false) }
    var messageDialogText by remember { mutableStateOf<String?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val tempFile = File(context.cacheDir, "imported_vault.sgvault")
                context.contentResolver.openInputStream(uri)?.use { inStream ->
                    tempFile.outputStream().use { outStream -> inStream.copyTo(outStream) }
                }
                showRestoreDialog = true
            } catch (e: Exception) {
                messageDialogText = "Failed to load vault file: ${e.message}"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
    ) {
        // Safe top header: Status bar + Cutout inset owner
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.statusBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = GalleryTypography.LargeTitle,
                color = colors.labelPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    bottom = contentPadding.calculateBottomPadding() + 16.dp,
                    start = 16.dp,
                    end = 16.dp
                ),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Section 1: Privacy Group
            Column {
                SectionHeader(stringResource(R.string.settings_privacy_title))
                GroupedContainer {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = stringResource(R.string.settings_privacy),
                            style = GalleryTypography.Subhead,
                            color = colors.labelSecondary
                        )
                    }
                }
            }

            // Section 2: Encrypted Vault & Cloud Offload (SensifAI Core Privacy Vision)
            Column {
                SectionHeader(stringResource(R.string.settings_vault_title))
                GroupedContainer {
                    val separator = colors.separator
                    Column {
                        SettingsActionRow(
                            icon = Icons.Outlined.Security,
                            title = stringResource(R.string.settings_vault_export),
                            subtitle = stringResource(R.string.settings_vault_export_sub),
                            onClick = { showExportDialog = true },
                            modifier = Modifier.drawBehind {
                                drawLine(
                                    color = separator,
                                    start = Offset(52.dp.toPx(), size.height),
                                    end = Offset(size.width, size.height),
                                    strokeWidth = 0.5.dp.toPx()
                                )
                            }
                        )

                        SettingsActionRow(
                            icon = Icons.Outlined.Download,
                            title = stringResource(R.string.settings_vault_restore),
                            subtitle = stringResource(R.string.settings_vault_restore_sub),
                            onClick = { filePickerLauncher.launch("*/*") },
                            modifier = Modifier.drawBehind {
                                drawLine(
                                    color = separator,
                                    start = Offset(52.dp.toPx(), size.height),
                                    end = Offset(size.width, size.height),
                                    strokeWidth = 0.5.dp.toPx()
                                )
                            }
                        )

                        SettingsActionRow(
                            icon = Icons.Outlined.CloudUpload,
                            title = stringResource(R.string.settings_vault_webdav),
                            subtitle = stringResource(R.string.settings_vault_webdav_sub),
                            onClick = { showWebDavDialog = true }
                        )
                    }
                }
            }

            // Section 3: Library & Timeline
            Column {
                SectionHeader(stringResource(R.string.nav_photos))
                GroupedContainer {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PhotoFilter,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.settings_hide_duplicates),
                                    style = GalleryTypography.Headline,
                                    color = colors.labelPrimary
                                )
                                Text(
                                    text = stringResource(R.string.settings_hide_duplicates_subtitle),
                                    style = GalleryTypography.Footnote,
                                    color = colors.labelSecondary
                                )
                            }
                        }
                        Switch(
                            checked = hideDuplicates,
                            onCheckedChange = viewModel::setHideDuplicates,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = colors.accent,
                                uncheckedThumbColor = Color.White,
                                uncheckedTrackColor = colors.tertiaryGrouped
                            )
                        )
                    }
                }
            }

            // Section 4: Maintenance & Tools
            Column {
                SectionHeader(stringResource(R.string.settings_maintenance))
                GroupedContainer {
                    val separator = colors.separator
                    Column {
                        SettingsActionRow(
                            icon = Icons.Outlined.Refresh,
                            title = stringResource(R.string.settings_reindex),
                            subtitle = stringResource(R.string.settings_reindex_body),
                            onClick = viewModel::reindex,
                            modifier = Modifier.drawBehind {
                                drawLine(
                                    color = separator,
                                    start = Offset(52.dp.toPx(), size.height),
                                    end = Offset(size.width, size.height),
                                    strokeWidth = 0.5.dp.toPx()
                                )
                            }
                        )

                        SettingsActionRow(
                            icon = Icons.Outlined.AutoAwesome,
                            title = stringResource(R.string.reclassify),
                            subtitle = stringResource(R.string.settings_reclassify_body),
                            onClick = viewModel::reclassify
                        )
                    }
                }
            }

            // Section 4: About & Sensifai Branding
            Column {
                SectionHeader(stringResource(R.string.settings_about_title))
                GroupedContainer {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://sensifai.com/"))
                                context.startActivity(intent)
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.accent.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.powered_by_sensifai),
                                style = GalleryTypography.Headline,
                                color = colors.labelPrimary
                            )
                            Text(
                                text = stringResource(R.string.sensifai_description),
                                style = GalleryTypography.Footnote,
                                color = colors.labelSecondary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.visit_sensifai),
                                style = GalleryTypography.FootnoteMedium,
                                color = colors.accent
                            )
                        }

                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForwardIos,
                            contentDescription = null,
                            tint = colors.labelTertiary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "${stringResource(R.string.app_name)} • ${stringResource(R.string.app_version)}",
                    style = GalleryTypography.Caption1,
                    color = colors.labelTertiary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    // Vault Export Dialog
    if (showExportDialog) {
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            shape = RoundedCornerShape(14.dp),
            containerColor = colors.surfaceCard,
            title = {
                Text(
                    text = stringResource(R.string.settings_vault_export),
                    style = GalleryTypography.Headline,
                    color = colors.labelPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_vault_desc),
                        style = GalleryTypography.Footnote,
                        color = colors.labelSecondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.secondaryGrouped)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (password.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.vault_password_hint),
                                    style = GalleryTypography.Body,
                                    color = colors.labelTertiary
                                )
                            }
                            BasicTextField(
                                value = password,
                                onValueChange = { password = it },
                                singleLine = true,
                                textStyle = GalleryTypography.Body.copy(color = colors.labelPrimary),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val pass = password.trim()
                        if (pass.length >= 6) {
                            showExportDialog = false
                            val exportFile = File(context.cacheDir, "SmartGallery_Backup_${System.currentTimeMillis()}.sgvault")
                            viewModel.exportVault(exportFile, pass) { res ->
                                if (res.isSuccess) {
                                    val file = res.getOrThrow()
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        file
                                    )
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/octet-stream"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(sendIntent, context.getString(R.string.settings_vault_export)))
                                    messageDialogText = context.getString(R.string.vault_export_success)
                                } else {
                                    messageDialogText = "Export failed: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Text(
                        text = stringResource(R.string.save),
                        style = GalleryTypography.Headline,
                        color = colors.accent
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showExportDialog = false },
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = GalleryTypography.Body,
                        color = colors.labelSecondary
                    )
                }
            }
        )
    }

    // Vault Restore Dialog
    if (showRestoreDialog) {
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRestoreDialog = false },
            shape = RoundedCornerShape(14.dp),
            containerColor = colors.surfaceCard,
            title = {
                Text(
                    text = stringResource(R.string.settings_vault_restore),
                    style = GalleryTypography.Headline,
                    color = colors.labelPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_vault_restore_sub),
                        style = GalleryTypography.Footnote,
                        color = colors.labelSecondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.secondaryGrouped)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (password.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.vault_password_hint),
                                    style = GalleryTypography.Body,
                                    color = colors.labelTertiary
                                )
                            }
                            BasicTextField(
                                value = password,
                                onValueChange = { password = it },
                                singleLine = true,
                                textStyle = GalleryTypography.Body.copy(color = colors.labelPrimary),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val pass = password.trim()
                        if (pass.isNotEmpty()) {
                            showRestoreDialog = false
                            val tempFile = File(context.cacheDir, "imported_vault.sgvault")
                            viewModel.restoreVault(tempFile, pass) { res ->
                                if (res.isSuccess) {
                                    val count = res.getOrThrow()
                                    messageDialogText = context.getString(R.string.vault_restore_success, count)
                                } else {
                                    messageDialogText = "Restore failed: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Text(
                        text = stringResource(R.string.next),
                        style = GalleryTypography.Headline,
                        color = colors.accent
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showRestoreDialog = false },
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = GalleryTypography.Body,
                        color = colors.labelSecondary
                    )
                }
            }
        )
    }

    // WebDAV Offload Dialog
    if (showWebDavDialog) {
        var url by remember { mutableStateOf("https://example.com/remote.php/webdav/") }
        var user by remember { mutableStateOf("") }
        var pass by remember { mutableStateOf("") }
        var vaultPass by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showWebDavDialog = false },
            shape = RoundedCornerShape(14.dp),
            containerColor = colors.surfaceCard,
            title = {
                Text(
                    text = stringResource(R.string.settings_vault_webdav),
                    style = GalleryTypography.Headline,
                    color = colors.labelPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.settings_vault_webdav_sub),
                        style = GalleryTypography.Footnote,
                        color = colors.labelSecondary
                    )

                    // WebDAV URL
                    BasicTextField(
                        value = url,
                        onValueChange = { url = it },
                        singleLine = true,
                        textStyle = GalleryTypography.Body.copy(color = colors.labelPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.secondaryGrouped)
                            .padding(10.dp)
                    )

                    // Username
                    BasicTextField(
                        value = user,
                        onValueChange = { user = it },
                        singleLine = true,
                        textStyle = GalleryTypography.Body.copy(color = colors.labelPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.secondaryGrouped)
                            .padding(10.dp)
                    )

                    // WebDAV Password
                    BasicTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        singleLine = true,
                        textStyle = GalleryTypography.Body.copy(color = colors.labelPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.secondaryGrouped)
                            .padding(10.dp)
                    )

                    // Vault Encryption Password
                    BasicTextField(
                        value = vaultPass,
                        onValueChange = { vaultPass = it },
                        singleLine = true,
                        textStyle = GalleryTypography.Body.copy(color = colors.labelPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.secondaryGrouped)
                            .padding(10.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (url.isNotBlank() && vaultPass.length >= 6) {
                            showWebDavDialog = false
                            val tempFile = File(context.cacheDir, "webdav_vault.sgvault")
                            viewModel.offloadWebDav(url.trim(), user.trim(), pass.trim(), vaultPass.trim(), tempFile) { res ->
                                if (res.isSuccess) {
                                    messageDialogText = context.getString(R.string.vault_webdav_success)
                                } else {
                                    messageDialogText = "WebDAV upload failed: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Text(
                        text = stringResource(R.string.vault_upload),
                        style = GalleryTypography.Headline,
                        color = colors.accent
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showWebDavDialog = false },
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = GalleryTypography.Body,
                        color = colors.labelSecondary
                    )
                }
            }
        )
    }

    // Progress Dialog
    viewModel.vaultProgress?.let { (prog, msg) ->
        AlertDialog(
            onDismissRequest = {},
            shape = RoundedCornerShape(14.dp),
            containerColor = colors.surfaceCard,
            title = {
                Text(
                    text = stringResource(R.string.settings_vault_title),
                    style = GalleryTypography.Headline,
                    color = colors.labelPrimary
                )
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                ) {
                    CircularProgressIndicator(color = colors.accent)
                    Text(
                        text = msg,
                        style = GalleryTypography.Body,
                        color = colors.labelSecondary
                    )
                }
            },
            confirmButton = {}
        )
    }

    // Message / Result Alert Dialog
    messageDialogText?.let { msg ->
        AlertDialog(
            onDismissRequest = { messageDialogText = null },
            shape = RoundedCornerShape(14.dp),
            containerColor = colors.surfaceCard,
            title = {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = GalleryTypography.Headline,
                    color = colors.labelPrimary
                )
            },
            text = {
                Text(
                    text = msg,
                    style = GalleryTypography.Body,
                    color = colors.labelPrimary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { messageDialogText = null },
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Text(
                        text = stringResource(android.R.string.ok),
                        style = GalleryTypography.Headline,
                        color = colors.accent
                    )
                }
            }
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    val colors = LocalGalleryColors.current
    Text(
        text = text,
        style = GalleryTypography.FootnoteMedium,
        color = colors.labelSecondary,
        modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun GroupedContainer(
    content: @Composable () -> Unit
) {
    val colors = LocalGalleryColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceCard)
    ) {
        content()
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalGalleryColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(22.dp)
            )
            Column {
                Text(
                    text = title,
                    style = GalleryTypography.Headline,
                    color = colors.labelPrimary
                )
                Text(
                    text = subtitle,
                    style = GalleryTypography.Footnote,
                    color = colors.labelSecondary
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowForwardIos,
            contentDescription = null,
            tint = colors.labelTertiary,
            modifier = Modifier.size(14.dp)
        )
    }
}
