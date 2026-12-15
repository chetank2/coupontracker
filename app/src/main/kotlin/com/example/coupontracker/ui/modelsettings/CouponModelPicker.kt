package com.example.coupontracker.ui.modelsettings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
    val vision by viewModel.uiState.collectAsState()
    var notice by remember(choice) { mutableStateOf<SetupNotice?>(null) }
    var checksum by rememberSaveable { mutableStateOf("") }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) notice = SetupNotice.DISMISSED
        else viewModel.addModel("", checksum, uri)
    }
    TextModelPanel(
        choice = choice,
        busy = vision.isImporting || vision.gemmaRuntimeCheckRunning,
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
        Modifier.fillMaxWidth().padding(BrandSpacing.Medium),
        verticalArrangement = Arrangement.spacedBy(BrandSpacing.ExtraSmall),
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
            TextButton(onClick = onCancel) { Text("Cancel") }
        } else {
            (notice ?: choice.notice())?.let { SetupMessage(it) }
            if (model != null) {
                OutlinedButton(onClick = { onSelect(!model.selected) }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                    Text(if (model.selected) "Use default reader" else "Use this model")
                }
                TextButton(onClick = { expanded = !expanded }, enabled = enabled) {
                    Text(if (expanded) "Close" else "Replace model")
                }
                TextButton(onClick = { confirmRemove = true }, enabled = enabled) { Text("Remove model") }
            }
            if (expanded) {
                Text(
                    "Choose a trusted MediaPipe .task or .bin file up to 4 GiB. This phone tests it before switching.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = checksum, onValueChange = onChecksumChange, enabled = enabled,
                    label = { Text("SHA-256 (optional)") },
                    shape = BrandShapes.InputShape, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = onFiles, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                    Text("Import from Files")
                }
                OutlinedTextField(
                    value = address, onValueChange = { address = it }, enabled = enabled,
                    label = { Text("Public model link") },
                    supportingText = { Text("Direct HTTPS file from Hugging Face or GitHub") },
                    shape = BrandShapes.InputShape, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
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
                TextButton(enabled = enabled, onClick = { confirmRemove = false; onRemove() }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}
