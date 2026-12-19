package com.example.ui.screens.apktool

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import com.example.ui.components.StudioDropdownMenu
import com.example.ui.components.StudioMenuDivider
import com.example.ui.components.StudioMenuOptionRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.TechnicalLtrText
import com.example.data.apktool.java.BinaryXmlEditorEngine
import com.example.data.tr
import com.example.model.ApkQuickEditData
import com.example.model.SigningKeyInfo
import com.example.ui.components.GlassCard
import com.example.ui.components.SoftChip
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioDialog
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioTheme
import java.io.File
import kotlin.random.Random

private val SDK_VERSION_LABELS = mapOf(
    21 to "21 (Android 5.0 Lollipop)",
    22 to "22 (Android 5.1 Lollipop)",
    23 to "23 (Android 6.0 Marshmallow)",
    24 to "24 (Android 7.0 Nougat)",
    25 to "25 (Android 7.1 Nougat)",
    26 to "26 (Android 8.0 Oreo)",
    27 to "27 (Android 8.1 Oreo)",
    28 to "28 (Android 9 Pie)",
    29 to "29 (Android 10)",
    30 to "30 (Android 11)",
    31 to "31 (Android 12)",
    32 to "32 (Android 12L)",
    33 to "33 (Android 13)",
    34 to "34 (Android 14)",
    35 to "35 (Android 15)",
    36 to "36 (Android 16 Baklava)"
)

private val COMMON_PERMISSIONS = listOf(
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.CAMERA",
    "android.permission.RECORD_AUDIO",
    "android.permission.ACCESS_FINE_LOCATION",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.VIBRATE",
    "android.permission.WAKE_LOCK",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.REQUEST_INSTALL_PACKAGES",
    "android.permission.RECEIVE_BOOT_COMPLETED"
)

@Composable
fun ApkQuickEditPanel(
    data: ApkQuickEditData,
    customIconFile: File?,
    signingKeys: List<SigningKeyInfo>,
    signEnabled: Boolean = true,
    sharedSelectedKey: SigningKeyInfo? = null,
    sharedPassword: String = "",
    onSelectSharedKey: (SigningKeyInfo?) -> Unit = {},
    onSharedPasswordChange: (String) -> Unit = {},
    onPickCustomIcon: (Uri) -> Unit,
    onClearCustomIcon: () -> Unit,
    onNavigateSigningWizard: () -> Unit,
    onCancel: () -> Unit,
    onSave: (BinaryXmlEditorEngine.QuickEditSpec, Boolean, SigningKeyInfo?, String) -> Unit,
    onShowMessage: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = StudioTheme.palette
    var appName by remember(data.sourceApkPath, data.appName) { mutableStateOf(data.appName) }
    var packageName by remember(data.sourceApkPath, data.packageName) { mutableStateOf(data.packageName) }
    var versionName by remember(data.sourceApkPath, data.versionName) { mutableStateOf(data.versionName) }
    var versionCodeText by remember(data.sourceApkPath, data.versionCode) { mutableStateOf(data.versionCode.toString()) }
    var minSdk by remember(data.sourceApkPath, data.minSdk) { mutableIntStateOf(data.minSdk.coerceIn(21, 36)) }
    var targetSdk by remember(data.sourceApkPath, data.targetSdk) { mutableIntStateOf(data.targetSdk.coerceIn(24, 36)) }
    var installLocation by remember(data.sourceApkPath, data.installLocation) { mutableIntStateOf(data.installLocation) }
    var debuggable by remember(data.sourceApkPath, data.debuggable) { mutableStateOf(data.debuggable) }
    var adaptTv by remember(data.sourceApkPath, data.androidTvAdapted) { mutableStateOf(data.androidTvAdapted) }

    // 0 = Don't sign, 1 = Quick Dev EC-P256, 2+ = signingKeys[idx - 2]
    var signModeIndex by remember(signEnabled, sharedSelectedKey?.keystoreFileName, signingKeys.size) {
        mutableIntStateOf(
            when {
                !signEnabled -> 0
                sharedSelectedKey != null -> {
                    val idx = signingKeys.indexOfFirst { it.keystoreFileName == sharedSelectedKey.keystoreFileName }
                    if (idx >= 0) idx + 2 else 1
                }
                else -> 1
            }
        )
    }
    var signingPassword by remember(sharedPassword) { mutableStateOf(sharedPassword) }

    val permissions = remember(data.sourceApkPath, data.permissions) {
        mutableStateListOf<String>().apply { addAll(data.permissions) }
    }
    var showPermissionsDialog by remember { mutableStateOf(false) }

    var showMinSdkMenu by remember { mutableStateOf(false) }
    var showTargetSdkMenu by remember { mutableStateOf(false) }
    var showInstallLocMenu by remember { mutableStateOf(false) }
    var showSigMenu by remember { mutableStateOf(false) }

    val iconPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickCustomIcon(uri)
    }

    val customIconBitmap = remember(customIconFile?.absolutePath, customIconFile?.lastModified()) {
        customIconFile?.takeIf { it.isFile }?.let {
            runCatching { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }.getOrNull()
        }
    }

    GlassCard(
        glowAccent = p.cyan,
        contentPadding = PaddingValues(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("apk_quick_edit_panel")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("Quick Edit"), style = MaterialTheme.typography.titleLarge, color = p.text)
            StatusPill(text = data.sourceApkName, color = p.cyan)
        }

        Spacer(Modifier.height(12.dp))
        // Launcher icon preview & Photo Picker replacement
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(p.elevated)
                .border(1.dp, p.border, RoundedCornerShape(16.dp))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.primary.copy(alpha = 0.14f))
                    .border(1.dp, p.cyan.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (customIconBitmap != null) {
                    Image(
                        bitmap = customIconBitmap,
                        contentDescription = tr("Change Icon"),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(56.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Android,
                        contentDescription = null,
                        tint = p.cyan,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = customIconFile?.name ?: "@mipmap/ic_launcher",
                    style = MaterialTheme.typography.labelLarge,
                    color = p.text,
                    fontFamily = JetBrainsMonoFontFamily,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    SoftChip(
                        label = "Change Icon",
                        selected = true,
                        icon = Icons.Rounded.Image,
                        onClick = {
                            iconPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("quick_edit_change_icon_btn")
                    )
                    if (customIconFile != null) {
                        SoftChip(
                            label = "Reset Icon",
                            selected = false,
                            onClick = onClearCustomIcon
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = appName,
            onValueChange = { appName = it },
            label = { Text(tr("App name")) },
            supportingText = if (appName.trim().startsWith("@0x")) {
                { Text(tr("Resource reference preserved — type custom name to replace"), color = p.cyan) }
            } else null,
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("quick_edit_app_name")
        )

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = packageName,
                onValueChange = { packageName = it },
                label = { Text(tr("Package name")) },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("quick_edit_package_name")
            )
            IconButton(
                onClick = {
                    val words = listOf("nova", "pulse", "tk", "zen", "aura", "forge", "orbit", "core")
                    packageName = "com.${words.random()}.${words.random()}${Random.nextInt(10, 99)}"
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.elevated)
                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                    .testTag("quick_edit_randomize_pkg")
            ) {
                Icon(Icons.Rounded.Casino, contentDescription = "Randomize Package", tint = p.cyan)
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = versionName,
            onValueChange = { versionName = it },
            label = { Text(tr("Version name")) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("quick_edit_version_name")
        )

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = versionCodeText,
                onValueChange = { ch -> versionCodeText = ch.filter { it.isDigit() } },
                label = { Text(tr("Version code")) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("quick_edit_version_code")
            )
            IconButton(
                onClick = {
                    val cur = versionCodeText.toLongOrNull() ?: 1L
                    versionCodeText = (cur + 1L).toString()
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.elevated)
                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                    .testTag("quick_edit_bump_vcode")
            ) {
                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Increment Version Code", tint = p.cyan)
            }
        }

        Spacer(Modifier.height(10.dp))
        // Min SDK Dropdown
        SdkDropdownField(
            title = tr("Min SDK version"),
            selectedLabel = SDK_VERSION_LABELS[minSdk] ?: minSdk.toString(),
            expanded = showMinSdkMenu,
            onExpand = { showMinSdkMenu = true },
            onDismiss = { showMinSdkMenu = false }
        ) {
            (21..36).forEachIndexed { idx, sdk ->
                StudioMenuOptionRow(
                    title = SDK_VERSION_LABELS[sdk] ?: sdk.toString(),
                    leadingIcon = Icons.Rounded.Android,
                    badge = "API $sdk",
                    accent = p.cyan,
                    selected = minSdk == sdk,
                    index = idx,
                    onClick = {
                        minSdk = sdk
                        showMinSdkMenu = false
                    }
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        // Target SDK Dropdown
        SdkDropdownField(
            title = tr("Target SDK version"),
            selectedLabel = SDK_VERSION_LABELS[targetSdk] ?: targetSdk.toString(),
            expanded = showTargetSdkMenu,
            onExpand = { showTargetSdkMenu = true },
            onDismiss = { showTargetSdkMenu = false }
        ) {
            (24..36).forEachIndexed { idx, sdk ->
                StudioMenuOptionRow(
                    title = SDK_VERSION_LABELS[sdk] ?: sdk.toString(),
                    leadingIcon = Icons.Rounded.Android,
                    badge = "API $sdk",
                    accent = p.primary,
                    selected = targetSdk == sdk,
                    index = idx,
                    onClick = {
                        targetSdk = sdk
                        showTargetSdkMenu = false
                    }
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        val installLocLabel = when (installLocation) {
            0 -> tr("Auto (system decides)")
            1 -> tr("Internal only")
            2 -> tr("Prefer external")
            else -> tr("Not set")
        }
        SdkDropdownField(
            title = tr("Install location"),
            selectedLabel = installLocLabel,
            expanded = showInstallLocMenu,
            onExpand = { showInstallLocMenu = true },
            onDismiss = { showInstallLocMenu = false }
        ) {
            listOf(
                -1 to tr("Not set"),
                0 to tr("Auto (system decides)"),
                1 to tr("Internal only"),
                2 to tr("Prefer external")
            ).forEachIndexed { idx, (value, label) ->
                StudioMenuOptionRow(
                    title = label,
                    leadingIcon = Icons.Rounded.Settings,
                    badge = if (value >= 0) "$value" else null,
                    accent = p.cyan,
                    selected = installLocation == value,
                    index = idx,
                    onClick = {
                        installLocation = value
                        showInstallLocMenu = false
                    }
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        val selectedVaultKey = if (signModeIndex >= 2) signingKeys.getOrNull(signModeIndex - 2) else null
        val sigLabel = when {
            signModeIndex == 0 -> tr("Don't sign")
            selectedVaultKey != null -> "Vault: ${selectedVaultKey.alias}"
            else -> "Quick Dev EC-P256"
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                SdkDropdownField(
                    title = tr("Select a signature file"),
                    selectedLabel = sigLabel,
                    expanded = showSigMenu,
                    onExpand = { showSigMenu = true },
                    onDismiss = { showSigMenu = false }
                ) {
                    StudioMenuOptionRow(
                        title = tr("Don't sign"),
                        subtitle = tr("Output unsigned archive"),
                        leadingIcon = Icons.Rounded.Security,
                        accent = p.warning,
                        selected = signModeIndex == 0,
                        index = 0,
                        onClick = {
                            signModeIndex = 0
                            showSigMenu = false
                        }
                    )
                    StudioMenuOptionRow(
                        title = "Quick Dev EC-P256",
                        subtitle = tr("Built-in debug signing key"),
                        leadingIcon = Icons.Rounded.VerifiedUser,
                        badge = "DEV",
                        accent = p.cyan,
                        selected = signModeIndex == 1,
                        index = 1,
                        onClick = {
                            signModeIndex = 1
                            onSelectSharedKey(null)
                            showSigMenu = false
                        }
                    )
                    if (signingKeys.isNotEmpty()) {
                        StudioMenuDivider(accent = p.success)
                    }
                    signingKeys.forEachIndexed { idx, key ->
                        StudioMenuOptionRow(
                            title = "Vault: ${key.alias}",
                            subtitle = key.algorithm,
                            leadingIcon = Icons.Rounded.VerifiedUser,
                            badge = "KEY",
                            accent = p.success,
                            selected = signModeIndex == idx + 2,
                            index = idx + 2,
                            onClick = {
                                signModeIndex = idx + 2
                                onSelectSharedKey(key)
                                showSigMenu = false
                            }
                        )
                    }
                }
            }
            IconButton(
                onClick = onNavigateSigningWizard,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.elevated)
                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = "Signing Keys", tint = p.cyan)
            }
        }

        if (selectedVaultKey != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = signingPassword,
                onValueChange = {
                    signingPassword = it
                    onSharedPasswordChange(it)
                },
                label = { Text(tr("Password for ${selectedVaultKey.alias}")) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(Modifier.height(8.dp))
        QuickEditCheckboxRow(
            label = tr("Set APK as debuggable"),
            checked = debuggable,
            onToggle = { debuggable = it },
            tag = "quick_edit_debuggable_cb"
        )
        Spacer(Modifier.height(6.dp))
        QuickEditCheckboxRow(
            label = tr("Adapt for Android TV"),
            checked = adaptTv,
            onToggle = { adaptTv = it },
            tag = "quick_edit_android_tv_cb"
        )

        Spacer(Modifier.height(10.dp))
        StudioSecondaryButton(
            text = "${tr("Permissions")} (${permissions.size})",
            icon = Icons.Rounded.Security,
            onClick = { showPermissionsDialog = true },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("quick_edit_permissions_btn")
        )

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StudioSecondaryButton(
                text = tr("Cancel"),
                onClick = onCancel,
                modifier = Modifier.weight(1f)
            )
            StudioPrimaryButton(
                text = tr("Save"),
                onClick = {
                    val pkg = packageName.trim()
                    if (!Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$").matches(pkg)) {
                        onShowMessage("Enter a valid package name (e.g. com.example.app).", true)
                        return@StudioPrimaryButton
                    }
                    val signOut = signModeIndex > 0
                    if (selectedVaultKey != null && signingPassword.isBlank()) {
                        onShowMessage("Enter keystore password for '${selectedVaultKey.alias}'.", true)
                        return@StudioPrimaryButton
                    }
                    val spec = BinaryXmlEditorEngine.QuickEditSpec().apply {
                        this.appName = appName.trim()
                        this.packageName = pkg
                        this.versionName = versionName.trim()
                        this.versionCode = versionCodeText.toLongOrNull() ?: data.versionCode
                        this.minSdk = minSdk
                        this.targetSdk = targetSdk
                        this.installLocation = installLocation
                        this.debuggable = debuggable
                        this.androidTvAdapted = adaptTv
                        this.permissionsToSet = if (permissions.toList() != data.permissions) permissions.toList() else null
                        this.originalPackageName = data.packageName
                        this.rewriteAuthoritiesForClone = pkg != data.packageName
                    }
                    onSave(spec, signOut, selectedVaultKey, signingPassword)
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("quick_edit_save_btn")
            )
        }
    }

    if (showPermissionsDialog) {
        var newPerm by remember { mutableStateOf("") }
        StudioDialog(
            title = "Manage Manifest Permissions",
            onDismiss = { showPermissionsDialog = false },
            confirmText = "Done",
            onConfirm = { showPermissionsDialog = false },
            dismissText = "Close"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newPerm,
                    onValueChange = { newPerm = it },
                    label = { Text(tr("Add Android permission...")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        val trimmed = newPerm.trim()
                        val full = if (trimmed.isNotEmpty() && !trimmed.contains(".")) {
                            "android.permission.${trimmed.uppercase()}"
                        } else trimmed
                        if (full.isNotEmpty() && full !in permissions) {
                            permissions.add(full)
                        }
                        newPerm = ""
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.primary.copy(alpha = 0.2f))
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add permission", tint = p.cyan)
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(permissions, key = { it }) { perm ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.elevated)
                            .border(1.dp, p.border, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TechnicalLtrText(
                            text = perm,
                            style = MaterialTheme.typography.labelSmall,
                            color = p.text,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { permissions.remove(perm) }) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = "Remove permission",
                                tint = p.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                val suggestions = COMMON_PERMISSIONS.filter { it !in permissions }
                if (suggestions.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(4.dp))
                        Text("Quick Add Common:", style = MaterialTheme.typography.labelSmall, color = p.cyan)
                    }
                    items(suggestions, key = { "add_$it" }) { sug ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(p.card)
                                .border(1.dp, p.border.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                .clickable { permissions.add(sug) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TechnicalLtrText(
                                text = sug,
                                style = MaterialTheme.typography.labelSmall,
                                color = p.textSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(Icons.Rounded.Add, contentDescription = "Add", tint = p.cyan, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SdkDropdownField(
    title: String,
    selectedLabel: String,
    expanded: Boolean,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    menuContent: @Composable () -> Unit
) {
    val p = StudioTheme.palette
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
        Spacer(Modifier.height(4.dp))
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.elevated)
                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                    .clickable(onClick = onExpand)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selectedLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = p.cyan)
            }
            StudioDropdownMenu(
                expanded = expanded,
                onDismissRequest = onDismiss,
                headerTitle = title,
                headerIcon = Icons.Rounded.Settings,
                headerAccent = p.cyan
            ) {
                menuContent()
            }
        }
    }
}

@Composable
private fun QuickEditCheckboxRow(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    tag: String
) {
    val p = StudioTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.elevated.copy(alpha = 0.65f))
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .clickable { onToggle(!checked) }
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onToggle,
            colors = CheckboxDefaults.colors(checkedColor = p.cyan, uncheckedColor = p.textSecondary)
        )
        Text(label, style = MaterialTheme.typography.bodyMedium, color = p.text, fontWeight = FontWeight.Medium)
    }
}
