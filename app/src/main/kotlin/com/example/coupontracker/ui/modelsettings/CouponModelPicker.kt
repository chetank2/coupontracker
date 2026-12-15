package com.example.coupontracker.ui.modelsettings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.unit.dp
import com.example.coupontracker.ui.theme.BrandSpacing

@Composable
internal fun CouponModelPicker(viewModel: ModelImportViewModel) {
    val choice by viewModel.choice.collectAsState()
    val vision by viewModel.uiState.collectAsState()
    val model = choice.model
    var expanded by remember(model) { mutableStateOf(model == null) }
    var confirmRemove by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var checksum by remember { mutableStateOf("") }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.addModel("", checksum, uri)
    }
    val enabled = !vision.isImporting && !vision.gemmaRuntimeCheckRunning
    Column(
        Modifier.fillMaxWidth().padding(BrandSpacing.Medium),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Field suggestions", style = MaterialTheme.typography.titleMedium)
        val active = when {
            model?.selected == true -> model.label
            vision.gemmaControlState == com.example.coupontracker.llm.gemma.GemmaVisionControlState.ENABLED -> "Gemma Vision"
            else -> "OCR only"
        }
        Text("Current choice · $active")
        Text(
            "A text model can suggest one line for one uncertain field. You review it and fill in any other gaps. Image checks still use Gemma Vision when enabled.",
            style = MaterialTheme.typography.bodySmall
        )
        if (model != null) {
            Text(model.label + " · " + model.bytes / 1_048_576 + " MiB", style = MaterialTheme.typography.bodyMedium)
        }
        choice.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val progress = choice.progress
        if (progress != null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(progress)
            TextButton(onClick = viewModel::cancelInstall) { Text("Cancel") }
        } else {
            if (model != null) {
                OutlinedButton(onClick = { viewModel.selectModel(!model.selected) }, enabled = enabled) {
                    Text(if (model.selected) "Use default reader" else "Use this model")
                }
                Row {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "Close" else "Replace model")
                    }
                    TextButton(onClick = { confirmRemove = true }, enabled = enabled) { Text("Remove model") }
                }
            }
            if (expanded) {
                Text("Use a trusted MediaPipe .task or .bin instruction model. Your phone will test it before switching.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = address, onValueChange = { address = it },
                    label = { Text("Public model link") },
                    supportingText = { Text("Direct HTTPS file from Hugging Face or GitHub") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = checksum, onValueChange = { checksum = it },
                    label = { Text("SHA-256 (optional)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { viewModel.addModel(address, checksum) },
                    enabled = enabled && address.isNotBlank(), modifier = Modifier.fillMaxWidth()
                ) { Text("Download and test") }
                OutlinedButton(
                    onClick = { files.launch(arrayOf("*/*")) },
                    enabled = enabled, modifier = Modifier.fillMaxWidth()
                ) { Text("Import from Files") }
            }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove text model?") },
            text = { Text("The default reader will handle future coupons.") },
            confirmButton = {
                TextButton(onClick = { confirmRemove = false; viewModel.removeModel() }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } }
        )
    }
}
