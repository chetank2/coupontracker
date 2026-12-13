package com.example.coupontracker.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavController
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.data.preferences.SecureWriteResult
import com.example.coupontracker.ui.navigation.Screen
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Lock
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.example.coupontracker.ui.components.ThemeSelector
import com.example.coupontracker.ui.modelsettings.LicenseGateScreen
import com.example.coupontracker.ui.modelsettings.ModelImportViewModel
import com.example.coupontracker.ui.modelsettings.ModelLicenseGateConfig
import com.example.coupontracker.ui.modelsettings.ModelSetupTarget
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeState
import com.example.coupontracker.llm.gemma.GemmaVisionControlState
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Storage
import com.example.coupontracker.R
import com.example.coupontracker.BuildConfig
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography

// Using keys from SecurePreferencesManager
private const val GEMMA_MODEL_PAGE_URL = "https://huggingface.co/google/gemma-3n-E2B-it-litert-preview"

@Composable
fun SettingsScreen(navController: NavController, viewModel: SettingsViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings by viewModel.settings.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    var permissionGranted by remember(context) { mutableStateOf(hasNotificationPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = hasNotificationPermission(context)
        viewModel.updateNotificationsEnabled(granted)
        Toast.makeText(
            context,
            if (granted) R.string.settings_reminders_enabled else R.string.settings_reminders_denied,
            Toast.LENGTH_SHORT,
        ).show()
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionGranted = hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    SettingsPage(stringResource(R.string.settings), onBack = { navController.popBackStack() }) {
        SettingsSection(stringResource(R.string.settings_privacy_section)) {
            SettingsPanel {
                SettingsLinkRow(
                    title = stringResource(R.string.settings_privacy_and_data),
                    subtitle = stringResource(R.string.settings_privacy_and_data_hint),
                    icon = R.drawable.ticket_wallet_settings_shield,
                    onClick = { navController.navigate(Screen.PrivacyAndData.route) },
                )
            }
        }

        SettingsSection(stringResource(R.string.settings_reminders_section)) {
            SettingsPanel {
                val checked = settings.notificationsEnabled && permissionGranted
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)
                        .toggleable(checked, role = Role.Switch, onValueChange = { enabled ->
                            permissionGranted = hasNotificationPermission(context)
                            if (enabled && !permissionGranted) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.updateNotificationsEnabled(enabled)
                            }
                        })
                        .padding(horizontal = BrandSpacing.Small, vertical = BrandSpacing.ExtraSmall),
                    horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingsRowText(
                        title = stringResource(R.string.settings_expiry_reminders),
                        subtitle = stringResource(R.string.settings_expiry_reminders_hint),
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = checked, onCheckedChange = null)
                }
            }
        }

        SettingsSection(stringResource(R.string.appearance)) {
            ThemeSelector(
                selectedThemeMode = themeMode,
                onThemeModeSelected = viewModel::setThemeMode,
            )
        }

        SettingsSection(stringResource(R.string.settings_tools_section)) {
            SettingsPanel {
                SettingsLinkRow(
                    title = stringResource(R.string.settings_offline_reader),
                    subtitle = stringResource(R.string.settings_offline_reader_hint),
                    icon = R.drawable.ticket_wallet_add_scan,
                    onClick = { navController.navigate(Screen.OfflineReaderSettings.route) },
                )
                SettingsDivider()
                SettingsLinkRow(
                    title = stringResource(R.string.settings_backup_restore),
                    subtitle = stringResource(R.string.settings_backup_restore_hint),
                    icon = R.drawable.ticket_wallet_add_image,
                    onClick = { navController.navigate(Screen.BackupSettings.route) },
                )
                SettingsDivider()
                SettingsLinkRow(
                    title = stringResource(R.string.settings_advanced),
                    subtitle = stringResource(R.string.settings_advanced_hint),
                    icon = R.drawable.ticket_wallet_vault_gear,
                    onClick = { navController.navigate(Screen.AdvancedSettings.route) },
                )
            }
        }
    }
}

private fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

@Composable
fun OfflineReaderSettingsScreen(navController: NavController, viewModel: ModelImportViewModel) {
    SettingsPage(stringResource(R.string.settings_offline_reader), onBack = { navController.popBackStack() }) {
        SettingsPanel { ModelManagementCard(viewModel) }
    }
}

@Composable
fun BackupSettingsScreen(navController: NavController, viewModel: SettingsViewModel) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    SettingsPage(
        title = stringResource(R.string.settings_backup_restore),
        onBack = { navController.popBackStack() },
        scrollState = scrollState,
    ) {
        SettingsPanel {
            BackupRestoreCard(viewModel, onPickerReturn = { scope.launch { scrollState.animateScrollTo(0) } })
        }
    }
}

@Composable
fun AdvancedSettingsScreen(navController: NavController, viewModel: SettingsViewModel) {
    val context = LocalContext.current
    val cleanupState by viewModel.cleanupState.collectAsState()
    LaunchedEffect(cleanupState) {
        when (val state = cleanupState) {
            is SettingsViewModel.CleanupState.Success -> {
                Toast.makeText(
                    context,
                    if (state.removedCount == 0) "No duplicates found" else "Removed ${state.removedCount} duplicate coupon${if (state.removedCount == 1) "" else "s"}",
                    Toast.LENGTH_SHORT,
                ).show()
            }
            is SettingsViewModel.CleanupState.Error -> {
                Toast.makeText(context, state.message, Toast.LENGTH_SHORT).show()
            }
            SettingsViewModel.CleanupState.MetadataReset -> {
                Toast.makeText(context, "Cleared stale extraction metadata", Toast.LENGTH_SHORT).show()
            }
            else -> Unit
        }
    }

    SettingsPage(stringResource(R.string.settings_advanced), onBack = { navController.popBackStack() }) {
        SettingsPanel {
            SettingsRow(
                title = "Diagnostics",
                subtitle = "Analytics dashboard for troubleshooting.",
                onClick = { navController.navigate(Screen.Analytics.route) },
            )
            SettingsDivider()
            SettingsRow(
                title = "Reader learning",
                subtitle = "Review extraction learning signals.",
                onClick = { navController.navigate(Screen.ExtractionDashboard.route) },
            )
            SettingsDivider()
            SettingsRow(
                title = "Clean duplicate coupons",
                subtitle = when (val state = cleanupState) {
                    SettingsViewModel.CleanupState.Running -> "Checking saved coupons..."
                    is SettingsViewModel.CleanupState.Success -> "Last cleanup removed ${state.removedCount} duplicate coupons."
                    SettingsViewModel.CleanupState.MetadataReset -> "Stale extraction metadata was cleared."
                    else -> "Merge repeated scans of the same coupon."
                },
                onClick = { viewModel.cleanupDuplicateCoupons() },
            )
            SettingsDivider()
            SettingsRow(
                title = "Reset extraction metadata",
                subtitle = "Clear OCR/debug/verification state without deleting saved coupons.",
                onClick = { viewModel.resetExtractionMetadata() },
            )
            SettingsDivider()
            val commitHash = remember(BuildConfig.APP_VERSION) {
                BuildConfig.APP_VERSION.split("-").firstOrNull { it.startsWith("g") }?.removePrefix("g")
            }
            SettingsRow(
                title = "App version",
                subtitle = buildString {
                    append("A private wallet for coupon codes and expiry dates.")
                    if (commitHash != null) {
                        append(" ")
                        append(stringResource(R.string.settings_build_commit, commitHash))
                    }
                },
                trailing = { CompactValue(BuildConfig.APP_VERSION) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    scrollState: ScrollState = rememberScrollState(),
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        title,
                        style = BrandTypography.HeadlineSmall.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                        modifier = Modifier.semantics { heading() },
                    )
                },
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = onBack,
                        modifier = Modifier.padding(start = BrandSpacing.Medium),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = colors.surface,
                            contentColor = colors.onSurface,
                        ),
                        shape = BrandShapes.PillShape,
                    ) {
                        Icon(
                            painterResource(R.drawable.ticket_wallet_back),
                            contentDescription = stringResource(R.string.content_back),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                    scrolledContainerColor = colors.background,
                ),
            )
        },
        containerColor = colors.background,
    ) { insets ->
        Column(
            modifier = Modifier.fillMaxSize().padding(insets).verticalScroll(scrollState)
                .padding(horizontal = BrandSpacing.CardPadding, vertical = BrandSpacing.Small),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Small),
            content = content,
        )
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.ExtraSmall)) {
        Text(
            title,
            style = BrandTypography.TitleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() },
        )
        content()
    }
}

@Composable
private fun SettingsPanel(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = BrandShapes.CardShape,
        color = colors.surface,
        border = BorderStroke(BrandSpacing.Hairline, colors.outlineVariant),
    ) {
        Column(content = content)
    }
}

@Composable
private fun SettingsLinkRow(title: String, subtitle: String, icon: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = BrandSpacing.Small, vertical = BrandSpacing.ExtraSmall),
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.ExtraSmall),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(32.dp).background(colors.secondaryContainer, BrandShapes.Small),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(19.dp), tint = colors.onSecondaryContainer)
        }
        SettingsRowText(title, subtitle, Modifier.weight(1f))
        Icon(
            painterResource(R.drawable.ticket_wallet_settings_right),
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsRowText(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(BrandSpacing.Micro)) {
        Text(title, style = BrandTypography.TitleSmall)
        Text(subtitle, style = BrandTypography.BodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    },
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = BrandSpacing.Medium, vertical = BrandSpacing.Small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Medium),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Micro),
        ) {
            Text(
                text = title,
                style = BrandTypography.TitleSmall.copy(fontSize = 15.sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = BrandTypography.BodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing()
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = BrandSpacing.Medium),
        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
        thickness = BrandSpacing.Hairline,
    )
}

@Composable
private fun CompactValue(text: String) {
    Text(
        text = text,
        style = BrandTypography.BodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

// Removed LlmStatusCard - too technical for users (Memory, Reference Count, etc.)
// Removed ApiTypeSelector - only one OCR engine (Tesseract), no choice needed


@Composable
private fun ModelManagementCard(modelImportViewModel: ModelImportViewModel) {
    val context = LocalContext.current
    val uiState by modelImportViewModel.uiState.collectAsState()

    val securePrefsManager = remember { SecurePreferencesManager(context) }
    var showLicenseGate by remember { mutableStateOf(false) }
    var licenseGateConfig by remember { mutableStateOf(ModelLicenseGateConfig.Qwen) }
    var pendingLicenseAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var licenseAccepted by remember { mutableStateOf(securePrefsManager.isMiniCpmLicenseAccepted()) }
    var gemmaLicenseAccepted by remember { mutableStateOf(securePrefsManager.isGemmaVisionLicenseAccepted()) }
    var qwenCleanerEnabled by remember { mutableStateOf(securePrefsManager.isQwenTextCleanerEnabled()) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { modelImportViewModel.importModel(it) }
    }

    val gemmaVisionFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { modelImportViewModel.importGemmaVisionModel(it) }
    }

    // License Gate Dialog
    if (showLicenseGate) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = {
                showLicenseGate = false
                pendingLicenseAction = null
            }
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface
            ) {
                LicenseGateScreen(
                    onLicenseAccepted = {
                        licenseAccepted = securePrefsManager.isMiniCpmLicenseAccepted()
                        gemmaLicenseAccepted = securePrefsManager.isGemmaVisionLicenseAccepted()
                        showLicenseGate = false
                        pendingLicenseAction?.invoke()
                        pendingLicenseAction = null
                    },
                    securePreferencesManager = securePrefsManager,
                    config = licenseGateConfig
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(BrandSpacing.Medium),
    ) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.CloudDownload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Qwen offline coupon reader",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Model Status
            if (uiState.isModelInstalled) {
                // Installed status
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Ready",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF4CAF50),
                            fontWeight = FontWeight.Bold
                        )
                        val modelName = uiState.modelInfo?.name ?: "Qwen2.5 offline reader"
                        val sizeText = uiState.modelSizeMB.takeIf { it > 0 }?.let { " • $it MB" }.orEmpty()
                        Text(
                            text = "$modelName installed$sizeText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                SettingsRow(
                    title = "Qwen text cleaner",
                    subtitle = "Clean offer text only. It cannot overwrite code, expiry, or store.",
                    trailing = {
                        Switch(
                            checked = qwenCleanerEnabled,
                            onCheckedChange = { enabled ->
                                if (securePrefsManager.setQwenTextCleanerEnabled(enabled) ==
                                    SecureWriteResult.SUCCESS
                                ) {
                                    qwenCleanerEnabled = enabled
                                } else {
                                    Toast.makeText(
                                        context,
                                        "Could not save this setting. Please retry.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            enabled = uiState.isModelInstalled && !uiState.isImporting
                        )
                    },
                )

                Spacer(modifier = Modifier.height(8.dp))

                uiState.selfTestResult?.let { result ->
                    when (result) {
                        is com.example.coupontracker.model.SelfTestResult.Success -> {
                            Text(
                                text = "Reader check passed",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF4CAF50)
                            )
                        }
                        is com.example.coupontracker.model.SelfTestResult.Failed -> {
                            Text(
                                text = "Reader check failed",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "Set up the Qwen model to read coupon screenshots privately on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Qwen setup status
            if (uiState.activeSetupTarget == ModelSetupTarget.QWEN && uiState.isImporting) {
                LinearProgressIndicator(
                    progress = uiState.importProgress / 100f,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = uiState.importMessage,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (uiState.activeSetupTarget == ModelSetupTarget.QWEN) {
                uiState.importError?.let { error ->
                    Text(
                        text = "Error: $error",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }

            if (uiState.activeSetupTarget == ModelSetupTarget.QWEN &&
                !uiState.isImporting &&
                uiState.importError == null &&
                uiState.importMessage.isNotBlank()
            ) {
                Text(
                    text = uiState.importMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Action Buttons
            if (!uiState.isModelInstalled) {
                // Import/Download options when model not installed
                Column(modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            if (licenseAccepted) {
                                modelImportViewModel.downloadModel()
                            } else {
                                licenseGateConfig = ModelLicenseGateConfig.Qwen
                                pendingLicenseAction = { modelImportViewModel.downloadModel() }
                                showLicenseGate = true
                            }
                        },
                        enabled = !uiState.isImporting,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(imageVector = Icons.Default.CloudDownload, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Set up Qwen model")
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        onClick = {
                            filePicker.launch(arrayOf("application/zip", "application/octet-stream"))
                        },
                        enabled = !uiState.isImporting,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(imageVector = Icons.Default.Memory, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Import setup file")
                    }
                }
            } else {
                // Test/Delete buttons when model is installed
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Test Button
                    OutlinedButton(
                        onClick = { modelImportViewModel.runSelfTest() },
                        enabled = !uiState.selfTestRunning && !uiState.isImporting,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (uiState.selfTestRunning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Check")
                    }

                    // Delete Button
                    OutlinedButton(
                        onClick = { modelImportViewModel.deleteModel() },
                        enabled = !uiState.isImporting && !uiState.selfTestRunning,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(imageVector = Icons.Default.Error, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Remove")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                thickness = BrandSpacing.Hairline
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Gemma Vision verifier",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (uiState.isGemmaVisionInstalled) {
                val runtimeReady = uiState.gemmaRuntimeState == GemmaVisionRuntimeState.READY
                Text(
                    text = when (uiState.gemmaControlState) {
                        GemmaVisionControlState.ENABLED -> "Ready — verification enabled"
                        GemmaVisionControlState.DISABLED -> "Ready — verification off"
                        GemmaVisionControlState.UNAVAILABLE ->
                            if (uiState.gemmaRuntimeState == GemmaVisionRuntimeState.RECOVERY_REQUIRED) {
                                "Installed — recovery required"
                            } else {
                                "Installed — runtime unavailable"
                            }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (runtimeReady) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold
                )
                val visionName = uiState.gemmaVisionInfo?.name ?: "Gemma Vision"
                val visionSizeText = uiState.gemmaVisionSizeMB.takeIf { it > 0 }?.let { " • $it MB" }.orEmpty()
                Text(
                    text = "$visionName installed$visionSizeText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Use Gemma for visual ownership", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = uiState.gemmaControlState == GemmaVisionControlState.ENABLED,
                        onCheckedChange = modelImportViewModel::setGemmaVisionEnabled,
                        enabled = runtimeReady && !uiState.gemmaRuntimeCheckRunning
                    )
                }
                Text(
                    text = uiState.gemmaControlReason.name.lowercase().replace('_', ' '),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = uiState.gemmaRuntimeMessage.ifBlank { "Runtime has not been checked on this device." },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (uiState.gemmaRuntimeState == GemmaVisionRuntimeState.FAILED ||
                        uiState.gemmaRuntimeState == GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME ||
                        uiState.gemmaRuntimeState == GemmaVisionRuntimeState.RECOVERY_REQUIRED
                    ) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { modelImportViewModel.runGemmaVisionHealthCheck() },
                        enabled = !uiState.isImporting && !uiState.gemmaRuntimeCheckRunning,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (uiState.gemmaRuntimeCheckRunning) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Check")
                    }
                    OutlinedButton(
                        onClick = { modelImportViewModel.deleteGemmaVisionModel() },
                        enabled = !uiState.isImporting && !uiState.gemmaRuntimeCheckRunning,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(imageVector = Icons.Default.Error, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Remove")
                    }
                }
            } else {
                Text(
                    text = "Used only when OCR confidence is low and the screenshot needs image verification.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GEMMA_MODEL_PAGE_URL)))
                    },
                    enabled = !uiState.isImporting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(imageVector = Icons.Default.FileDownload, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Open Gemma model page")
                }

                Text(
                    text = GEMMA_MODEL_PAGE_URL,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(modifier = Modifier.height(8.dp))

                if (uiState.activeSetupTarget == ModelSetupTarget.GEMMA_VISION && uiState.isImporting) {
                    LinearProgressIndicator(
                        progress = uiState.importProgress / 100f,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = uiState.importMessage,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                if (uiState.activeSetupTarget == ModelSetupTarget.GEMMA_VISION) {
                    uiState.importError?.let { error ->
                        Text(
                            text = "Error: $error",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                }

                Button(
                    onClick = {
                        if (gemmaLicenseAccepted) {
                            modelImportViewModel.downloadGemmaVisionModel()
                        } else {
                            licenseGateConfig = ModelLicenseGateConfig.GemmaVision
                            pendingLicenseAction = { modelImportViewModel.downloadGemmaVisionModel() }
                            showLicenseGate = true
                        }
                    },
                    enabled = !uiState.isImporting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(imageVector = Icons.Default.CloudDownload, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Download Gemma Vision")
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = {
                        gemmaVisionFilePicker.launch(
                            arrayOf("application/octet-stream", "application/zip", "*/*")
                        )
                    },
                    enabled = !uiState.isImporting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(imageVector = Icons.Default.FileUpload, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Import .task or setup zip")
                }
            }
    }
}

@Composable
private fun BackupRestoreCard(
    viewModel: SettingsViewModel,
    onPickerReturn: () -> Unit,
) {
    val context = LocalContext.current
    val backupState by viewModel.backupState.collectAsState()

    // File pickers
    val exportDataLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        onPickerReturn()
        uri?.let { viewModel.exportData(it) }
    }

    val exportEncryptedBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        onPickerReturn()
        uri?.let { viewModel.exportEncryptedBackup(it) }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        onPickerReturn()
        uri?.let { viewModel.importBackup(it) }
    }

    // Show result dialog
    when (val state = backupState) {
        is SettingsViewModel.BackupState.Success -> {
            LaunchedEffect(state) {
                Toast.makeText(
                    context,
                    "${state.message} (${state.count} coupons)",
                    Toast.LENGTH_LONG
                ).show()
                viewModel.resetBackupState()
            }
        }
        is SettingsViewModel.BackupState.Error -> {
            LaunchedEffect(state) {
                Toast.makeText(
                    context,
                    state.message,
                    Toast.LENGTH_LONG
                ).show()
                viewModel.resetBackupState()
            }
        }
        else -> {}
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(BrandSpacing.Medium),
    ) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Backup & Restore",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Export readable JSON for viewing, or create an encrypted backup for restore.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val timestamp = System.currentTimeMillis()
                        exportDataLauncher.launch("coupons_export_$timestamp.json")
                    },
                    enabled = backupState !is SettingsViewModel.BackupState.Exporting &&
                             backupState !is SettingsViewModel.BackupState.Importing,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    if (backupState is SettingsViewModel.BackupState.Exporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Export JSON")
                }

                Button(
                    onClick = {
                        importLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                    },
                    enabled = backupState !is SettingsViewModel.BackupState.Exporting &&
                             backupState !is SettingsViewModel.BackupState.Importing,
                    modifier = Modifier.weight(1f)
                ) {
                    if (backupState is SettingsViewModel.BackupState.Importing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.FileDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Import")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedButton(
                onClick = {
                    val timestamp = System.currentTimeMillis()
                    exportEncryptedBackupLauncher.launch("coupons_backup_$timestamp.ctbackup")
                },
                enabled = backupState !is SettingsViewModel.BackupState.Exporting &&
                         backupState !is SettingsViewModel.BackupState.Importing,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Create encrypted backup")
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Security note
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Encrypted backups restore only through this app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
    }
}
