package com.example.coupontracker.ui.review

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import kotlin.math.roundToInt

@Composable
fun UserCropScreen(
    onSubmitted: () -> Unit,
    viewModel: UserCropViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(state.submitted) { if (state.submitted) onSubmitted() }
    Scaffold(
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Button(
                    onClick = viewModel::submit,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Use this crop")
                }
            }
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Crop coupon", style = MaterialTheme.typography.titleLarge)
            Text("Adjust one rectangle around a complete coupon.")
            if (state.sourceWidth > 0 && state.sourceHeight > 0) {
                val sourceAspectRatio = state.sourceWidth.toFloat() / state.sourceHeight
                BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val previewWidth = minOf(maxWidth, MAX_PREVIEW_HEIGHT * sourceAspectRatio)
                    Box(
                        Modifier
                            .width(previewWidth)
                            .aspectRatio(sourceAspectRatio)
                    ) {
                        AsyncImage(
                            model = state.sourceUri,
                            contentDescription = "Coupon source",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(
                                color = Color.Magenta,
                                topLeft = Offset(state.left * size.width, state.top * size.height),
                                size = Size(
                                    (state.right - state.left) * size.width,
                                    (state.bottom - state.top) * size.height
                                ),
                                style = Stroke(width = 4.dp.toPx())
                            )
                        }
                    }
                }
            }
            CropSlider("Left", state.left) {
                viewModel.update(it, state.top, state.right, state.bottom)
            }
            CropSlider("Top", state.top) {
                viewModel.update(state.left, it, state.right, state.bottom)
            }
            CropSlider("Right", state.right) {
                viewModel.update(state.left, state.top, it, state.bottom)
            }
            CropSlider("Bottom", state.bottom) {
                viewModel.update(state.left, state.top, state.right, it)
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun CropSlider(label: String, value: Float, onValueChange: (Float) -> Unit) {
    val percentage = cropBoundaryPercentage(value)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, Modifier.width(72.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .weight(1f)
                .semantics {
                    contentDescription = "$label crop boundary"
                    stateDescription = "$percentage percent"
                }
        )
        Text(
            text = "$percentage%",
            modifier = Modifier.width(56.dp),
            textAlign = TextAlign.End
        )
    }
}

internal fun cropBoundaryPercentage(value: Float): Int =
    (value.coerceIn(0f, 1f) * 100f).roundToInt()

private val MAX_PREVIEW_HEIGHT = 420.dp
