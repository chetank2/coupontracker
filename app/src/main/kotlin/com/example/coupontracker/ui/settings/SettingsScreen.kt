package com.example.coupontracker.ui.settings

import com.example.coupontracker.ui.theme.brandToggleable
import com.example.coupontracker.ui.components.BrandSwitch
import com.example.coupontracker.ui.theme.BrandType
import com.example.coupontracker.ui.theme.brandClickable
import com.example.coupontracker.ui.components.BrandButtonTier
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.components.BrandIconButton
import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandOpacity
import com.example.coupontracker.ui.components.*
import androidx.compose.runtime.saveable.rememberSaveable
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavController
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.BrandStroke
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Lock
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import com.example.coupontracker.ui.components.ThemeSelector
import com.example.coupontracker.ui.modelsettings.LicenseGateScreen
import com.example.coupontracker.ui.modelsettings.ModelImportViewModel
import com.example.coupontracker.ui.modelsettings.ModelImportUiState
import com.example.coupontracker.ui.modelsettings.SetupMessage
import com.example.coupontracker.ui.modelsettings.SetupNotice
import com.example.coupontracker.ui.modelsettings.VisionStatus
import com.example.coupontracker.ui.modelsettings.launchSetupAction
import com.example.coupontracker.ui.modelsettings.notice
import com.example.coupontracker.ui.modelsettings.status
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Storage
import com.example.coupontracker.R
import com.example.coupontracker.BuildConfig
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.ui.theme.BrandColors

// Using keys from SecurePreferencesManager
private const val GEMMA_MODEL_PAGE_URL = "https://huggingface.co/google/gemma-3n-E2B-it-litert-preview"

@Composable
fun SettingsScreen(navController: NavController, viewModel: SettingsViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings by viewModel.settings.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    var permissionGranted by remember(context) { mutableStateOf(hasNotificationPermission(context)) }
    var showDenied by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = hasNotificationPermission(context)
        viewModel.updateNotificationsEnabled(granted)
        showDenied = !granted
    }
    fun requestNotifications() {
        showDenied = !launchAvailable { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionGranted = hasNotificationPermission(context)
                if (permissionGranted) showDenied = false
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
                    modifier = Modifier.fillMaxWidth().heightIn(min = BrandDimensions.SettingsRow)
                        .brandToggleable(checked, role = Role.Switch, inPanel = true, onValueChange = { enabled ->
                            permissionGranted = hasNotificationPermission(context)
                            if (enabled && !permissionGranted) {
                                requestNotifications()
                            } else {
                                viewModel.updateNotificationsEnabled(enabled)
                            }
                        })
                        .padding(horizontal = BrandSpacing.Small, vertical = BrandSpacing.ExtraSmall),
                    horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingsRowText(
                        title = stringResource(R.string.settings_expiry_reminders),
                        subtitle = stringResource(R.string.settings_expiry_reminders_hint),
                        modifier = Modifier.weight(1f),
                    )
                    BrandSwitch(checked = checked, onCheckedChange = null)
                }
                if (showDenied && !permissionGranted) PermissionHelp("Reminders need notification access", ::requestNotifications)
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
    val choice by viewModel.visionChoice.collectAsState()
    SettingsPage(stringResource(R.string.settings_offline_reader), onBack = { navController.popBackStack() }) {
        Text(
            "Your phone can read coupon text without a model. Image and text checks are optional.",
            style = BrandTypography.BodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        SettingsPanel { com.example.coupontracker.ui.modelsettings.VisionModelPicker(viewModel) }
        if (!choice.selection.custom) SettingsPanel { ModelManagementCard(viewModel) }
        SettingsPanel { com.example.coupontracker.ui.modelsettings.CouponModelPicker(viewModel) }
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
    val cleanupState by viewModel.cleanupState.collectAsState()
    val running = cleanupState == SettingsViewModel.CleanupState.Running
    SettingsPage(stringResource(R.string.settings_advanced), onBack = { navController.popBackStack() }) {
        when (val state = cleanupState) {
            is SettingsViewModel.CleanupState.Error -> ScreenMessage(
                "Cleanup didn’t finish", "Check the Vault before running cleanup again.",
            )
            is SettingsViewModel.CleanupState.Success -> ScreenMessage(
                if (state.removedCount == 0) "No duplicates found" else "Removed ${state.removedCount} duplicate coupons",
            )
            SettingsViewModel.CleanupState.MetadataReset -> ScreenMessage("Extraction metadata cleared")
            SettingsViewModel.CleanupState.Running -> LinearProgressIndicator(Modifier.fillMaxWidth())
            SettingsViewModel.CleanupState.Idle -> Unit
        }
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
                subtitle = "Merge repeated scans of the same coupon.",
                onClick = if (running) null else viewModel::cleanupDuplicateCoupons,
            )
            SettingsDivider()
            SettingsRow(
                title = "Reset extraction metadata",
                subtitle = "Clear OCR/debug/verification state without deleting saved coupons.",
                onClick = if (running) null else viewModel::resetExtractionMetadata,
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
                        style = BrandType.Title,
                        modifier = Modifier.semantics { heading() },
                    )
                },
                navigationIcon = {
                    BrandIconButton(
                        painter = painterResource(R.drawable.ticket_wallet_back),
                        contentDescription = stringResource(R.string.content_back),
                        onClick = onBack,
                        modifier = Modifier.padding(start = BrandSpacing.Medium),
                    )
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
                .padding(horizontal = BrandSpacing.ContentEdge, vertical = BrandSpacing.Small),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Section),
            content = content,
        )
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)) {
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
internal fun SettingsPanel(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = BrandShapes.CardShape,
        color = colors.surface,
        border = decorativeCardBorder(),
    ) {
        Column(content = content)
    }
}

@Composable
internal fun SettingsLinkRow(title: String, subtitle: String, icon: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = BrandDimensions.SettingsLink)
            .brandClickable(role = Role.Button, inPanel = true, onClick = onClick)
            .padding(horizontal = BrandSpacing.Small, vertical = BrandSpacing.ExtraSmall),
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(BrandDimensions.IconTile).background(colors.secondaryContainer, BrandShapes.Small),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(BrandDimensions.IconNavigation), tint = colors.onSecondaryContainer)
        }
        SettingsRowText(title, subtitle, Modifier.weight(1f))
        Icon(
            painterResource(R.drawable.ticket_wallet_settings_right),
            contentDescription = null,
            modifier = Modifier.size(BrandDimensions.IconChevron),
            tint = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsRowText(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(BrandSpacing.Related)) {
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
            .then(if (onClick != null) Modifier.brandClickable(inPanel = true, onClick = onClick) else Modifier)
            .padding(horizontal = BrandSpacing.SurfaceInset, vertical = BrandSpacing.Sibling),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Related),
        ) {
            Text(
                text = title,
                style = BrandTypography.TitleSmall,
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
        color = MaterialTheme.colorScheme.outline.copy(alpha = BrandOpacity.Secondary),
        thickness = BrandStroke.Hairline,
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
internal fun VerifierStatus(text: String, runtimeReady: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (runtimeReady) BrandColors.Success else BrandColors.OnSurfaceVariant,
        fontWeight = BrandType.Emphasis,
    )
}

@Composable
private fun ModelManagementCard(modelImportViewModel: ModelImportViewModel) {
    val context = LocalContext.current
    val uiState by modelImportViewModel.uiState.collectAsState()
    val text by modelImportViewModel.choice.collectAsState()
    val local by modelImportViewModel.visionChoice.collectAsState()
    val securePrefsManager = remember { SecurePreferencesManager(context) }
    var showLicenseGate by remember { mutableStateOf(false) }
    var notice by remember(uiState) { mutableStateOf<SetupNotice?>(null) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) notice = SetupNotice.DISMISSED
        else modelImportViewModel.importGemmaVisionModel(uri)
    }
    if (showLicenseGate) {
        androidx.compose.ui.window.Dialog(onDismissRequest = {
            showLicenseGate = false
            notice = SetupNotice.LICENSE_CLOSED
        }) {
            Surface(Modifier.fillMaxWidth(), shape = BrandShapes.CardShape) {
                LicenseGateScreen(
                    onLicenseAccepted = {
                        showLicenseGate = false
                        modelImportViewModel.downloadGemmaVisionModel()
                    },
                    securePreferencesManager = securePrefsManager,
                )
            }
        }
    }
    VisionModelPanel(
        vision = uiState,
        textBusy = text.progress != null || local.progress != null,
        notice = notice,
        onPage = {
            notice = launchSetupAction(SetupNotice.BROWSER) {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GEMMA_MODEL_PAGE_URL)))
            }
        },
        onDownload = {
            if (securePrefsManager.isGemmaVisionLicenseAccepted()) modelImportViewModel.downloadGemmaVisionModel()
            else showLicenseGate = true
        },
        onFiles = {
            notice = launchSetupAction(SetupNotice.FILES) {
                files.launch(arrayOf("application/octet-stream", "application/zip", "*/*"))
            }
        },
        onEnabled = modelImportViewModel::setGemmaVisionEnabled,
        onCheck = modelImportViewModel::runGemmaVisionHealthCheck,
        onRemove = modelImportViewModel::deleteGemmaVisionModel,
    )
}

@Composable
internal fun VisionModelPanel(
    vision: ModelImportUiState,
    textBusy: Boolean,
    notice: SetupNotice?,
    onPage: () -> Unit,
    onDownload: () -> Unit,
    onFiles: () -> Unit,
    onEnabled: (Boolean) -> Unit,
    onCheck: () -> Unit,
    onRemove: () -> Unit,
) {
    val status = vision.status()
    val idle = !textBusy && !vision.isImporting && !vision.gemmaRuntimeCheckRunning
    Column(
        Modifier.fillMaxWidth().padding(BrandSpacing.SurfaceInset),
        verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
    ) {
        Text("Gemma Vision", style = BrandTypography.TitleMedium)
        Text("Gemma can help match offers and codes to the right coupon on your device. Use Back to keep scanning, entering and saving coupons without Gemma.", style = BrandTypography.BodyMedium)
        if (vision.isImporting) {
            val percent = vision.importProgress
            if (percent in 1..100) {
                LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.onboarding_model_progress_percent, percent))
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("Setting up Gemma Vision…")
            }
        } else {
            VerifierStatus(status.title, status.ready)
            Text(status.help, style = BrandTypography.BodyMedium, color = BrandColors.OnSurfaceVariant)
            (notice ?: vision.notice())?.let { SetupMessage(it) }
        }
        if (vision.isGemmaVisionInstalled) {
            if (vision.gemmaVisionSizeMB > 0) {
                Text("${vision.gemmaVisionSizeMB} MB installed", style = BrandTypography.BodySmall)
            }
            if (vision.gemmaRuntimeCheckRunning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Row(
                Modifier.fillMaxWidth().brandToggleable(
                    value = status == VisionStatus.ENABLED,
                    role = Role.Switch,
                    enabled = idle && status.ready,
                    onValueChange = onEnabled,
                ).heightIn(min = BrandDimensions.TouchTarget),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Use Gemma for image checks", Modifier.weight(1f), style = BrandTypography.BodyMedium)
                BrandSwitch(checked = status == VisionStatus.ENABLED, onCheckedChange = null, enabled = idle && status.ready)
            }
            BrandButton("Check", onClick = onCheck, enabled = idle, modifier = Modifier.fillMaxWidth(), tier = BrandButtonTier.Secondary)
            BrandAction(tier = BrandButtonTier.Tertiary,
                onClick = onRemove, enabled = idle,
                colors = ButtonDefaults.textButtonColors(contentColor = BrandColors.Error),
            ) { Text("Remove") }
        } else {
            Text("Optional download · about 3.1 GB. The publisher may require sign-in and acceptance of its terms on the Gemma model page.", style = BrandTypography.BodySmall)
            BrandButton("Download Gemma Vision", onClick = onDownload, enabled = idle, modifier = Modifier.fillMaxWidth())
            BrandButton("Import .task or setup zip", onClick = onFiles, enabled = idle, modifier = Modifier.fillMaxWidth(), tier = BrandButtonTier.Secondary)
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = onPage, enabled = idle) { Text("Open Gemma model page") }
        }
    }
}

@Composable
private fun BackupRestoreCard(
    viewModel: SettingsViewModel,
    onPickerReturn: () -> Unit,
) {
    val fileChoice = remember { FileChoice() }
    val backupState by viewModel.backupState.collectAsState()

    // File pickers
    val exportDataLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        onPickerReturn()
        fileChoice.receive(uri, viewModel::exportData)
    }

    val exportEncryptedBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        onPickerReturn()
        fileChoice.receive(uri, viewModel::exportEncryptedBackup)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        onPickerReturn()
        fileChoice.receive(uri, viewModel::importBackup)
    }

    fun choose(launch: () -> Unit) {
        viewModel.resetBackupState()
        fileChoice.open(launch)
        onPickerReturn()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(BrandSpacing.SurfaceInset),
    ) {
            FileFeedback(fileChoice)
            BackupFeedback(backupState)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(BrandSpacing.Inline))
                Text(
                    text = "Backup & Restore",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = BrandType.Emphasis
                )
            }

            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

            Text(
                text = "Export readable JSON or create an encrypted backup. Importing a backup replaces the coupons in your Vault.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)
            ) {
                BrandAction(tier = BrandButtonTier.Secondary,
                    onClick = {
                        val timestamp = System.currentTimeMillis()
                        choose { exportDataLauncher.launch("coupons_export_$timestamp.json") }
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
                            modifier = Modifier.size(BrandDimensions.IconSmall),
                            strokeWidth = BrandStroke.Selected
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(BrandDimensions.IconAction)
                        )
                    }
                    Spacer(modifier = Modifier.width(BrandSpacing.Related))
                    Text("Export JSON")
                }

                BrandAction(
                    onClick = {
                        choose { importLauncher.launch(arrayOf("application/octet-stream", "*/*")) }
                    },
                    enabled = backupState !is SettingsViewModel.BackupState.Exporting &&
                             backupState !is SettingsViewModel.BackupState.Importing,
                    modifier = Modifier.weight(1f)
                ) {
                    if (backupState is SettingsViewModel.BackupState.Importing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(BrandDimensions.IconSmall),
                            strokeWidth = BrandStroke.Selected,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.FileDownload,
                            contentDescription = null,
                            modifier = Modifier.size(BrandDimensions.IconAction)
                        )
                    }
                    Spacer(modifier = Modifier.width(BrandSpacing.Related))
                    Text("Import")
                }
            }

            Spacer(modifier = Modifier.height(BrandSpacing.Inline))

            BrandAction(tier = BrandButtonTier.Secondary,
                onClick = {
                    val timestamp = System.currentTimeMillis()
                    choose { exportEncryptedBackupLauncher.launch("coupons_backup_$timestamp.ctbackup") }
                },
                enabled = backupState !is SettingsViewModel.BackupState.Exporting &&
                         backupState !is SettingsViewModel.BackupState.Importing,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(BrandDimensions.IconAction)
                )
                Spacer(modifier = Modifier.width(BrandSpacing.Related))
                Text("Create encrypted backup")
            }

            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

            // Security note
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(BrandDimensions.IconTiny)
                )
                Spacer(modifier = Modifier.width(BrandSpacing.Related))
                Text(
                    text = "Encrypted backups restore only through this app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
    }
}

@Composable
internal fun BackupFeedback(state: SettingsViewModel.BackupState) {
    when (state) {
        is SettingsViewModel.BackupState.Success -> ScreenMessage(
            if (state.message == "Imported successfully") "Backup restored" else "Export complete",
            "Coupons processed: ${state.count}",
        )
        is SettingsViewModel.BackupState.Error -> ScreenMessage(
            "Backup operation failed",
            "Check file access and free space. For restore, choose a valid encrypted backup again.",
        )
        SettingsViewModel.BackupState.Importing -> Text("Restoring coupons…")
        SettingsViewModel.BackupState.Exporting -> Text("Exporting coupons…")
        SettingsViewModel.BackupState.Idle -> Unit
    }
}
