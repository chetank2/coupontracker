package com.example.coupontracker.ui.modelsettings

import com.example.coupontracker.ui.components.BrandSwitch
import com.example.coupontracker.ui.theme.brandSelectable
import com.example.coupontracker.ui.components.BrandAction
import com.example.coupontracker.ui.components.BrandButtonTier
import com.example.coupontracker.ui.components.BrandOutlinedField
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.theme.BrandDimensions
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import com.example.coupontracker.model.VisionCapability
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.runtime.saveable.rememberSaveable
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing

@Composable
internal fun CouponModelPicker(viewModel: ModelImportViewModel) {
    val choice by viewModel.choice.collectAsState()
    val custom by viewModel.visionChoice.collectAsState()
    val vision by viewModel.uiState.collectAsState()
    var notice by remember(choice) { mutableStateOf<SetupNotice?>(null) }
    var checksum by rememberSaveable { mutableStateOf("") }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) notice = SetupNotice.DISMISSED
        else viewModel.addModel("", checksum, uri)
    }
    TextModelPanel(
        choice = choice,
        busy = vision.isImporting || vision.gemmaRuntimeCheckRunning || custom.progress != null,
        notice = notice,
        checksum = checksum,
        onChecksumChange = { checksum = it },
        onDownload = { viewModel.addModel(it, checksum) },
        onFiles = { notice = launchSetupAction(SetupNotice.FILES) { files.launch(arrayOf("*/*")) } },
        onCancel = viewModel::cancelInstall,
        onSelect = viewModel::selectModel,
        onRemove = viewModel::removeModel,
    )
}

@Composable
internal fun TextModelPanel(
    choice: ModelChoiceState,
    busy: Boolean,
    notice: SetupNotice?,
    checksum: String,
    onChecksumChange: (String) -> Unit,
    onDownload: (String) -> Unit,
    onFiles: () -> Unit,
    onCancel: () -> Unit,
    onSelect: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    val model = choice.model
    var expanded by remember(model) { mutableStateOf(model == null) }
    var confirmRemove by remember { mutableStateOf(false) }
    var address by remember(model) { mutableStateOf("") }
    val enabled = !busy && choice.progress == null
    Column(
        Modifier.fillMaxWidth().padding(BrandSpacing.SurfaceInset),
        verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
    ) {
        Text("Text suggestions", style = MaterialTheme.typography.titleMedium)
        Text("An optional text model can suggest a line for an uncertain field.", style = MaterialTheme.typography.bodyMedium)
        Text(choice.title(), style = MaterialTheme.typography.titleSmall,
            color = if (model?.selected == true) BrandColors.Success else MaterialTheme.colorScheme.onSurface)
        if (model != null) {
            Text("${model.displayName()} · ${model.bytes / 1_048_576} MiB", style = MaterialTheme.typography.bodyMedium)
        }
        if (choice.progress != null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(choice.progressLabel())
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = onCancel) { Text("Cancel") }
        } else {
            (notice ?: choice.notice())?.let { SetupMessage(it) }
            if (model != null) {
                BrandAction(tier = BrandButtonTier.Secondary, onClick = { onSelect(!model.selected) }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                    Text(if (model.selected) "Use default reader" else "Use this model")
                }
                BrandAction(tier = BrandButtonTier.Tertiary, onClick = { expanded = !expanded }, enabled = enabled) {
                    Text(if (expanded) "Close" else "Replace model")
                }
                BrandAction(tier = BrandButtonTier.Tertiary, onClick = { confirmRemove = true }, enabled = enabled) { Text("Remove model") }
            }
            if (expanded) {
                Text(
                    "Choose a trusted MediaPipe .task or .bin file up to 4 GiB. This phone tests it before switching.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BrandOutlinedField(
                    value = checksum, onValueChange = onChecksumChange, enabled = enabled,
                    label = { Text("SHA-256 (optional)") },
                    shape = BrandShapes.InputShape, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                BrandButton("Import from Files", onClick = onFiles, enabled = enabled, modifier = Modifier.fillMaxWidth())
                BrandOutlinedField(
                    value = address, onValueChange = { address = it }, enabled = enabled,
                    label = { Text("Public model link") },
                    supportingText = { Text("Direct HTTPS file from Hugging Face or GitHub") },
                    shape = BrandShapes.InputShape, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                BrandAction(tier = BrandButtonTier.Secondary,
                    onClick = { onDownload(address) },
                    enabled = enabled && address.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                ) { Text("Download and test") }
            }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove text model?") },
            text = { Text("The default reader will handle future coupons.") },
            confirmButton = {
                BrandAction(tier = BrandButtonTier.Tertiary, enabled = enabled, onClick = { confirmRemove = false; onRemove() }) { Text("Remove") }
            },
            dismissButton = { BrandAction(tier = BrandButtonTier.Tertiary, onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

internal fun VisionCapability.label() = when (this) {
    VisionCapability.OFFER_ONLY -> "Offer suggestions only"
    VisionCapability.LAYOUT -> "Identify measured coupons"
    VisionCapability.FIELDS -> "Verify coupon fields"
    VisionCapability.LAYOUT_AND_FIELDS -> "Identify coupons and verify fields"
}

@Composable
internal fun VisionModelPicker(viewModel: ModelImportViewModel) {
    val state by viewModel.visionChoice.collectAsState()
    val text by viewModel.choice.collectAsState()
    val gemma by viewModel.uiState.collectAsState()
    val selected = state.selection
    val model = selected.installed
    var expanded by remember(selected) { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var role by rememberSaveable(selected.generation) { mutableStateOf(model?.capability ?: VisionCapability.OFFER_ONLY) }
    var address by remember(selected) { mutableStateOf("") }
    var checksum by rememberSaveable(selected.generation) { mutableStateOf("") }
    var notice by remember(state) { mutableStateOf<SetupNotice?>(null) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) notice = SetupNotice.DISMISSED else viewModel.addVision("", uri, checksum, role)
    }
    val idle = text.progress == null && !gemma.isImporting && !gemma.gemmaRuntimeCheckRunning && state.progress == null
    val full = Modifier.fillMaxWidth()
    Column(full.padding(BrandSpacing.SurfaceInset), verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)) {
        Text("Image reader", style = MaterialTheme.typography.titleMedium)
        Text(when {
            selected.broken -> "Saved selection unavailable. Choose a reader again."
            model?.selected == true -> "Local model · ${model.capability.label()}"
            else -> "Default · Gemma Vision"
        }, style = MaterialTheme.typography.titleSmall)
        if (model != null) Text("LiteRT-LM · ${model.bytes / 1_048_576} MiB · ${model.filename.take(8)}")
        if (selected.active != null) {
            Row(full, verticalAlignment = Alignment.CenterVertically) {
                Text("Use image checks", Modifier.weight(1f))
                BrandSwitch(state.enabled, viewModel::setCustomVisionEnabled, enabled = idle)
            }
            if (model?.capability == VisionCapability.OFFER_ONLY) {
                Text("Suggests a printed discount for you to confirm on an isolated coupon. Other checks use OCR.")
            }
            if (text.model?.selected == true) Text("Your text model takes priority for line suggestions.")
        }
        if (state.progress != null) {
            LinearProgressIndicator(modifier = full)
            Text(state.progress.orEmpty())
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = viewModel::cancelInstall) { Text("Cancel") }
        } else {
            state.message?.let { Text(it) }
            notice?.let { SetupMessage(it) }
            if (selected.custom) BrandAction(tier = BrandButtonTier.Secondary, onClick = { viewModel.useDefaultVision(false) }, enabled = idle, modifier = full) {
                Text("Use default image reader")
            }
            if (model != null) {
                BrandAction(tier = BrandButtonTier.Secondary, onClick = { viewModel.recheckVision(model.capability) }, enabled = idle, modifier = full) {
                    Text(if (model.selected) "Recheck model" else "Check and use local model")
                }
            }
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = { expanded = !expanded }, enabled = idle) {
                Text(if (expanded) "Close setup" else if (model == null) "Add a vision model" else "Replace vision model")
            }
            if (expanded) {
                Text("Choose a trusted .litertlm vision file up to 4 GiB. Leave extra space for its cache. A successful test on sample images switches readers.")
                Text("Choose what to check", style = MaterialTheme.typography.titleSmall)
                Column(full.selectableGroup()) {
                    VisionCapability.entries.forEach { option ->
                        Row(
                            full.heightIn(min = BrandDimensions.TouchTarget).brandSelectable(role == option, enabled = idle, role = Role.RadioButton,
                                onClick = { role = option }),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)
                        ) {
                            RadioButton(role == option, onClick = null, enabled = idle)
                            Text(option.label())
                        }
                    }
                }
                BrandOutlinedField(checksum, { checksum = it }, modifier = full, enabled = idle,
                    label = { Text("SHA-256 (optional)") }, singleLine = true, shape = BrandShapes.InputShape)
                BrandAction(onClick = { notice = launchSetupAction(SetupNotice.FILES) { files.launch(arrayOf("*/*")) } },
                    modifier = full, enabled = idle) { Text("Import and test") }
                BrandOutlinedField(address, { address = it }, modifier = full, enabled = idle, singleLine = true,
                    label = { Text("Direct HTTPS link") }, supportingText = { Text("Hugging Face or GitHub") },
                    shape = BrandShapes.InputShape)
                BrandAction(tier = BrandButtonTier.Secondary, onClick = { viewModel.addVision(address, null, checksum, role) },
                    modifier = full, enabled = idle && address.isNotBlank()) { Text("Download and test") }
            }
            if (model != null) BrandAction(tier = BrandButtonTier.Tertiary, onClick = { remove = true }, enabled = idle) { Text("Remove vision model") }
        }
    }
    if (remove) AlertDialog(
        onDismissRequest = { remove = false },
        title = { Text("Remove local vision model?") },
        text = { Text("This returns image checks to Gemma Vision. Your coupons stay on this device.") },
        confirmButton = {
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = { remove = false; viewModel.useDefaultVision(true) }, enabled = idle) { Text("Remove") }
        },
        dismissButton = { BrandAction(tier = BrandButtonTier.Tertiary, onClick = { remove = false }) { Text("Cancel") } }
    )
}
