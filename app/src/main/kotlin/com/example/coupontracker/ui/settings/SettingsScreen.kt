package com.example.coupontracker.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.util.ModelMetadataReader
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.components.ThemeSelector
import com.example.coupontracker.ui.components.DataSafetyDialog
import com.example.coupontracker.ui.modelsettings.LicenseGateScreen
import com.example.coupontracker.ui.modelsettings.ModelImportViewModel
import com.example.coupontracker.ui.modelsettings.ModelLicenseGateConfig
import com.example.coupontracker.ui.modelsettings.ModelSetupTarget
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
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeState

// Using keys from SecurePreferencesManager
private const val GEMMA_MODEL_PAGE_URL = "https://huggingface.co/google/gemma-3n-E2B-it-litert-preview"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    var showDataSafety by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    val settings by viewModel.settings.collectAsState()
    val cleanupState by viewModel.cleanupState.collectAsState()
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.updateNotificationsEnabled(granted)
        Toast.makeText(
            context,
            if (granted) "Notifications enabled" else "Notifications permission denied",
            Toast.LENGTH_SHORT
        ).show()
    }

    if (showDataSafety) {
        DataSafetyDialog(
            onDismiss = { showDataSafety = false },
            onLearnMore = {
                showDataSafety = false
                navController.navigate(Screen.PrivacyPolicy.route)
            }
        )
    }

    // Use a lazy initialization to avoid ANR
    val securePreferencesManager = remember {
        SecurePreferencesManager(context)
    }

    // Get model version in background to avoid ANR
    var modelVersion by remember { mutableStateOf("Loading...") }
    var numPatterns by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) {
        // Move expensive operations to background thread
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                // Initialize SecurePreferencesManager in background
                securePreferencesManager.initialize()

                val modelMetadataReader = ModelMetadataReader(context)
                val (version, patterns) = modelMetadataReader.getModelVersion()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    modelVersion = version
                    numPatterns = patterns
                }
            } catch (e: Exception) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    modelVersion = "1.0.1"
                    numPatterns = 25
                }
            }
        }
    }

    // Get theme mode
    val themeMode by viewModel.themeMode.collectAsState()

    LaunchedEffect(cleanupState) {
        when (val state = cleanupState) {
            is SettingsViewModel.CleanupState.Success -> {
                Toast.makeText(
                    context,
                    if (state.removedCount == 0) "No duplicates found" else "Removed ${state.removedCount} duplicate coupon${if (state.removedCount == 1) "" else "s"}",
                    Toast.LENGTH_SHORT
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

    // UI states
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        scrollState.scrollTo(0)
    }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = "Settings",
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(paddingValues)
                .padding(horizontal = BrandSpacing.ContentEdge, vertical = BrandSpacing.Medium)
                .verticalScroll(scrollState),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.SectionSpacing)
        ) {
            SettingsSection(title = "PRIVACY") {
                SettingsRow(
                    title = "Private by design",
                    subtitle = "Coupon recognition runs on this device. Your saved coupons stay on your phone.",
                    trailing = { CompactValue("On-device") },
                )
                SettingsDivider()
                SettingsRow(
                    title = stringResource(id = R.string.settings_data_safety_title),
                    subtitle = stringResource(id = R.string.settings_data_safety_summary),
                    onClick = { showDataSafety = true },
                )
                SettingsDivider()
                SettingsRow(
                    title = "Privacy policy",
                    subtitle = "Read how Coupon Tracker handles your data.",
                    onClick = { navController.navigate(Screen.PrivacyPolicy.route) },
                )
            }

            SettingsSection(title = "MODEL") {
                ModelManagementCard()
            }

            SettingsSection(title = "BACKUP") {
                BackupRestoreCard(
                    viewModel = viewModel,
                    onPickerReturn = {
                        coroutineScope.launch { scrollState.animateScrollTo(0) }
                    },
                )
            }

            SettingsSection(title = "NOTIFICATIONS") {
                SettingsRow(
                    title = "Expiry reminders",
                    subtitle = if (settings.notificationsEnabled) {
                        "Reminder notifications are enabled."
                    } else {
                        "Turn on notifications for saved coupon reminders."
                    },
                    trailing = {
                        Switch(
                            checked = settings.notificationsEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.updateNotificationsEnabled(enabled)
                                }
                            }
                        )
                    },
                )
            }

            SettingsSection(title = "APPEARANCE") {
                ThemeSelector(
                    selectedThemeMode = themeMode,
                    onThemeModeSelected = { newThemeMode ->
                        viewModel.setThemeMode(newThemeMode)
                    },
                    modifier = Modifier.padding(vertical = BrandSpacing.ExtraSmall),
                )
            }

            SettingsSection(title = "ADVANCED") {
                SettingsRow(
                    title = "Advanced",
                    subtitle = "Diagnostics and internal tools.",
                    onClick = { showAdvanced = !showAdvanced },
                    trailing = {
                        Icon(
                            imageVector = if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )

                if (showAdvanced) {
                    SettingsDivider()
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
                        subtitle = when (cleanupState) {
                            SettingsViewModel.CleanupState.Running -> "Checking saved coupons..."
                            is SettingsViewModel.CleanupState.Success -> "Last cleanup removed ${(cleanupState as SettingsViewModel.CleanupState.Success).removedCount} duplicate coupons."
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

                    val commitHash = remember(BuildConfig.APP_VERSION) {
                        BuildConfig.APP_VERSION.split("-").firstOrNull { it.startsWith("g") }?.removePrefix("g")
                    }
                    SettingsDivider()
                    SettingsRow(
                        title = "App version",
                        subtitle = buildString {
                            append("A private wallet for coupon codes and expiry dates.")
                            if (commitHash != null) {
                                append(" ")
                                append(stringResource(id = R.string.settings_build_commit, commitHash))
                            }
                        },
                        trailing = { CompactValue(BuildConfig.APP_VERSION) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GemmaModelManagementCard() {
    val context = LocalContext.current
    val viewModel: ModelImportViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsState()
    val securePreferences = remember { SecurePreferencesManager(context) }
    var verifierEnabled by remember {
        mutableStateOf(securePreferences.isGemmaVisionVerifierEnabled())
    }
    var showLicenseGate by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(viewModel::importGemmaVisionModel) }

    if (showLicenseGate) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showLicenseGate = false }) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface
            ) {
                LicenseGateScreen(
                    onLicenseAccepted = {
                        showLicenseGate = false
                        viewModel.downloadGemmaVisionModel()
                    },
                    securePreferencesManager = securePreferences,
                    config = ModelLicenseGateConfig.GemmaVision
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(BrandSpacing.Medium),
        verticalArrangement = Arrangement.spacedBy(BrandSpacing.Small)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Memory,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(BrandSpacing.Small))
            Text(
                text = "Gemma Vision",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (uiState.isGemmaVisionInstalled) {
            val (statusText, statusColor) = when (uiState.gemmaRuntimeState) {
                GemmaVisionRuntimeState.READY -> "Runtime verified" to Color(0xFF4CAF50)
                GemmaVisionRuntimeState.NOT_TESTED ->
                    "Installed — runtime not tested" to MaterialTheme.colorScheme.onSurfaceVariant
                GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME ->
                    "Installed — unavailable on this device" to MaterialTheme.colorScheme.error
                GemmaVisionRuntimeState.FAILED ->
                    "Runtime check failed" to MaterialTheme.colorScheme.error
                GemmaVisionRuntimeState.NOT_INSTALLED ->
                    "Model unavailable" to MaterialTheme.colorScheme.error
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = statusColor,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = uiState.gemmaRuntimeMessage.ifBlank {
                    "Gemma Vision installed • ${uiState.gemmaVisionSizeMB} MB"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = viewModel::runGemmaVisionHealthCheck,
                enabled = !uiState.gemmaRuntimeCheckRunning && !uiState.isImporting,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (uiState.gemmaRuntimeCheckRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Default.CheckCircle, contentDescription = null)
                }
                Spacer(modifier = Modifier.width(BrandSpacing.ExtraSmall))
                Text(if (uiState.gemmaRuntimeCheckRunning) "Testing image inference" else "Test Gemma inference")
            }

            SettingsRow(
                title = "Use Gemma for visual layout",
                subtitle = if (uiState.gemmaRuntimeState == GemmaVisionRuntimeState.READY) {
                    "Use verified visual structure and ownership evidence when fast detection is unresolved."
                } else {
                    "Run the inference test before enabling Gemma."
                },
                trailing = {
                    Switch(
                        checked = verifierEnabled &&
                            uiState.gemmaRuntimeState == GemmaVisionRuntimeState.READY,
                        onCheckedChange = { enabled ->
                            verifierEnabled = enabled
                            securePreferences.setGemmaVisionVerifierEnabled(enabled)
                        },
                        enabled = uiState.gemmaRuntimeState == GemmaVisionRuntimeState.READY
                    )
                }
            )

            OutlinedButton(
                onClick = viewModel::deleteGemmaVisionModel,
                enabled = !uiState.isImporting && !uiState.gemmaRuntimeCheckRunning,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Error, contentDescription = null)
                Spacer(modifier = Modifier.width(BrandSpacing.ExtraSmall))
                Text("Remove Gemma Vision")
            }
        } else {
            Text(
                text = "Install Gemma 3n for visual layout and coupon ownership verification.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (uiState.activeSetupTarget == ModelSetupTarget.GEMMA_VISION && uiState.isImporting) {
                LinearProgressIndicator(
                    progress = uiState.importProgress / 100f,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(uiState.importMessage, style = MaterialTheme.typography.bodySmall)
            }
            if (uiState.activeSetupTarget == ModelSetupTarget.GEMMA_VISION) {
                uiState.importError?.let { error ->
                    Text(error, color = MaterialTheme.colorScheme.error)
                }
            }
            Button(
                onClick = {
                    if (securePreferences.isGemmaVisionLicenseAccepted()) {
                        viewModel.downloadGemmaVisionModel()
                    } else {
                        showLicenseGate = true
                    }
                },
                enabled = !uiState.isImporting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.CloudDownload, contentDescription = null)
                Spacer(modifier = Modifier.width(BrandSpacing.ExtraSmall))
                Text("Download Gemma Vision")
            }
            OutlinedButton(
                onClick = {
                    importLauncher.launch(arrayOf("application/octet-stream", "application/zip", "*/*"))
                },
                enabled = !uiState.isImporting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.FileUpload, contentDescription = null)
                Spacer(modifier = Modifier.width(BrandSpacing.ExtraSmall))
                Text("Import Gemma model")
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.ExtraSmall)) {
        Text(
            text = title,
            style = BrandTypography.LabelMedium.copy(
                letterSpacing = 1.8.sp,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = BrandSpacing.Hairline,
                    color = MaterialTheme.colorScheme.outline,
                    shape = BrandShapes.Large,
                ),
            shape = BrandShapes.Large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(content = content)
        }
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
private fun ModelManagementCard() {
    val context = LocalContext.current
    val modelImportViewModel: ModelImportViewModel = hiltViewModel()
    val uiState by modelImportViewModel.uiState.collectAsState()

    val securePrefsManager = remember { SecurePreferencesManager(context) }
    var showLicenseGate by remember { mutableStateOf(false) }
    var licenseGateConfig by remember { mutableStateOf(ModelLicenseGateConfig.Qwen) }
    var pendingLicenseAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var licenseAccepted by remember { mutableStateOf(securePrefsManager.isMiniCpmLicenseAccepted()) }
    var gemmaLicenseAccepted by remember { mutableStateOf(securePrefsManager.isGemmaVisionLicenseAccepted()) }
    var qwenCleanerEnabled by remember { mutableStateOf(securePrefsManager.isQwenTextCleanerEnabled()) }
    var gemmaVerifierEnabled by remember { mutableStateOf(securePrefsManager.isGemmaVisionVerifierEnabled()) }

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
                                qwenCleanerEnabled = enabled
                                securePrefsManager.setQwenTextCleanerEnabled(enabled)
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
                val (gemmaStatusText, gemmaStatusColor) = when (uiState.gemmaRuntimeState) {
                    GemmaVisionRuntimeState.READY -> "Runtime verified" to Color(0xFF4CAF50)
                    GemmaVisionRuntimeState.NOT_TESTED ->
                        "Installed - runtime not tested" to MaterialTheme.colorScheme.onSurfaceVariant
                    GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME ->
                        "Unavailable on this device" to MaterialTheme.colorScheme.error
                    GemmaVisionRuntimeState.FAILED ->
                        "Runtime check failed" to MaterialTheme.colorScheme.error
                    GemmaVisionRuntimeState.NOT_INSTALLED ->
                        "Model unavailable" to MaterialTheme.colorScheme.error
                }
                Text(
                    text = gemmaStatusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = gemmaStatusColor,
                    fontWeight = FontWeight.Bold
                )
                val visionName = uiState.gemmaVisionInfo?.name ?: "Gemma Vision"
                val visionSizeText = uiState.gemmaVisionSizeMB.takeIf { it > 0 }?.let { " • $it MB" }.orEmpty()
                Text(
                    text = "$visionName installed$visionSizeText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (uiState.gemmaRuntimeMessage.isNotBlank()) {
                    Text(
                        text = uiState.gemmaRuntimeMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = modelImportViewModel::runGemmaVisionHealthCheck,
                    enabled = !uiState.gemmaRuntimeCheckRunning && !uiState.isImporting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (uiState.gemmaRuntimeCheckRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        if (uiState.gemmaRuntimeCheckRunning) {
                            "Testing Gemma inference"
                        } else {
                            "Test Gemma inference"
                        }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                SettingsRow(
                    title = "Gemma vision verifier",
                    subtitle = "Use image verification only when OCR/rules are weak.",
                    trailing = {
                        Switch(
                            checked = gemmaVerifierEnabled &&
                                uiState.gemmaRuntimeState == GemmaVisionRuntimeState.READY,
                            onCheckedChange = { enabled ->
                                gemmaVerifierEnabled = enabled
                                securePrefsManager.setGemmaVisionVerifierEnabled(enabled)
                            },
                            enabled = uiState.gemmaRuntimeState == GemmaVisionRuntimeState.READY &&
                                !uiState.isImporting && !uiState.gemmaRuntimeCheckRunning
                        )
                    },
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = { modelImportViewModel.deleteGemmaVisionModel() },
                    enabled = !uiState.isImporting,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(imageVector = Icons.Default.Error, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Remove Gemma Vision")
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

// Helper function to save preferences securely
private fun <T> saveApiPreference(securePreferencesManager: SecurePreferencesManager, key: String, value: T) {
    when (value) {
        is String -> securePreferencesManager.saveString(key, value)
        is Boolean -> securePreferencesManager.saveBoolean(key, value)
        else -> throw IllegalArgumentException("Unsupported type")
    }
}
